import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from fastapi.testclient import TestClient
from career_agent.main import app, model_client


class AgentAuthorizationTests(unittest.TestCase):
    def test_model_routes_require_local_identity_and_explicit_consent(self):
        with tempfile.TemporaryDirectory() as folder:
            key = Path(folder) / 'internal.txt'
            key.write_text('T' * 43, encoding='utf-8')
            body = {'inputs': {'resumeFragments': [{'id':'R1','text':'Synthetic text','source':'resume'}],
                               'jdFragments': [{'id':'J1','text':'Synthetic JD','source':'requirements'}]},
                    'kind': 'cover_letter'}
            model_calls = []
            def fixture():
                class Fixture:
                    model_mode = 'fixture'
                    model_id = 'test-only'
                    def __call__(self, step, instruction, payload):
                        model_calls.append(step)
                        return {'resumeRefs': ['R1'], 'missingJdRefs': ['J1']}
                return Fixture()
            with patch.dict(os.environ, {'CAREER_AGENT_AUTH_FILE': str(key)}), TestClient(app) as c:
                app.dependency_overrides[model_client] = fixture
                try:
                    for path in ('gap', 'material'):
                        specific = body if path == 'material' else {k:v for k,v in body.items() if k != 'kind'}
                        assert c.post('/m2/' + path, json={**specific, 'allowProvider': True}).status_code == 403
                        assert c.post('/m2/' + path, json={**specific, 'allowProvider': False}, headers={'X-Career-Agent-Token': 'T'*43}).status_code == 422
                    assert model_calls == []
                    response = c.post('/m2/material', json={**body, 'allowProvider': True}, headers={'X-Career-Agent-Token': 'T'*43})
                    assert response.status_code == 200
                    assert model_calls == ['material']
                finally:
                    app.dependency_overrides.pop(model_client, None)

    def test_production_routes_refuse_blank_deepseek_key(self):
        with tempfile.TemporaryDirectory() as folder:
            local_file = Path(folder) / 'internal.txt'
            local_file.write_text('T' * 43, encoding='ascii')
            blank_key = Path(folder) / 'blank-key.txt'
            blank_key.touch()
            with patch.dict(os.environ, {'CAREER_AGENT_AUTH_FILE': str(local_file), 'CAREER_DEEPSEEK_KEY_FILE': str(blank_key),
                                         'CAREER_DEEPSEEK_MODEL': 'deepseek-flash'}), TestClient(app) as client:
                payload = {'inputs': {'resumeFragments': [{'id':'R1','text':'Synthetic text','source':'resume'}],
                                      'jdFragments': [{'id':'J1','text':'Synthetic JD','source':'requirements'}]}, 'allowProvider': True}
                headers = {'X-Career-Agent-Token': 'T' * 43}
                for route, body in (('gap', payload), ('material', {**payload, 'kind':'cover_letter'})):
                    response = client.post('/m2/' + route, json=body, headers=headers)
                    self.assertEqual(response.status_code, 503)
                    self.assertIn('本次未发送资料', response.json()['detail'])
