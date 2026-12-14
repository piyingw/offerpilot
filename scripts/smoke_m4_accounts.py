"""M4 browser acceptance, isolated local test mailbox only; no SMTP/model calls."""
from pathlib import Path
import json
from uuid import uuid4
from playwright.sync_api import sync_playwright, expect

ROOT=Path(__file__).resolve().parents[1]
BASE='http://127.0.0.1:18655'
MAIL=ROOT/'.account-runtime'/'m3-integration'/'mailbox'
def register(ctx):
    email=f'm4-{uuid4().hex}@qq.com'; headers={'X-Career-Local':'1'}
    send=lambda path,data:ctx.request.post(BASE+path,headers=headers,data=data)
    challenge=send('/api/auth/challenges',{'email':email,'purpose':'register'});assert challenge.status==202
    code=json.loads((MAIL/(challenge.json()['challengeId']+'.json')).read_text(encoding='utf8'))['code']
    assert send('/api/auth/register',{'challengeId':challenge.json()['challengeId'],'code':code,'password':uuid4().hex}).ok
    assert ctx.request.patch(BASE+'/api/me/profile',headers=headers,data={'nickname':'验收用户','targetRole':'研发','targetCity':''}).ok

def main():
    with sync_playwright() as pw:
        browser=pw.chromium.launch(channel='msedge'); first=browser.new_context(viewport={'width':375,'height':780}); second=browser.new_context();register(first); register(second)
        page=first.new_page();errors=[];page.on('pageerror',lambda e:errors.append(str(e)));page.on('dialog',lambda d:d.accept());button=lambda n:page.get_by_role('button',name=n,exact=True)
        page.goto(BASE+'/#growth/plans'); button('添加成长任务').click();page.get_by_label('技能名称').fill('SQL');page.get_by_label('任务名称').fill('对比执行计划');page.get_by_label('截止日期').fill('2026-12-30');button('保存成长任务').click();button('开始任务').click();button('标记完成').click();expect(button('重新打开')).to_be_visible();page.reload();expect(button('重新打开')).to_be_visible()
        button('编辑任务').click();page.get_by_label('练习记录').fill('已用合成订单验证');button('保存成长任务').click();expect(page.get_by_text('已用合成订单验证',exact=True)).to_be_visible()
        assert second.request.get(BASE+'/api/account/growth/plans').json()==[]
        assert page.evaluate('document.documentElement.scrollWidth<=innerWidth')
        page.get_by_role('link',name='求职投递跟踪').click();button('新增申请记录').click();page.get_by_label('公司名称').fill('验收企业');page.get_by_label('申请岗位').fill('开发实习生');page.get_by_label('下次跟进日期').fill('2026-12-01');button('保存申请记录').click()
        page.get_by_label('新的申请阶段').select_option('applied');page.get_by_label('本次变更说明').fill('由用户在官网提交');button('确认更新阶段').click();expect(page.get_by_text('由用户在官网提交',exact=True)).to_be_visible();page.reload();page.locator('.at-row').first.click();expect(page.get_by_text('由用户在官网提交',exact=True)).to_be_visible();assert page.evaluate('document.documentElement.scrollWidth<=innerWidth')
        record=first.request.get(BASE+'/api/account/applications').json()[0];assert second.request.get(BASE+'/api/account/applications/'+str(record['id'])).status==404
        page.goto(BASE+'/#overview');expect(page.get_by_role('link',name='我的申请 1 条 · 到期跟进 1 条 →')).to_be_visible();page.get_by_role('link',name='我的申请 1 条 · 到期跟进 1 条 →').click();page.locator('.at-row').first.click();button('删除申请').click();expect(page.get_by_text('还没有真实申请记录。')).to_be_visible();page.goto(BASE+'/#growth/plans');button('删除任务').click();expect(page.get_by_text('对比执行计划',exact=True)).to_have_count(0);assert not errors,errors
        browser.close();print('PASS: M4 manual learning and application CRUD, persisted status + timeline, isolated accounts, overview follow-up and 375px navigation')
if __name__=='__main__':main()
