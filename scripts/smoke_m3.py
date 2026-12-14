"""M3 happy-path and known-invalid commands through an isolated local Vite/Java/Agent stack."""
import argparse
from datetime import datetime, timedelta, timezone
import json
import os
from pathlib import Path
from time import monotonic, sleep
from uuid import uuid4

import httpx

ROOT = Path(__file__).resolve().parents[1]


def run(use_live):
    if os.environ.get('CAREER_M3_SMOKE_ISOLATED')!='1':
        raise SystemExit('Use a dedicated database/configuration and set CAREER_M3_SMOKE_ISOLATED=1.')
    if use_live and os.environ.get('CAREER_M3_LIVE_SYNTHETIC')!='1':
        raise SystemExit('Real DeepSeek calls may cost money; explicitly set CAREER_M3_LIVE_SYNTHETIC=1 for synthetic only.')
    mode='deepseek' if use_live else 'practice'
    port=int(os.getenv('CAREER_WEB_PORT','18572'))
    host=f'http://127.0.0.1:{port}'
    with httpx.Client(base_url=host,headers={'X-Career-Local':'1'},timeout=60,trust_env=False) as client:
        def call(verb, path, status=200, **kwargs):
            result=client.request(verb,path,**kwargs)
            assert result.status_code==status, f'{verb} {path}: HTTP {result.status_code}, expected {status}. {result.text[:140]}'
            return result.json() if status!=204 else None
        today=datetime.now(timezone(timedelta(hours=8))).date().isoformat()
        call('POST','/api/imports',files={'file':('jobs-demo.csv',(ROOT/'samples/jobs-demo.csv').read_bytes(),'text/csv')},
             data={'kind':'simulated','sourceKey':'m3-synthetic-smoke','snapshotOn':today})
        results=call('POST','/api/search',json={'kind':'simulated','query':'全国 Java 后端实习，优先 Spring Boot'})
        job=next(h['job'] for h in results['strict'] if h['job']['row']['externalId']=='js-001')
        saved=call('POST','/api/saved',json={'versionId':job['versionId'],'batchId':job['batchId']})
        current=call('GET','/api/resume')['latestId']
        resume=call('POST','/api/resume/versions',201,json={'baseVersionId':current,'text':'# 合成演示\n\n用 Java 开发过虚构的查询接口，了解 MySQL 索引和单元测试。'})
        wb=call('POST','/api/workbenches',201,json={'savedId':saved['id'],'resumeVersionId':resume['id']})
        base=f"/api/workbenches/{wb['id']}/interviews"
        interview=call('POST',base,201,json={'mode':mode,'allowProvider':use_live})
        session=f"{base}/{interview['id']}"
        if use_live:
            call('GET',f"/api/workbenches/{wb['id']}/disclosure")
        interview=call('POST',session+'/next',json={'expectedRevision':interview['revision']})
        turn=interview['turns'][0]
        assert turn['modelMode']==mode
        answer='我会先在测试环境复现，用 EXPLAIN 检查执行计划，再比较新增索引前后的响应耗时。'
        if use_live:
            assert call('POST',session+'/answer-disclosure',json={'expectedRevision':interview['revision'],'number':1,'answer':answer})['text']==answer
        interview=call('POST',session+'/answers',json={'expectedRevision':interview['revision'],'number':1,'requestKey':str(uuid4()),'answer':answer,'allowAnswerDisclosure':use_live})
        assert call('GET',session)['turns'][0]['answer']==answer
        call('POST',session+'/finish',json={'expectedRevision':interview['revision']})
        path=session+'/review'
        assert call('GET',path,204) is None
        call('POST',path,400,json={'mode':'deepseek'})
        if use_live:
            assert call('GET',path+'/disclosure')['answers'][0]['answer']==answer
        created=call('POST',path,202,json={'mode':mode,'allowProvider':use_live})
        def await_state(required):
            until=monotonic()+65
            while monotonic()<until:
                row=call('GET',path)
                if row['state']==required:
                    return row
                if row['state']=='recoverable':
                    raise AssertionError(f"Run {row['id']} is recoverable: {row['error']}. Completed branches: {(row['progress'] or {}).get('done',[])}")
                sleep(.65)
            raise AssertionError(f'Run {created["id"]} did not reach {required}')
        paused=await_state('awaiting_confirmation')
        assert paused['tasks']==[]
        call('POST',path+'/retry',409,json={'expectedRevision':paused['revision']})
        report=paused['progress']['report']
        assert set(report['branches'])=={'technical','expression','coverage'}
        for branch in report['branches'].values():
            assert branch['modelMode']==mode or (not use_live and branch['modelMode']=='fixture')
            assert all(e['quote'] in answer for e in branch['evidence'])
        if use_live:
            assert report['suggestions'],'real model returned no evidence-backed suggestions'
        selected={report['suggestions'][0]['id']:'练习 EXPLAIN 并比较执行计划'} if report['suggestions'] else {}
        decision={'expectedRevision':paused['revision'],'selected':selected}
        call('POST',path+'/decision',202,json=decision)
        done=await_state('completed')
        replay=call('POST',path+'/decision',202,json=decision)
        assert done['id']==paused['id']==replay['id'] and done['tasks']==replay['tasks'] and len(done['tasks'])==len(selected)
        print(json.dumps({'mode':mode,'model':turn['modelId'],'branches':{key:len(value['evidence']) for key,value in report['branches'].items()},
                          'tasks':len(done['tasks']),'checkpoint_id':done['id'],'preview':f"{host}/#interview/{wb['id']}/{interview['id']}"},ensure_ascii=False))


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--live-synthetic',action='store_true')
    run(parser.parse_args().live_synthetic)
