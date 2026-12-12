import json
import tempfile
import unittest
from pathlib import Path
import httpx
from career_agent.m2_model import DeepSeek, ModelError, ENDPOINT


class ModelTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory(); self.addCleanup(self.tmp.cleanup)
        self.key=Path(self.tmp.name)/'secret.txt'
        self.sent=[]
    def client(self, status=200, content='{ "ok": true }', finish='stop'):
        def response(request):
            self.sent.append(request)
            return httpx.Response(status,json={'choices':[{'finish_reason':finish,'message':{'content':content}}]})
        return DeepSeek(self.key,httpx.MockTransport(response))
    def test_empty_secret_no_http_and_read_after_rotation(self):
        c=self.client()
        with self.assertRaises(ModelError) as m: c('unit','instruction',{'text':'sample'})
        self.assertEqual(m.exception.code,503); self.assertEqual(self.sent,[])
        self.key.write_text('test-only-token',encoding='utf-8-sig')
        self.assertEqual(c('unit','instruction',{'text':'sample'}),{'ok':True})
        r=self.sent[0]; self.assertEqual(str(r.url),ENDPOINT)
        self.assertEqual(r.headers['Authorization'],'Bearer test-only-token')
        body=json.loads(r.content); self.assertEqual(body['response_format'],{'type':'json_object'})
        self.assertFalse(body.get('tools')); self.assertEqual(body['thinking'],{'type':'disabled'})
    def test_bad_response_and_auth_are_safe(self):
        self.key.write_text('test-only-token',encoding='utf-8')
        for c,code in ((self.client(401),502),(self.client(429),503),(self.client(content='  '),502),(self.client(finish='length'),502)):
            with self.subTest(code=code),self.assertRaises(ModelError) as m: c('unit','instruction',{})
            self.assertEqual(m.exception.code,code); self.assertNotIn('test-only-token',str(m.exception))

    def test_upstream_timeout_has_safe_error(self):
        self.key.write_text('test-only-token', encoding='utf-8')
        def timeout(request):
            raise httpx.ReadTimeout('private upstream diagnostics', request=request)
        model = DeepSeek(self.key, httpx.MockTransport(timeout))
        with self.assertRaises(ModelError) as m:
            model('assessment', 'instruction', {})
        self.assertEqual(m.exception.code, 504)
        self.assertNotIn('private upstream diagnostics', str(m.exception))
