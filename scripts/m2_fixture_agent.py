"""Explicit, zero-network model fixture for synthetic M2 integration tests only."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'agent'))
from career_agent.main import app, model_client


class SyntheticModel:
    model_mode = 'fixture'
    model_id = 'synthetic-m2-smoke'

    def __call__(self, step, _instruction, payload):
        if step == 'requirements':
            return {'requirements': [
                {'jdRef': f['id'], 'requirement': f['text'], 'importance': 'required'}
                for f in payload['jdFragments']
            ]}
        if step == 'assessment':
            resume = payload['resumeFragments']
            evidence = next((r for r in resume if r['text'] == '熟悉 MySQL。'), None)
            return {'assessments': [
                {'index': r['index'], 'resumeRefs': [evidence['id']] if evidence else [],
                 'status': 'partial' if evidence else 'not_found',
                 'reason': '测试夹具：关键词不等于独立排查经历。', 'suggestion': '如有真实经历，可补充行动与结果。'}
                for r in payload['requirements']
            ]}
        if step == 'material':
            return {'resumeRefs': [payload['resumeFragments'][0]['id']], 'missingJdRefs': [payload['jdFragments'][-1]['id']]}
        raise AssertionError('unexpected fixture call')


app.dependency_overrides[model_client] = SyntheticModel

@app.get('/fixture/health')
def fixture_health():
    return {'modelMode': 'fixture'}
