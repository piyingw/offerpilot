import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from fastapi.testclient import TestClient
from career_agent.main import app, model_client


class InterviewRouteTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        key = Path(directory.name) / 'internal.txt'
        key.write_text('Q' * 43, encoding='ascii')
        env = patch.dict(os.environ, {'CAREER_AGENT_AUTH_FILE': str(key)})
        env.start()
        self.addCleanup(env.stop)
        self.headers = {'X-Career-Agent-Token': 'Q' * 43}
        self.body = {'inputs': {'resumeFragments': [{'id':'R1','text':'Synthetic evidence','source':'resume','lineStart':1,'lineEnd':1}],
                               'jdFragments': [{'id':'J1','text':'Synthetic requirement','source':'requirements'}]},
                     'nextNumber': 1, 'mainAsked': 0, 'recent': [], 'allowProvider': True, 'allowFollowUp': False}
        self.calls = []
        self.output = {'question': 'What does EXPLAIN show?', 'kind': 'main'}
        test = self
        class Model:
            model_mode = 'fixture'
            model_id = 'interviewer-test'
            def __call__(self, step, instruction, payload):
                test.calls.append((step, instruction, payload))
                return test.output
        app.dependency_overrides[model_client] = Model
        self.addCleanup(app.dependency_overrides.pop, model_client, None)

    def test_question_uses_bounded_data_and_reports_mode(self):
        res = TestClient(app).post('/m3/question', json=self.body, headers=self.headers)
        self.assertEqual(res.status_code, 200)
        self.assertEqual(res.json(), {**self.output,'modelMode':'fixture','modelId':'interviewer-test'})
        self.assertEqual(self.calls[0][0], 'interview_question')
        self.assertNotIn('lineStart', self.calls[0][2]['resumeFragments'][0])

    def test_unauthorized_missing_consent_and_bad_history_do_not_invoke(self):
        client = TestClient(app)
        self.assertEqual(client.post('/m3/question', json=self.body).status_code, 403)
        self.assertEqual(client.post('/m3/question', json={**self.body,'allowProvider':False},headers=self.headers).status_code,422)
        self.assertEqual(client.post('/m3/question', json={**self.body,'nextNumber':2},headers=self.headers).status_code,422)
        self.assertEqual(self.calls, [])

    def test_invalid_follow_up_or_output_fields_fail_closed(self):
        client = TestClient(app)
        for output in ({'question':'What did you mean?', 'kind':'follow_up'},
                       {'question':'Fake', 'kind':'main', 'answer':'no'}, {'question':'\n ', 'kind':'main'}):
            self.output = output
            self.assertEqual(client.post('/m3/question', json=self.body, headers=self.headers).status_code, 502)

    def test_evidence_tool_reads_one_known_reference_and_rejects_unknown(self):
        from career_agent.m3_question import ask_next, InterviewQuestionRequest
        from career_agent.m2_schemas import OutputRejected
        request=InterviewQuestionRequest.model_validate(self.body)
        calls=[]
        def lookup(step, instruction, payload):
            calls.append((step,payload))
            if len(calls)==1:
                return {'tool':'get_jd_requirement','reference':'J1'}
            return {'kind':'main','question':'你会怎样验证排查结果？'}
        result=ask_next(request,lookup)
        self.assertEqual(result['toolUsed'],'get_jd_requirement')
        self.assertEqual(calls[1][1]['selectedEvidence'],{'ref':'J1','text':'Synthetic requirement'})
        with self.assertRaises(OutputRejected):
            ask_next(request,lambda *_:{'tool':'get_jd_requirement','reference':'R1'})
        with self.assertRaises(OutputRejected):
            ask_next(request,lambda *_:{'tool':'get_jd_requirement','reference':'J1'})
