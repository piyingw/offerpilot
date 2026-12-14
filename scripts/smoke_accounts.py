"""Real UI smoke against the isolated local accounts launcher (requires Playwright + Edge)."""
import argparse
import secrets
import threading
from pathlib import Path

from playwright.sync_api import expect, sync_playwright
from account_mailbox import create_mailbox_server

ROOT = Path(__file__).resolve().parents[1]


def main(port, mailbox_path):
    if not 1024 <= port <= 65535 or port == 18653:
        raise SystemExit('Use a local test-mail instance, never the SMTP port (18653).')
    if not mailbox_path.is_dir():
        raise SystemExit('Start the local test-mail instance first; mailbox directory not found.')
    base = f'http://127.0.0.1:{port}'
    mailbox, private_url = create_mailbox_server(mailbox_path)
    worker = threading.Thread(target=mailbox.serve_forever, daemon=True)
    worker.start()
    try:
        with sync_playwright() as tool:
            browser = tool.chromium.launch(channel='msedge')
            first, other, second = [browser.new_context() for _ in range(3)]
            a, b, reset = first.new_page(), other.new_page(), second.new_page()
            inbox = browser.new_page()
            inbox.goto(private_url)
            for page in [a, b, reset]:
                page.goto(base)
                expect(page.get_by_role('heading', name='登录个人空间')).to_be_visible()
            def button(page, label):
                return page.get_by_role('button', name=label, exact=True)

            def read_code(page, email, purpose):
                expect(page.get_by_text('当前使用本地测试收件箱，不发送真实邮件。')).to_be_visible()
                with page.expect_response(lambda r: r.url.endswith('/api/auth/challenges')) as response:
                    button(page, '获取验证码').click()
                assert response.value.status == 202
                assert set(response.value.json()) == {'challengeId'}
                button(inbox, '刷新邮件').click()
                row = inbox.locator('li').filter(has_text=email + ' · ' + purpose)
                expect(row).to_have_count(1)
                page.get_by_label('邮箱验证码').fill(row.locator('strong').inner_text())

            def register(page, email, password):
                button(page, '注册').click()
                page.get_by_label('QQ 邮箱').fill(email)
                read_code(page, email, '注册')
                page.get_by_label('设置平台密码').fill(password)
                button(page, '注册并进入').click()
                expect(button(page, '保存并进入求职总览')).to_be_visible()

            def home(page, nickname=None):
                expect(page.get_by_role('heading', name='求职总览', exact=True)).to_be_visible()
                expect(page.get_by_role('link', name='账号资料',exact=False)).to_be_visible()
                expect(page.get_by_label('昵称', exact=True)).to_have_count(0)
                if nickname:
                    expect(page.get_by_role('link', name=nickname+' · 账号资料')).to_be_visible()

            def login(page, email, password):
                page.get_by_label('QQ 邮箱').fill(email)
                page.get_by_label('平台密码', exact=True).fill(password)
                button(page, '登录并进入').click()

            first_email, other_email = [f'op-test-{secrets.token_hex(8)}@qq.com' for _ in range(2)]
            password, replacement = [secrets.token_hex(12) for _ in range(2)]
            register(a, first_email, password)
            a.get_by_label('昵称').fill('测试甲'); a.get_by_label('求职方向').fill('Java'); a.get_by_label('意向城市').fill('杭州')
            button(a, '保存并进入求职总览').click(); home(a, '测试甲')
            a.reload(); home(a, '测试甲')
            a.get_by_role('link', name='账号资料').click()
            a.get_by_label('昵称').fill('未提交修改')
            button(a, '取消修改').click(); home(a, '测试甲')

            a.get_by_role('link', name='账号资料').click()
            a.get_by_label('昵称').fill('测试甲新昵称')
            def drop_patch(route):
                assert route.request.method == 'PATCH'
                route.abort('failed')
            a.route('**/api/me/profile', drop_patch, times=1)
            button(a, '保存并进入求职总览').click()
            expect(a.get_by_role('alert')).to_be_visible()
            expect(a.get_by_label('昵称')).to_have_value('测试甲新昵称')
            assert first.request.get(base + '/api/me').json()['nickname'] == '测试甲'
            button(a, '重试保存').click(); home(a, '测试甲新昵称')
            assert first.request.get(base + '/api/me').json()['profileCompleted'] is True
            register(b, other_email, password); expect(b.get_by_label('昵称')).to_have_value('')
            assert other.request.get(base + '/api/me').json()['profileCompleted'] is False
            button(b, '保存并进入求职总览').click(); home(b)
            b.reload(); home(b)
            nav = a.get_by_role('navigation', name='工作空间导航')
            expect(nav.get_by_role('link')).to_have_count(7)
            nav.get_by_role('link',name='岗位库').click()
            a.get_by_role('button',name='收藏岗位',exact=True).first.click()
            expect(a.get_by_text('已加入我的收藏。')).to_be_visible()
            nav.get_by_role('link',name='求职总览').click()
            a.get_by_role('link',name='我的收藏（1）').click()
            a.get_by_role('button',name='取消收藏',exact=True).click()
            expect(a.get_by_text('还没有收藏岗位。')).to_be_visible()
            nav.get_by_role('link',name='我的简历').click()
            a.locator('input[type=file]').set_input_files(str(ROOT / 'samples' / 'm2' / 'resume-demo.md'))
            button(a,'保存新版本').click()
            expect(a.get_by_text('已保存新版本。',exact=False)).to_be_visible()
            nav.get_by_role('link',name='求职总览').click()
            expect(a.get_by_role('link',name='最新简历',exact=False)).to_be_visible()
            assert other.request.get(base + '/api/account/resume').json()['latestId'] is None
            for label in ['岗位匹配','求职材料','成长与进度','模拟面试']:
                nav.get_by_role('link',name=label).click()
                expect(a.get_by_role('heading',name=label,exact=True)).to_be_visible()
            a.go_back();expect(a.get_by_role('heading',name='成长与进度')).to_be_visible()
            assert first.request.get(base + '/api/resume').status == 404
            assert first.request.get(base + '/api/saved').status == 404
            a.get_by_role('link',name='账号资料').click()
            button(a, '退出登录').click(); expect(a.get_by_role('heading', name='登录个人空间')).to_be_visible()
            assert first.request.get(base + '/api/me').status == 401
            login(a, first_email, password); home(a, '测试甲新昵称')
            button(reset, '忘记密码？').click(); reset.get_by_label('QQ 邮箱').fill(first_email)
            read_code(reset, first_email, '重设密码'); reset.get_by_label('新密码').fill(replacement)
            button(reset, '重置密码').click(); expect(reset.get_by_text('密码已重置，请用新密码登录。')).to_be_visible()
            assert first.request.get(base + '/api/me').status == 401
            assert other.request.get(base + '/api/me').json()['email'] == other_email
            login(reset, first_email, password); expect(reset.get_by_role('alert')).to_be_visible()
            login(reset, first_email, replacement); home(reset, '测试甲新昵称')
            browser.close()
        print('PASS: local inbox, first save, home on refresh/login, edit cancel, failed save and retry, empty profile, two accounts, logout, password reset, revocation, closed legacy APIs')
    finally:
        mailbox.shutdown(); mailbox.server_close(); worker.join()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--port', type=int, default=18652, help='Local test-mail HTTP port')
    parser.add_argument('--mailbox', type=Path, default=ROOT / '.account-runtime' / 'mailbox', help='Matching local test inbox directory')
    args = parser.parse_args()
    main(args.port, args.mailbox)
