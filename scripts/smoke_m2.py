"""M2 HTTP smoke through Vite, Java, fixture Agent and an isolated MySQL database.

Run only against an empty throwaway schema and the synthetic fixture Agent.
This script writes only synthetic rows and does not invoke the real model.
"""
import os
from datetime import datetime, timedelta, timezone
from pathlib import Path

import httpx

ROOT = Path(__file__).resolve().parents[1]
TODAY = datetime.now(timezone(timedelta(hours=8))).date().isoformat()


def run():
    if os.environ.get('CAREER_M2_SMOKE_ISOLATED') != '1':
        raise SystemExit('Use an isolated schema and fixture Agent, then set CAREER_M2_SMOKE_ISOLATED=1.')
    web_port = int(os.environ.get('CAREER_WEB_PORT', '18572'))
    agent_port = int(os.environ.get('CAREER_FIXTURE_AGENT_PORT', '18571'))
    with httpx.Client(timeout=10, trust_env=False) as probe:
        assert probe.get(f'http://127.0.0.1:{agent_port}/fixture/health').json() == {'modelMode': 'fixture'}
    with httpx.Client(base_url=f'http://127.0.0.1:{web_port}', headers={'X-Career-Local': '1'}, timeout=60, trust_env=False) as client:
        def call(method, path, status=200, **kwargs):
            r = client.request(method, path, **kwargs)
            assert r.status_code == status, (method, path, r.status_code, r.text[:300])
            return r.json() if status != 204 else None

        assert call('GET', '/api/resume') == {'latestId': None, 'versions': []}
        assert not call('GET', '/api/workbenches')
        call('POST', '/api/imports', status=200,
             files={'file': ('jobs-demo.csv', (ROOT / 'samples/jobs-demo.csv').read_bytes(), 'text/csv')},
             data={'kind': 'simulated', 'sourceKey': 'm2-test', 'snapshotOn': TODAY})
        query = {'query': '全国 Java 后端实习，优先 Spring Boot', 'kind': 'simulated'}
        def lead():
            hits = call('POST', '/api/search', json=query)['strict']
            return next(item['job'] for item in hits if item['job']['row']['externalId'] == 'js-003')

        job = lead()
        saved = call('POST', '/api/saved', json={'versionId': job['versionId'], 'batchId': job['batchId']})
        saved_path = f"/api/saved/{saved['id']}"
        v1 = call('POST', '/api/resume/versions', status=201, json={'baseVersionId': None, 'text': '熟悉 MySQL。\n联系：demo@example.invalid'})
        open_body = {'savedId': saved['id'], 'resumeVersionId': v1['id']}
        call('POST', '/api/workbenches', status=422, json=open_body)
        jd = '能独立完成 MySQL 慢查询排查。'
        call('PUT', saved_path + '/jd', json={'responsibilities': '', 'requirements': jd})
        wb = call('POST', '/api/workbenches', status=201, json=open_body)
        path = f"/api/workbenches/{wb['id']}"
        call('POST', path + '/gap', status=400, json={'allowProvider': False})
        call('POST', path + '/materials/preview', status=400, json={'kind': 'cover_letter', 'allowProvider': False})
        assert call('GET', path + '/gap') == []
        assert call('GET', path + '/materials') == []

        discarded = call('POST', path + '/materials/preview', status=201, json={'kind': 'cover_letter', 'allowProvider': True})
        call('DELETE', path + '/materials/preview/' + discarded['previewId'], status=204)
        call('POST', path + '/materials', status=404, json={'previewId': discarded['previewId'], 'text': '已关闭的预览'})

        # Materials do not depend on a report. A preview never appears in the saved list.
        preview = call('POST', path + '/materials/preview', status=201, json={'kind': 'cover_letter', 'allowProvider': True})
        assert preview['modelMode'] == 'fixture' and '熟悉 MySQL。' in preview['generatedText']
        assert 'demo@example.invalid' not in preview['generatedText'] and jd not in preview['generatedText']
        assert not call('GET', path + '/materials')
        confirm = {'previewId': preview['previewId'], 'text': preview['generatedText'] + '\n（测试者编辑）'}
        draft = call('POST', path + '/materials', json=confirm)
        assert draft['userEdited'] and draft['generatedText'] == preview['generatedText']
        assert call('POST', path + '/materials', json=confirm)['id'] == draft['id']
        call('POST', path + '/materials', status=409, json={**confirm, 'text': '不同的确认正文'})
        draft_path = path + f"/materials/{draft['id']}"
        assert call('PUT', draft_path, json={'text': '进一步测试编辑'})['text'] == '进一步测试编辑'

        report = call('POST', path + '/gap', status=201, json={'allowProvider': True})
        assert report['modelMode'] == 'fixture'
        detail = next(item for item in report['items'] if item['jdEvidence']['text'] == jd)
        assert detail['status'] == 'partial' and detail['jdEvidence']['source'] == 'user_requirements'
        assert detail['resumeEvidence'][0]['text'] == '熟悉 MySQL。'
        call('POST', '/api/resume/versions', status=201, json={'baseVersionId': v1['id'], 'text': '第二版合成简历。'})
        call('PUT', saved_path + '/jd', json={'responsibilities': '', 'requirements': '收藏页另行更新的要求。'})
        call('DELETE', saved_path, status=204)
        assert call('GET', path)['jobSnapshot']['userRequirements'] == jd
        assert call('GET', path)['resume'] == v1
        assert call('GET', path + '/gap')[0] == report
        assert call('GET', '/api/workbenches')[0]['id'] == wb['id']
        assert call('GET', path + '/materials')[0]['id'] == draft['id']
        call('DELETE', '/api/resume', status=409)
        call('DELETE', draft_path, status=204)
        call('POST', path + '/materials', status=409, json=confirm)
        assert not call('GET', path + '/materials')

        # Verify workbench deletion removes the whole context, not just its list entry.
        other = call('POST', path + '/materials/preview', status=201, json={'kind': 'resume_bullets', 'allowProvider': True})
        call('POST', path + '/materials', json={'previewId': other['previewId'], 'text': other['generatedText']})
        call('DELETE', path, status=204)
        for suffix in ('', '/gap', '/materials'):
            call('GET', path + suffix, status=404)
        assert call('GET', f"/api/resume/versions/{v1['id']}") == v1
        assert lead() == job
        call('DELETE', '/api/resume', status=204)
    print('M2 fixture smoke passed: Vite -> Java -> Python/LangGraph -> MySQL; no external model calls.')


if __name__ == '__main__':
    run()
