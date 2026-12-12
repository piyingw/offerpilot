"""Small, opt-in paid check against a local server with its production Agent.

Use an isolated database. This evaluator sends three synthetic comparisons
(maximum six provider requests) and never reads the API key itself.
"""
import csv
import io
import json
import os
from datetime import datetime, timedelta, timezone
from pathlib import Path
from time import monotonic

import httpx

ROOT = Path(__file__).resolve().parents[1]


def main():
    if os.environ.get('CAREER_M2_LIVE_SYNTHETIC') != '1':
        raise SystemExit('Set CAREER_M2_LIVE_SYNTHETIC=1 only for an isolated production-Agent preview; this test may incur charges.')
    port = int(os.environ.get('CAREER_WEB_PORT', '18572'))
    cases = json.loads((ROOT / 'samples/m2/labeled-cases.json').read_text('utf-8-sig'))
    stream = io.StringIO(newline='')
    writer = csv.writer(stream)
    writer.writerow(['external_id','title','company','city','employment_type','hiring_track','source_url','responsibilities','requirements','expires_on'])
    for case in cases:
        conditions = [r['text']+'。' for r in case['jd'][1:]]
        if case.get('irrelevant_jd_text'):
            conditions.append(case['irrelevant_jd_text'])
        writer.writerow([case['id'],'Java 后端开发实习生','合成数据公司','杭州','intern','unknown','',
                         case['jd'][0]['text']+'。','\n'.join(conditions),''])
    snapshot = datetime.now(timezone(timedelta(hours=8))).date().isoformat()
    with httpx.Client(base_url=f'http://127.0.0.1:{port}', headers={'X-Career-Local':'1'}, timeout=56, trust_env=False) as client:
        def call(method, path, **kwargs):
            reply = client.request(method, path, **kwargs)
            reply.raise_for_status()
            return reply.json()

        assert not call('GET','/api/workbenches') and call('GET','/api/resume')['latestId'] is None, 'isolated DB must not hold user data'
        batch = call('POST','/api/imports',files={'file':('cases.csv',stream.getvalue().encode(),'text/csv')},
                     data={'kind':'simulated','sourceKey':'m2-live-synthetic','snapshotOn':snapshot})['batchId']
        hits = call('POST','/api/search',json={'query':'全国 Java 后端实习','kind':'simulated'})['strict']
        jobs = {x['job']['row']['externalId']:x['job'] for x in hits if x['job']['batchId']==batch}
        assert set(jobs) == {x['id'] for x in cases}
        results=[]
        prev=None
        for case in cases:
            job = jobs[case['id']]
            assert job['kind']=='simulated'
            save = call('POST','/api/saved',json={'versionId':job['versionId'],'batchId':batch})
            raw = '# 合成简历\n\n## 经历与技能\n\n'+'\n'.join('- '+line for line in case['resume'].splitlines())+'\n'
            prev = call('POST','/api/resume/versions',json={'baseVersionId':prev,'text':raw})['id']
            wb = call('POST','/api/workbenches',json={'savedId':save['id'],'resumeVersionId':prev})
            assert wb['resume']['text']==raw
            path = f"/api/workbenches/{wb['id']}"
            disclosure = call('GET',path+'/disclosure')
            assert all(f['text'] in raw for f in disclosure['resumeFragments'])
            start = monotonic()
            reply = client.post(path+'/gap',json={'allowProvider':True})
            result={'case':case['id'],'status':reply.status_code,'seconds':round(monotonic()-start,2)}
            if reply.status_code==201:
                report=reply.json()
                assert report['modelMode']=='deepseek', 'expected real DeepSeek, not fixture Agent'
                expected={r['text']:r['label'] for r in case['jd']}
                actual={}
                for item in report['items']:
                    key=item['jdEvidence']['text'].rstrip('。')
                    actual.setdefault(key,[]).append(item['status'])
                    for proof in item['resumeEvidence']:
                        assert proof['section']=='经历与技能'
                        lines=raw.splitlines()[proof['lineStart']-1:proof['lineEnd']]
                        assert proof['text'] in '\n'.join(lines)
                result.update(model=report['modelId'], expected=expected, actual=actual,
                              correct=sum(actual.get(k)==[value] for k,value in expected.items()),
                              expectations=len(expected), pending=sum(item['status']=='pending' for item in report['items']))
            else:
                result['error']=reply.json().get('error','服务拒绝报告')
                assert not call('GET',path+'/gap')
            print(json.dumps(result,ensure_ascii=False),flush=True)
            results.append(result)
    if len(results)!=3 or any(r.get('correct')!=r.get('expectations') or set(r.get('actual',{}))!=set(r.get('expected',{})) or r['status']!=201 for r in results):
        raise SystemExit(1)


if __name__=='__main__':
    main()
