"""Standalone loopback-only viewer for synthetic account verification mail."""

import argparse
import json
import os
import re
import secrets
import stat
import sys
import webbrowser
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path


MAIL_NAME = re.compile(r'[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}\.json', re.ASCII | re.IGNORECASE)
EMAIL = re.compile(r'[a-z0-9._%+\-]{1,64}@qq\.com', re.ASCII | re.IGNORECASE)
MAX_MESSAGE_BYTES = 4096


def read_messages(directory):
    now = datetime.now(timezone.utc)
    messages = []
    for item in directory.iterdir():
        if not MAIL_NAME.fullmatch(item.name):
            continue
        try:
            info = item.lstat()
            if not stat.S_ISREG(info.st_mode) or info.st_size > MAX_MESSAGE_BYTES or info.st_nlink != 1:
                continue
            if getattr(info, 'st_file_attributes', 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT:
                continue
            with os.fdopen(os.open(item, os.O_RDONLY | getattr(os, 'O_NOFOLLOW', 0) | getattr(os, 'O_BINARY', 0)), 'rb') as stream:
                if not os.path.samestat(info, os.fstat(stream.fileno())):
                    continue
                raw = stream.read(MAX_MESSAGE_BYTES + 1)
            if len(raw) > MAX_MESSAGE_BYTES:
                continue
            fields = json.loads(raw.decode('utf-8'))
            email, purpose, code, end = (fields[key] for key in ('email', 'purpose', 'code', 'expiresAt'))
            expires = datetime.fromisoformat(end)
            if (expires.tzinfo is None or expires <= now or not EMAIL.fullmatch(email)
                    or purpose not in ('register', 'reset') or not re.fullmatch(r'[0-9]{6}', code)):
                continue
            messages.append((expires, {'email': email, 'purpose': purpose, 'code': code, 'expiresAt': end}))
        except (UnicodeError, ValueError, TypeError, KeyError, OSError, RecursionError):
            continue
    messages.sort(key=lambda item: item[0], reverse=True)
    return [message for _, message in messages[:100]]


PAGE = '''<!doctype html><html lang="zh-CN"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>本地测试邮箱 · OfferPilot</title>
<style>body{max-width:40rem;margin:4rem auto;padding:0 1rem;font:16px/1.65 system-ui,sans-serif;color:#19243a;background:#f5f6fa}li,button{background:white;border:1px solid #c6ccda;border-radius:.6rem;padding:.7rem 1rem}li{margin:.6rem 0;overflow-wrap:anywhere}ul{list-style:none;padding:0}button{cursor:pointer}strong{color:#343785;font:700 1.35rem monospace;letter-spacing:.12em}</style>
<h1>本地测试邮箱</h1><p>这是开发工具，不会投递到 QQ 邮箱。只显示尚未过期的测试邮件；请勿分享本页入口。</p>
<button id="refresh" type="button">刷新邮件</button><p id="notice" role="status"></p><ul id="messages"></ul>
<script>const token=location.hash.slice(1),list=document.getElementById('messages'),notice=document.getElementById('notice');
async function refresh(){list.replaceChildren();if(!token){notice.textContent='请使用本机启动器提供的专属入口打开。';return}
try{const r=await fetch('/api/messages',{headers:{Authorization:'Bearer '+token},cache:'no-store',credentials:'omit'});if(!r.ok)throw Error();const rows=await r.json();notice.textContent=rows.length?'本地合成邮件，按有效期从晚到早排列。':'暂时没有有效验证码。请在账号页面申请后刷新。';for(const row of rows){const li=document.createElement('li'),code=document.createElement('strong');code.textContent=row.code;li.append(document.createTextNode(row.email+' · '+(row.purpose==='reset'?'重设密码':'注册')+'：'),code,document.createTextNode('　有效至 '+new Date(row.expiresAt).toLocaleTimeString()));list.append(li)}}catch{notice.textContent='无法读取邮件：入口已失效或本地查看器未运行。'}}
document.getElementById('refresh').onclick=refresh;refresh();</script></html>'''


def create_mailbox_server(directory, port=0):
    """Return (bound server, private browser URL). Do not log the URL or inject it into public deployments."""
    directory = Path(directory).resolve()
    directory.mkdir(mode=0o700, parents=True, exist_ok=True)
    token = secrets.token_urlsafe(32)

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def reply(self, status, body=b'', mime='text/plain; charset=utf-8'):
            self.send_response(status)
            self.send_header('Content-Type', mime)
            self.send_header('Content-Length', str(len(body)))
            self.send_header('Cache-Control', 'no-store')
            self.send_header('Referrer-Policy', 'no-referrer')
            self.send_header('X-Content-Type-Options', 'nosniff')
            self.send_header('Content-Security-Policy', "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            host = f'127.0.0.1:{self.server.server_port}'
            if self.headers.get_all('Host') != [host] or self.headers.get_all('Origin', []) not in ([], ['http://' + host]):
                return self.reply(403)
            if self.path == '/':
                return self.reply(200, PAGE.encode('utf-8'), 'text/html; charset=utf-8')
            if self.path != '/api/messages':
                return self.reply(404)
            auth = self.headers.get_all('Authorization', [])
            if len(auth) != 1 or not auth[0].isascii() or not secrets.compare_digest(auth[0], 'Bearer ' + token):
                return self.reply(403)
            try:
                messages = read_messages(directory)
            except OSError:
                return self.reply(503)
            self.reply(200, json.dumps(messages).encode(), 'application/json; charset=utf-8')

    server = ThreadingHTTPServer(('127.0.0.1', port), Handler)
    return server, f'http://127.0.0.1:{server.server_port}/#{token}'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--directory', type=Path, required=True)
    parser.add_argument('--port', type=int, default=0)
    parser.add_argument('--open', action='store_true', help='Open the private URL in the default browser')
    args = parser.parse_args()
    server, url = create_mailbox_server(args.directory, args.port)
    with server:
        if args.open:
            webbrowser.open(url)
        elif sys.stdout.isatty():
            print(url, flush=True)
        else:
            raise SystemExit('Use --open or import create_mailbox_server(); private URLs are not written to redirected logs.')
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == '__main__':
    main()
