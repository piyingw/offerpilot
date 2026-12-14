import sqlite3
from datetime import datetime, timezone
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

import httpx

from scripts.job_source_probe import (
    catalogue_link, classify, collect, csv_cell, freehire_place, normalize_freehire,
    normalize_radar, normalize_smart, probe_programmatic, read_radar, render_report, section_text, strict_https, text_of,
)


class JobSourceTests(unittest.TestCase):
    def test_java_and_hiring_evidence_are_separate(self):
        self.assertEqual(classify('Java 后端开发实习生', '', '南京'), 'java-intern')
        self.assertEqual(classify('实习生-服务端开发', '要求熟悉 Java 和 Spring Boot', '上海'), 'java-intern')
        self.assertEqual(classify('2027届校招 Java开发工程师', '', '杭州'), 'hangzhou-campus')
        self.assertEqual(classify('2027届校招 Java开发工程师', '', '上海'), '')
        self.assertEqual(classify('JavaScript 后端实习生', '', '杭州'), '')
        self.assertEqual(classify('Java 后端工程师', '负责带教实习生', '杭州'), '')
        self.assertEqual(classify('Java 后端工程师（初级）', '全职，2 年经验', '杭州'), '')
        self.assertEqual(classify('Java 开发工程师', '非应届，3 年经验', '杭州'), '')

    def test_location_requires_mainland_city_evidence(self):
        self.assertEqual(freehire_place({'countries':['cn'], 'cities':['Hangzhou'], 'location':'Hangzhou'}), ('杭州', 'mainland'))
        self.assertEqual(freehire_place({'countries':['cn'], 'cities':[], 'location':'佛山市, 广东'}), ('佛山', 'mainland'))
        self.assertEqual(freehire_place({'countries':['cn'], 'cities':['Beijing','Shanghai']}), ('上海 / 北京','mainland'))
        self.assertEqual(freehire_place({'countries':['cn','jp'], 'cities':['Hangzhou']}), ('','unresolved'))
        self.assertEqual(freehire_place({'countries':['cn'], 'cities':['Hangzhou'], 'location':'Remote — China'}), ('','remote'))
        self.assertEqual(freehire_place({'countries':['cn'], 'location':'Hangzhou, United States'}), ('','unresolved'))
        self.assertEqual(freehire_place({'countries':['cn'], 'cities':['Hong Kong'], 'location':'Hong Kong'}), ('','unresolved'))

    def test_html_and_csv_output_are_inert(self):
        self.assertEqual(text_of('<p>岗位职责 &amp; 要求</p><script>evil()</script>'), '岗位职责 & 要求')
        self.assertEqual(csv_cell('  =2+2'), "'  =2+2")
        self.assertEqual(csv_cell('\t2+2'), "'\t2+2")
        self.assertEqual(strict_https('javascript:alert(1)'), '')
        self.assertEqual(strict_https('https://example.org@evil.example/a'), '')
        self.assertEqual(catalogue_link('../bad'), '')
        page=render_report([{'title':'<script>payload</script>', 'url':'javascript:bad'}],{})
        self.assertNotIn('<script>payload',page)
        self.assertNotIn('href="javascript:',page)

    def test_page_failure_and_ignored_filters_are_not_zero_results(self):
        def repeated(offset):
            return ([{'id':'1'},{'id':'2'}], 5, [])
        rows, info = collect(repeated, 'id', pages=5, limit=2)
        self.assertEqual([x['id'] for x in rows], ['1','2'])
        self.assertEqual(info['status'], 'partial')
        self.assertIn('重复页', info['reason'])
        rows, info = collect(lambda _: ([], 0, []), 'id', 1, 2)
        self.assertEqual(info['status'], 'complete')
        rows, info = collect(lambda _: ([{'id':'1'}], 1, ['cities']), 'id', 1, 2)
        self.assertFalse(rows)
        self.assertEqual(info['status'], 'failed')

    def test_normalization_keeps_link_origin_and_no_jd_text(self):
        lead = normalize_freehire({'public_slug':'x-1','title':'Java 实习生','company':'Test', 'source':'ats',
            'location':'南京','countries':['cn'],'description':'岗位职责：接口开发。任职要求：Java。','url':'https://somewhere.example/job'})
        self.assertEqual(lead['url'], 'https://freehire.me/jobs/x-1')
        self.assertEqual(lead['jd'], '聚合文本含两段标记')
        self.assertNotIn('接口开发', repr(lead))
        self.assertIsNone(normalize_freehire({'public_slug':'x-1','closed_at':'2000-01-01'}))
        official = normalize_smart({'id':'123','name':'2027届校招 Java开发工程师',
            'location':{'city':'Hangzhou','country':'cn'}}, 'BoschGroup')
        self.assertEqual((official['match'],official['jd']),('hangzhou-campus','清单未取详情'))
        self.assertEqual(official['url'], 'https://jobs.smartrecruiters.com/BoschGroup/123')

    def test_official_nested_sections_and_snapshot_source_status(self):
        self.assertEqual(section_text({'qualifications':{'title':'不算 JD','text':'<p>熟悉 Java</p>'}}, 'qualifications'), '熟悉 Java')
        self.assertEqual(section_text({'qualifications':{'title':'只有标题'}}, 'qualifications'), '')
        row = dict(id='sample:123',source_id='sample',title='研发工程师-Java',recruit_type='campus',
                   cities='["杭州","北京"]',url='https://example.org/job/123',company='Test',
                   publish_at='2026-08-01',last_seen='2026-12-12',apply_end='2026-12-20')
        self.assertEqual(normalize_radar(row,'2026-12-13')['match'], 'hangzhou-campus')
        self.assertIsNone(normalize_radar({**row,'apply_end':'2026-12-12'},'2026-12-13'))
        self.assertIsNone(normalize_radar({**row,'url':'javascript:bad'},'2026-12-13'))
        self.assertIsNone(normalize_radar({**row,'title':'JavaScript开发实习生'},'2026-12-13'))

    def test_short_page_empty_page_and_page_cap_are_partial(self):
        for second, expected in (([], '空页'), ([{'id':'3'}], '短页')):
            with self.subTest(expected=expected):
                rows, info = collect(lambda offset: ([{'id':'1'},{'id':'2'}] if offset==0 else second, 7, []), 'id', 4, 2)
                self.assertEqual(info['status'], 'partial')
                self.assertIn(expected, info['reason'])
                self.assertEqual(len(rows),2+len(second))
        rows, info = collect(lambda _: ([{'id':'1'},{'id':'2'}], 3, []), 'id', 1, 2)
        self.assertEqual((info['status'],len(rows)), ('partial',2))

    def test_live_connector_path_positive_and_failure_isolation(self):
        calls = []
        def transport(req):
            calls.append((req.url.host, req.url.path, dict(req.url.params)))
            if req.url.host == 'freehire.me':
                params = req.url.params
                if params.get('cities'):
                    return httpx.Response(503)
                if params['offset'] != '0':
                    return httpx.Response(429,headers={'Retry-After':'300'})
                rows = [{'public_slug':f'job-{i}', 'title':'Java 后端实习生','countries':['cn'],'location':'杭州'} for i in range(100)]
                return httpx.Response(200,json={'data':rows,'meta':{'total':101}})
            if '/BoschGroup/' in req.url.path:
                if req.url.path.endswith('/123'):
                    return httpx.Response(200,json={'id':'123','active':True,'postingUrl':'https://jobs.smartrecruiters.com/BoschGroup/123-actual',
                        'jobAd':{'sections':{'jobDescription':{'text':'<p>开发接口</p>'},'qualifications':{'text':'<p>熟悉 Java</p>'}}}})
                return httpx.Response(200,json={'totalFound':1,'content':[{'id':'123','name':'Java 后端实习生','location':{'city':'Hangzhou','country':'cn'}}]})
            return httpx.Response(200,json={'totalFound':0,'content':[]})
        with httpx.Client(transport=httpx.MockTransport(transport)) as client:
            leads, providers, official = probe_programmatic(client, 5, 1, pause=lambda _:None)
        self.assertEqual(len(leads),101)
        self.assertIn('429',providers['freehire-java-intern-cn']['reason'])
        self.assertEqual(providers['freehire-java-intern-cn']['status'],'partial')
        self.assertEqual(providers['freehire-java-hangzhou']['status'],'failed')
        self.assertIn('503',providers['freehire-java-hangzhou']['reason'])
        self.assertEqual(providers['Visa']['status'],'complete')
        self.assertTrue(official[0]['has_jd'])
        self.assertEqual(len([q for h,_,q in calls if h=='freehire.me' and q.get('offset')=='100']),1)
        self.assertEqual(next(x['url'] for x in leads if x['provider']=='BoschGroup'),'https://jobs.smartrecruiters.com/BoschGroup/123-actual')

    def test_html_403_and_timeout_never_masquerade_as_zero(self):
        def transport(req):
            if req.url.host=='freehire.me' and not req.url.params.get('cities'):
                raise httpx.ReadTimeout('test',request=req)
            if req.url.host=='freehire.me':
                return httpx.Response(403)
            if 'BoschGroup' in req.url.path:
                return httpx.Response(200,text='<html>network interstitial</html>')
            if 'Ubisoft2' in req.url.path and req.url.path.endswith('/321'):
                return httpx.Response(200,json={'id':'not-321','active':True})
            return httpx.Response(200,json={'totalFound':1,'content':[{'id':'321','name':'工程师','location':{'city':'上海','country':'cn'}}]})
        with httpx.Client(transport=httpx.MockTransport(transport)) as client:
            leads, providers, official = probe_programmatic(client, 4, 1, pause=lambda _:None)
        self.assertIn('ReadTimeout',providers['freehire-java-intern-cn']['reason'])
        self.assertEqual(providers['freehire-java-hangzhou']['status'],'failed')
        self.assertIn('403',providers['freehire-java-hangzhou']['reason'])
        self.assertEqual(providers['BoschGroup']['status'],'failed')
        self.assertEqual(providers['Ubisoft2']['status'],'complete')
        self.assertEqual(official[0]['error'],'ValueError')
        self.assertEqual(next(x['jd'] for x in leads if x['provider']=='Ubisoft2'),'清单未取详情')

    def test_sqlite_snapshot_dedupes_and_excludes_expired_closed_stale(self):
        with TemporaryDirectory() as directory:
            file = Path(directory)/'sample.db'
            con=sqlite3.connect(file)
            try:
                con.executescript('CREATE TABLE company(id INTEGER,name TEXT); INSERT INTO company VALUES(1,"Synthetic");'
                    'CREATE TABLE job(id TEXT,company_id INTEGER,source_id TEXT,title TEXT,cities TEXT,recruit_type TEXT,'
                    'url TEXT,publish_at TEXT,last_seen TEXT,apply_end TEXT,closed_at TEXT);')
                dates=[('2026-12-12','2026-12-20',None),('2026-12-12','2026-12-20',None),('2026-12-01',None,None),
                       ('2026-12-12','2026-12-12',None),('2026-12-12',None,'2026-12-12')]
                for i,(seen,end,closed) in enumerate(dates):
                    url='https://example.org/jobs/'+('12' if i<2 else str(i))
                    con.execute('INSERT INTO job VALUES(?,?,?,?,?,?,?,?,?,?,?)',
                        (str(i),1,'s','Java 开发工程师（校招）','["杭州"]','campus',url,'2026-11-01',seen,end,closed))
                con.commit()
            finally:
                con.close()
            rows, meta = read_radar(file,datetime(2026,12,13,tzinfo=timezone.utc))
            self.assertEqual((len(rows),meta['reported_total'],meta['snapshot_open_rows']),(1,5,4))
