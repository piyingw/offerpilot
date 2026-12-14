import json
import unittest
from contextlib import redirect_stderr
from datetime import datetime, timedelta, timezone
from http.client import HTTPConnection
from io import StringIO
from pathlib import Path
from tempfile import TemporaryDirectory
from threading import Thread
from urllib.parse import urlsplit
from uuid import uuid4

from scripts.account_mailbox import create_mailbox_server


class AccountMailboxTests(unittest.TestCase):
    def setUp(self):
        self.temp = TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name) / 'inbox'
        self.server, url = create_mailbox_server(self.directory)
        self.url = urlsplit(url)
        self.token = self.url.fragment
        thread = Thread(target=self.server.serve_forever, daemon=True)
        thread.start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)

    def request(self, path='/api/messages', headers=None):
        conn = HTTPConnection(self.url.hostname, self.url.port, timeout=2)
        try:
            conn.request('GET', path, headers=headers or {})
            response = conn.getresponse()
            return response.status, dict(response.getheaders()), response.read().decode()
        finally:
            conn.close()

    def message(self, name=None, **overrides):
        fields = {'email': 'test@qq.com', 'purpose': 'register', 'code': '032641',
                  'expiresAt': (datetime.now(timezone.utc) + timedelta(minutes=10)).isoformat()}
        fields.update(overrides)
        (self.directory / (name or f'{uuid4()}.json')).write_text(json.dumps(fields), encoding='utf-8')

    def test_valid_messages_require_fragment_capability_and_hide_extra_fields(self):
        self.message(password='private-field')
        status, headers, body = self.request('/')
        self.assertEqual(status, 200)
        self.assertNotIn(self.token, body)
        self.assertNotIn('032641', body)
        self.assertEqual(headers['Referrer-Policy'], 'no-referrer')
        self.assertEqual(self.request()[0], 403)
        self.assertEqual(self.request(headers={'Authorization':'Bearer invalid'})[0], 403)
        with redirect_stderr(StringIO()) as output:
            status, headers, body = self.request(headers={'Authorization':'Bearer ' + self.token})
        self.assertEqual(output.getvalue(), '')
        self.assertEqual(status, 200)
        self.assertEqual(headers['Cache-Control'], 'no-store')
        fields, = json.loads(body)
        self.assertEqual(set(fields), {'email', 'purpose', 'code', 'expiresAt'})
        self.assertEqual(fields['code'], '032641')
        self.assertEqual(self.url.hostname, '127.0.0.1')

    def test_ignores_other_files_malformed_codes_and_expired_messages(self):
        self.message('config.json')
        self.message(code='12abc6')
        self.message(expiresAt='2020-01-01T00:00:00Z')
        self.message(expiresAt='2027-01-01')
        self.message(purpose='other')
        self.message(email='x@other.test')
        (self.directory / f'{uuid4()}.json').write_text('not json',encoding='utf-8')
        self.message(purpose='reset', code='012345')
        messages = json.loads(self.request(headers={'Authorization':'Bearer ' + self.token})[2])
        self.assertEqual([m['code'] for m in messages], ['012345'])

    def test_wrong_host_origins_paths_and_query_credentials_fail(self):
        headers = {'Authorization':'Bearer ' + self.token}
        for address in ['example.test', self.url.netloc + '.example.test', 'localhost:1']:
            self.assertEqual(self.request(headers={**headers,'Host':address})[0], 403)
        self.assertEqual(self.request(headers={**headers,'Origin':'http://example.test'})[0], 403)
        for path in ['/config.json', '/../config.json', '/api/messages?token=' + self.token]:
            self.assertEqual(self.request(path, headers)[0], 404)
        self.assertEqual(self.request(headers={**headers, 'Origin':'http://' + self.url.netloc})[0], 200)


if __name__ == '__main__':
    unittest.main()
