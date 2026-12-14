"""Local, read-only job source verification. No JD text, accounts or production imports."""
import argparse
import csv
from collections import Counter
from contextlib import closing
from datetime import datetime, timedelta, timezone
from html import escape
from html.parser import HTMLParser
import json
from pathlib import Path
import re
import sqlite3
from time import sleep
from urllib.parse import urlsplit

import httpx

ROOT = Path(__file__).resolve().parents[1]
FREE = 'https://freehire.me/api/v1/jobs/search'
SMART = 'https://api.smartrecruiters.com/v1/companies/{board}/postings'
FREE_QUERY = {
    'freehire-java-intern-cn': {'q': 'Java', 'countries': 'CN', 'countries_only': 'true', 'employment_type': 'internship'},
    'freehire-java-hangzhou': {'q': 'Java', 'cities': 'hangzhou'},
}
BOARDS = ('BoschGroup', 'Ubisoft2', 'Visa')
LABELS = {'java-intern':'大陆 Java 开发实习候选', 'hangzhou-campus':'杭州 Java 校招候选'}
MAINLAND = dict(pair.split(':') for pair in (
    'Beijing:北京 Shanghai:上海 Shenzhen:深圳 Guangzhou:广州 Hangzhou:杭州 Chengdu:成都 '
    'Nanjing:南京 Suzhou:苏州 Wuhan:武汉 Xian:西安 Chongqing:重庆 Changsha:长沙 '
    'Hefei:合肥 Tianjin:天津 Wuxi:无锡 Ningbo:宁波 Jinan:济南 Fuzhou:福州 '
    'Qingdao:青岛 Dalian:大连 Shenyang:沈阳 Dongguan:东莞 Foshan:佛山 Nanchang:南昌 '
    'Zhengzhou:郑州 Xiamen:厦门 Zhuhai:珠海 Wenzhou:温州 Nantong:南通 Kunshan:昆山 '
    'Shaoxing:绍兴 Changzhou:常州 Taicang:太仓 Wuhu:芜湖 Yangzhou:扬州 '
    'Shijiazhuang:石家庄 Haikou:海口 Guiyang:贵阳 Kunming:昆明 Nanning:南宁 '
    'Jiaxing:嘉兴 Jinhua:金华 Quzhou:衢州 Lanzhou:兰州 Harbin:哈尔滨 Changchun:长春 '
    'Weifang:潍坊 Zibo:淄博 Yantai:烟台 Xuzhou:徐州 Lianyungang:连云港 Huzhou:湖州 '
    'Baoding:保定 Huizhou:惠州 Xuchang:许昌 Ganzhou:赣州 Chuzhou:滁州 Yancheng:盐城'
).split())
EN_CITIES = {name.lower(): name_zh for name, name_zh in MAINLAND.items()}
JAVA = re.compile(r'(?<![a-z0-9_])java(?![a-z0-9_])', re.I)
DEV = re.compile(r'后端|服务端|研发|开发|软件|backend|back[- ]end|developer|development|software', re.I)
INTERN = re.compile(r'实习|\bintern(?:ship)?\b|working student', re.I)
CAMPUS = re.compile(r'校招|校园招聘|应届|校园招募|\bgraduate (?:program(?:me)?|engineer|scheme)\b|university graduate|new grad', re.I)
ANTI_CAMPUS = re.compile(r'非应届|不招应届|已毕业[一二三四五六七八九十\d]+年')
RESPONSIBILITIES = re.compile(r'岗位职责|工作职责|职位描述|工作内容|responsibilit(?:y|ies)|what you.ll do', re.I)
QUALIFICATIONS = re.compile(r'任职要求|任职资格|岗位要求|职位要求|招聘要求|资格要求|qualifications|requirements', re.I)


class Text(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.out = []
        self.hidden = 0

    def handle_starttag(self, tag, attrs):
        if tag in {'script', 'style', 'template'}:
            self.hidden += 1
        elif tag in {'p', 'br', 'li', 'div', 'h2', 'h3'}:
            self.out.append(' ')

    def handle_endtag(self, tag):
        if tag in {'script', 'style', 'template'}:
            self.hidden = max(0, self.hidden - 1)
        elif tag in {'p', 'li', 'div', 'h2', 'h3'}:
            self.out.append(' ')

    def handle_data(self, data):
        if not self.hidden:
            self.out.append(data)


def s(value):
    return value.strip() if isinstance(value, str) else ''


def text_of(value):
    parser = Text()
    parser.feed(s(value))
    parser.close()
    return ' '.join(''.join(parser.out).split())


def strict_https(value):
    value = s(value)
    if not value or re.search(r'[\x00-\x20\\]', value):
        return ''
    try:
        u = urlsplit(value)
        return value if u.scheme == 'https' and u.hostname and u.username is None else ''
    except ValueError:
        return ''


def catalogue_link(slug):
    if re.fullmatch(r'[a-zA-Z0-9-]{1,240}', s(slug)):
        return f'https://freehire.me/jobs/{slug}'
    return ''


def csv_cell(value):
    value = str(value)
    if value.startswith(('\t', '\r', '\n')) or value.lstrip().startswith(('=', '+', '-', '@')):
        return "'" + value
    return value


def city_names(locations):
    found = set()
    for raw in locations:
        name = s(raw)
        for key in re.split(r'[,，/|;；]', name):
            token = key.strip().lower().replace("'", '')
            if token in EN_CITIES:
                found.add(EN_CITIES[token])
            for cn in MAINLAND.values():
                if token == cn or token == cn+'市' or token.startswith(cn+'市 '):
                    found.add(cn)
    return ' / '.join(sorted(found))


def freehire_place(row):
    loc = s(row.get('location'))
    if (row.get('remote') is True or s(row.get('work_mode')).lower() == 'remote'
            or re.search(r'\b(?:remote|worldwide|anywhere)\b|远程', loc, re.I)):
        return '', 'remote'
    countries = {s(x).lower() for x in row.get('countries') or []}
    if countries != {'cn'} or re.search(r'\b(?:united states|hong kong|taiwan|macau|macao)\b|香港|台湾|澳门', loc, re.I):
        return '', 'unresolved'
    city = city_names([*(row.get('cities') or []), loc])
    return (city, 'mainland') if city else ('', 'unresolved')


def classify(title, body, city, *, explicit_intern=False):
    if not city or not DEV.search(title) or not (JAVA.search(title) or JAVA.search(body)):
        return ''
    if re.search(r'非实习|无需实习|不招实习', title):
        return ''
    if INTERN.search(title) or explicit_intern:
        return 'java-intern'
    if '杭州' in city.split(' / ') and CAMPUS.search(title) and not ANTI_CAMPUS.search(title+' '+body):
        return 'hangzhou-campus'
    return ''


def normalize_freehire(row):
    slug = s(row.get('public_slug'))
    link = catalogue_link(slug)
    if not link or row.get('closed_at'):
        return None
    city, scope = freehire_place(row)
    body = text_of(row.get('description'))
    title = s(row.get('title'))
    kind = '聚合文本含两段标记' if RESPONSIBILITIES.search(body) and QUALIFICATIONS.search(body) else '聚合文本有内容' if body else '未见正文'
    return dict(key='freehire:'+slug, provider='FreeHire', upstream=s(row.get('source')), title=title,
                company=s(row.get('company')), city=city, scope=scope, posted=s(row.get('posted_at'))[:10],
                last_seen=s(row.get('last_seen_at'))[:10], jd=kind, url=link, match=classify(title,body,city),
                evidence='聚合详情；原发链接及在招状态未核对')


def normalize_smart(row, board):
    job_id = s(row.get('id'))
    if not job_id.isdigit():
        return None
    loc = row.get('location') or {}
    city = city_names([loc.get('city')]) if s(loc.get('country')).lower()=='cn' and not loc.get('remote') else ''
    title = s(row.get('name'))
    intern = (row.get('typeOfEmployment') or {}).get('id') == 'intern'
    return dict(key=f'{board}:{job_id}', provider=board, upstream='SmartRecruiters', title=title,
                company=s((row.get('company') or {}).get('name')) or board, city=city,
                scope='mainland' if city else 'remote' if loc.get('remote') else 'unresolved',
                posted=s(row.get('releasedDate'))[:10], last_seen='', jd='清单未取详情',
                url=f'https://jobs.smartrecruiters.com/{board}/{job_id}',
                match=classify(title,'',city,explicit_intern=intern),
                evidence='企业公开招聘清单；仍请核对实际状态')


def collect(fetch, key, pages, limit):
    """Separate upstream empty data from capped, interrupted or ignored-filter reads."""
    output = {}
    info = dict(status='complete', reason='', reported_total=None, pages=0, rows=0)

    def stop(reason):
        info.update(status='partial' if output else 'failed', reason=reason)

    for page in range(pages):
        try:
            rows, total, ignored = fetch(page*limit)
        except httpx.HTTPStatusError as exc:
            stop(f'HTTP {exc.response.status_code}；停止该来源本轮分页')
            break
        except (httpx.RequestError, ValueError, TypeError, KeyError, AttributeError) as exc:
            stop(f'{type(exc).__name__}；停止该来源本轮分页')
            break
        if not isinstance(rows, list) or type(total) is not int or total < 0:
            stop('返回格式不符')
            break
        if ignored:
            stop('上游未识别查询参数')
            break
        info.update(reported_total=total, pages=page+1)
        if not rows and page*limit < total:
            stop('总数报告仍有结果，但遇到空页')
            break
        before = len(output)
        for row in rows:
            if isinstance(row,dict) and s(row.get(key)):
                output[s(row[key])] = row
        if rows and before == len(output):
            stop('重复页或缺主键')
            break
        if page*limit + len(rows) >= total:
            break
        if len(rows) < limit:
            stop('总数报告仍有结果，但遇到短页')
            break
    else:
        stop('达到本轮页数上限')
    info['rows']=len(output)
    return list(output.values()), info


def section_text(sections, name):
    value = sections.get(name)
    return text_of(value.get('text') if isinstance(value,dict) else value)


def normalize_radar(row, today):
    title = s(row.get('title'))
    link = strict_https(row.get('url'))
    deadline = s(row.get('apply_end'))[:10]
    if not link or (deadline and deadline < today) or not JAVA.search(title) or not DEV.search(title):
        return None
    try:
        locations = json.loads(row['cities'])
    except (KeyError, TypeError, ValueError):
        return None
    city = city_names(locations) if isinstance(locations,list) else ''
    kind = s(row.get('recruit_type'))
    if not city or (kind != 'intern' and not (kind == 'campus' and '杭州' in city.split(' / '))):
        return None
    date_note = f'；申请截止 {deadline}' if deadline else '；未提供截止日期'
    return dict(key='job_radar:'+s(row.get('id')), provider='job_radar', upstream=s(row.get('source_id')),
                title=title, company=s(row.get('company')), city=city, scope='mainland', posted=s(row.get('publish_at'))[:10],
                last_seen=s(row.get('last_seen'))[:10], jd='本轮仅读岗位索引，未读 JD 库', url=link,
                match='java-intern' if kind=='intern' else 'hangzhou-campus',
                evidence='索引分类及原发链接；官网未核实'+date_note)


def read_radar(path, now):
    today = now.date().isoformat()
    cutoff = (now.date()-timedelta(days=7)).isoformat()
    with closing(sqlite3.connect(path.resolve().as_uri()+'?mode=ro',uri=True)) as db:
        db.row_factory=sqlite3.Row
        db.execute('PRAGMA trusted_schema=OFF')
        population, open_rows, latest = db.execute('SELECT count(*), sum(closed_at IS NULL), max(last_seen) FROM job').fetchone()
        records = db.execute('''SELECT j.id, source_id, title, c.name as company, cities, recruit_type, url, publish_at, last_seen, apply_end
            FROM job j JOIN company c ON c.id=j.company_id WHERE closed_at IS NULL AND last_seen>=?
            AND recruit_type IN ('campus','intern') AND lower(title) LIKE '%java%' ORDER BY last_seen DESC''',(cutoff,))
        unique = {}
        for record in records:
            if lead := normalize_radar(dict(record),today):
                unique.setdefault(lead['url'],lead)
    return list(unique.values()), dict(status='complete', reason='本地索引目标查询；同一原发 URL 去重',
        reported_total=population, snapshot_open_rows=open_rows, snapshot_last_seen=latest,
        eligible_since=cutoff, rows=len(unique), pages=0)

def verify_official(client, leads, raw_by_board, detail_limit, *, pause=sleep):
    checks = []
    for board, raw_rows in raw_by_board.items():
        if not detail_limit:
            break
        sources = {s(r.get('id')):r for r in raw_rows}
        candidates = [r for r in leads if r['provider']==board and r['scope']=='mainland']
        candidates.sort(key=lambda r: (bool(r['match']), bool(JAVA.search(r['title'])), bool(INTERN.search(r['title'])), r['posted']),reverse=True)
        for entry in candidates[:detail_limit]:
            job_id = entry['key'].split(':',1)[1]
            source = sources[job_id]
            try:
                response = client.get(SMART.format(board=board)+'/'+job_id)
                pause(.7)
                response.raise_for_status()
                detail = response.json()
                if s(detail.get('id')) != job_id:
                    raise ValueError('unexpected posting id')
                sections = (detail.get('jobAd') or {}).get('sections') or {}
                responsibilities = section_text(sections,'jobDescription')
                requirements = section_text(sections,'qualifications')
                active = detail.get('active') is True
                has_jd = bool(responsibilities and requirements)
                entry['jd'] = '官网职责及要求均非空' if has_jd else '官网 JD 缺字段'
                entry['evidence'] = '官网 API 标记公开有效' if active else '官网 API 未标记有效'
                entry['url'] = strict_https(detail.get('postingUrl')) or entry['url']
                internship = (source.get('typeOfEmployment') or {}).get('id') == 'intern'
                entry['match'] = classify(entry['title'],responsibilities+' '+requirements,entry['city'],explicit_intern=internship) if active else ''
                checks.append(dict(provider=board,title=entry['title'],city=entry['city'],url=entry['url'],http=response.status_code,active=active,has_jd=has_jd))
            except (httpx.HTTPError, ValueError, KeyError, AttributeError) as exc:
                code = exc.response.status_code if isinstance(exc,httpx.HTTPStatusError) else None
                checks.append(dict(provider=board,title=entry['title'],city=entry['city'],http=code,error=type(exc).__name__))
                if code in {401,403,429}:
                    break
    return checks


def render_report(rows, stats):
    def e(value):
        return escape(str(value or ''),quote=True)
    providers = stats.get('providers', {})
    summaries = ''.join(f'<li><strong>{e(name)}</strong>：抓取 {e(info.get("rows",0)) or "0"}；'
        f'接口报告 {e(info.get("reported_total")) or "0 / 未知"}；{e(info.get("status"))} {e(info.get("reason"))}</li>'
        for name,info in providers.items())
    rendered = []
    for job in rows:
        address = strict_https(job.get('url'))
        target = f'<a href="{e(address)}" target="_blank" rel="noopener noreferrer">去来源核对 ↗</a>' if address else '—'
        title_java = bool(JAVA.search(s(job.get('title'))))
        group = LABELS.get(job.get('match'), '其他岗位')
        if job.get('match') and not title_java:
            group += ' · 宽筛，JD 提及 Java'
        rendered.append(f'<tr data-match="{e(job.get("match"))}" data-title-java="{int(title_java)}"><td><strong>{e(job.get("title"))}</strong><small>{e(job.get("company"))}</small></td>'
            f'<td>{e(job.get("city")) or "城市未核实 / 远程"}</td><td>{e(job.get("provider"))}<small>{e(job.get("upstream"))}</small></td>'
            f'<td>{e(group)}</td><td>{e(job.get("posted")) or "—"}<small>{e(job.get("last_seen"))}</small></td>'
            f'<td>{e(job.get("jd"))}<small>{e(job.get("evidence"))}</small></td><td>{target}</td></tr>')
    match = stats.get('matches', {})
    return f'''<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="referrer" content="no-referrer"><title>OfferPilot · 真实岗位来源</title>
<style>body{{font:15px/1.55 system-ui,sans-serif;margin:auto;padding:24px;max-width:1280px;background:#f5f7fa;color:#172536}}
h1{{line-height:1.2}}aside{{background:#e9f2fb;padding:14px;border-radius:8px}}input,select{{font:inherit;padding:8px;margin:8px}}
.wrap{{overflow:auto}}table{{background:white;width:100%;border-collapse:collapse;text-align:left}}td,th{{padding:10px;border-bottom:1px solid #e2e8f0;vertical-align:top}}small{{display:block;color:#4b5c70}}a{{color:#104f97}}</style></head><body>
<h1>OfferPilot · 真实岗位来源</h1><p>{e(stats.get('captured_at'))} · 本地只读快照</p>
<aside>共 {len(rows)} 个源内去重候选；大陆城市明确 {stats.get('mainland_count',0)}；Java 开发实习候选 {match.get('java-intern',0)}；杭州 Java 校招候选 {match.get('hangzhou-campus',0)}。不同来源可能包含同一岗位。聚合文本不是官方 JD；筛选结果不等于实时在招，也不代表获准将第三方 JD 上传模型。</aside>
<details><summary>来源获取状态</summary><ul>{summaries}</ul></details>
<label>关键词 <input id="filter" placeholder="职位、公司、城市、来源"></label>
<label>范围 <select id="kind"><option value="all">全部</option><option value="java-intern-title">Java 实习 · 标题明写</option><option value="java-intern">Java 实习 · 含宽筛</option><option value="hangzhou-campus">杭州 Java 校招候选</option></select></label>
<span id="count" role="status"></span><div class="wrap"><table><thead><tr><th>岗位 / 公司</th><th>城市</th><th>来源</th><th>分类</th><th>披露 / 最后观测</th><th>JD 与状态</th><th>链接</th></tr></thead><tbody>{''.join(rendered)}</tbody></table></div>
<script>const filter = document.getElementById('filter'), kind = document.getElementById('kind');
const refresh = () => {{ let n = 0; const q = filter.value.trim().toLowerCase();
for (const r of document.querySelectorAll('tbody tr')) {{r.hidden = !(r.textContent.toLowerCase().includes(q) && (kind.value === 'all' || r.dataset.match === kind.value || (kind.value === 'java-intern-title' && r.dataset.match === 'java-intern' && r.dataset.titleJava === '1'))); if (!r.hidden) n++;}}
document.getElementById('count').textContent = `显示 ${{n}} 条`; }}; filter.addEventListener('input',refresh); kind.addEventListener('change',refresh); refresh();</script></body></html>'''


def probe_programmatic(client, max_pages, detail_limit, *, pause=sleep):
    rows, providers, raw_by_board = {}, {}, {}
    for name, params in FREE_QUERY.items():
        def get_page(offset):
            r = client.get(FREE,params={**params,'limit':100,'offset':offset})
            pause(.65)
            r.raise_for_status()
            data = r.json()
            return data['data'], data['meta']['total'], data['meta'].get('ignored_params', [])
        records,info = collect(get_page,'public_slug',max_pages,100)
        providers[name] = info
        for r in records:
            if lead := normalize_freehire(r):
                rows[lead['key']] = lead
    for board in BOARDS:
        def get_page(offset):
            r = client.get(SMART.format(board=board),params={'country':'cn','limit':100,'offset':offset})
            pause(.65)
            r.raise_for_status()
            data = r.json()
            return data['content'],data['totalFound'],[]
        records,info = collect(get_page,'id',max_pages,100)
        providers[board] = info
        raw_by_board[board] = records
        for r in records:
            if lead := normalize_smart(r,board):
                rows[lead['key']] = lead
    leads = list(rows.values())
    official = verify_official(client,leads,raw_by_board,detail_limit,pause=pause)
    return leads, providers, official


def run(max_pages, detail_limit, radar_db=None):
    now = datetime.now(timezone(timedelta(hours=8)))
    with httpx.Client(timeout=22, headers={'User-Agent':'OfferPilot/0.1 job source verification'},follow_redirects=False) as client:
        leads, providers, official = probe_programmatic(client,max_pages,detail_limit)
    if radar_db is not None:
        try:
            radar_rows, providers['job_radar'] = read_radar(radar_db,now)
            leads.extend(radar_rows)
        except (sqlite3.Error, ValueError, OSError) as exc:
            providers['job_radar'] = dict(status='failed',reason=type(exc).__name__,rows=0,reported_total=None)
    leads.sort(key=lambda r: (bool(r['match']), r['scope']=='mainland', r['last_seen'] or r['posted'],r['key']), reverse=True)
    mainland = [r for r in leads if r['scope']=='mainland']
    stats = dict(captured_at=now.isoformat(timespec='seconds'), providers=providers,
        count=len(leads), mainland_count=len(mainland), city_count=len({city for r in mainland for city in r['city'].split(' / ')}),
        matches=dict(Counter(r['match'] for r in leads if r['match'])), counts_by_provider=dict(Counter(r['provider'] for r in leads)),
        scopes_by_provider={p:dict(Counter(r['scope'] for r in leads if r['provider']==p)) for p in sorted({r['provider'] for r in leads})},
        matches_by_provider={p:dict(Counter(r['match'] for r in leads if r['provider']==p and r['match'])) for p in sorted({r['provider'] for r in leads})},
        jd_counts_by_provider={p:dict(Counter(r['jd'] for r in leads if r['provider']==p)) for p in sorted({r['provider'] for r in leads})},
        title_matches_by_provider={p:dict(Counter(r['match'] for r in leads if r['provider']==p and r['match'] and JAVA.search(r['title']))) for p in sorted({r['provider'] for r in leads})},
        official_detail_checks=official)
    out = ROOT/'.job-sources'/now.strftime('%Y%m%d-%H%M%S-%f')
    out.mkdir(parents=True)
    (out/'stats.json').write_text(json.dumps(stats,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    (out/'index.html').write_text(render_report(leads,stats),encoding='utf-8')
    fields = ['provider','upstream','key','title','company','city','scope','match','posted','last_seen','jd','url','evidence']
    with (out/'leads-not-for-import.csv').open('w',encoding='utf-8-sig',newline='') as file:
        writer = csv.DictWriter(file,fieldnames=fields)
        writer.writeheader()
        for row in leads:
            writer.writerow({key:csv_cell(row[key]) for key in fields})
    print(f'{out}\n' + json.dumps({k:v for k,v in stats.items() if k!='official_detail_checks'},ensure_ascii=False,indent=2))
    return 0 if leads else 2


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--max-pages',type=int,choices=range(1,26),default=20,metavar='1-25')
    cli.add_argument('--details-per-company',type=int,choices=range(0,9),default=5,metavar='0-8')
    cli.add_argument('--job-radar-db',type=Path,help='Optional upstream published jobs.db; opens read-only')
    args = cli.parse_args()
    raise SystemExit(run(args.max_pages,args.details_per_company,args.job_radar_db))
