"""Exercise the account interview UI on the dedicated local-mail M3 integration instance."""

from pathlib import Path
from uuid import uuid4
import json
from playwright.sync_api import expect, sync_playwright

ROOT = Path(__file__).resolve().parents[1]
BASE = 'http://127.0.0.1:18655'
MAILBOX = ROOT / '.account-runtime' / 'm3-integration' / 'mailbox'


def main(live_preparation=False, live_interview=False):
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch(channel='msedge')
        ctx = browser.new_context()
        page = ctx.new_page()
        errors = []
        page.on('pageerror', lambda error: errors.append(str(error)))
        page.on('dialog', lambda dialog: dialog.accept())
        page.set_default_timeout(15000)
        button = lambda label: page.get_by_role('button', name=label, exact=True)
        page.goto(BASE)
        button('注册').click()
        expect(page.get_by_text('当前使用本地测试收件箱，不发送真实邮件。')).to_be_visible()
        email = f'op-m3-{uuid4().hex}@qq.com'
        page.get_by_label('QQ 邮箱').fill(email)
        with page.expect_response(lambda response: response.url.endswith('/api/auth/challenges')) as issued:
            button('获取验证码').click()
        assert issued.value.status == 202
        code = json.loads((MAILBOX / (issued.value.json()['challengeId']+'.json')).read_text(encoding='utf-8'))
        assert code['email'] == email and code['purpose'] == 'register'
        page.get_by_label('邮箱验证码').fill(code['code'])
        page.get_by_label('设置平台密码').fill(uuid4().hex)
        button('注册并进入').click()
        page.get_by_label('昵称').fill('面试验收')
        button('保存并进入求职总览').click()
        page.get_by_role('navigation').get_by_role('link', name='模拟面试').click()

        # A manually tracked real application is independent of all simulated activity.
        ledger=BASE+'/api/account/applications'
        assert ctx.request.get(ledger).json()==[]
        response=ctx.request.post(ledger,headers={'X-Career-Local':'1'},data={'company':'验收企业','title':'真实申请记录示例'})
        assert response.status==201
        initial=response.json(); tracked=ledger+'/'+str(initial['application']['id'])
        def unchanged():
            assert ctx.request.get(tracked).json()==initial
            assert len(ctx.request.get(ledger).json())==1
        def select_job():
            button('开始新面试').click()
            row = page.locator('article.choice').filter(has_text='青栈科技').filter(has_text='Java 后端开发实习生')
            expect(row).to_have_count(1)
            row.get_by_role('button',name='选择此岗位').click()

        select_job()
        button('导入或编辑我的简历').click()
        page.locator('input[type=file]').set_input_files(str(ROOT / 'samples' / 'm2' / 'resume-demo.md'))
        with page.expect_response(lambda r: r.url.endswith('/api/account/resume/versions') and r.request.method=='POST') as version:
            button('保存新版本').click()
        assert version.value.status == 201
        button('返回选岗流程，使用已保存版本').click()
        button('固定题练习').click()
        button('确认开练').click()
        button('生成第一题').click()
        answer = '我用合成数据验证分页查询，先测试输入边界，再用 EXPLAIN 比较索引调整前后的查询计划。'
        page.get_by_label('我的回答').fill(answer)
        button('保存草稿并退出').click();unchanged()
        ongoing=page.get_by_role('heading',name='继续上次面试').locator('..').get_by_role('button')
        ongoing.click()
        expect(page.get_by_label('我的回答')).to_have_value(answer)
        page.reload()
        expect(page.get_by_label('我的回答')).to_have_value(answer)
        button('保存回答').click()
        button('结束本场面试').click()
        button('开始离线复盘').click()
        expect(page.get_by_role('heading',name='确认学习建议')).to_be_visible(timeout=90000)
        checkbox=page.get_by_role('checkbox',name='采纳：',exact=False).first
        checkbox.check()
        task='通过真实界面确认的复练任务'
        page.get_by_label('任务名称').fill(task)
        button('确认并写入选中任务').click()
        expect(page.get_by_text(task,exact=True)).to_be_visible(timeout=90000)
        page.reload()
        expect(page.get_by_text(task,exact=True)).to_be_visible()
        button('返回面试列表').click()
        select_job()
        button('固定题练习').click()
        page.get_by_label('复练重点').select_option(label=task)
        button('确认开练').click()
        button('生成第一题').click()
        expect(page.get_by_role('heading',name='本场复练重点：',exact=False)).to_contain_text(task)
        assert not errors, errors
        assert ctx.request.get(BASE+'/api/account/saved').json()==[]
        assert len(ctx.request.get(BASE+'/api/interviews').json())==2
        nav=page.get_by_role('navigation',name='工作空间导航')
        nav.get_by_role('link',name='成长与进度').click()
        expect(page.get_by_text(task,exact=True)).to_be_visible()
        assert len(ctx.request.get(BASE+'/api/account/learning-tasks').json())==1
        page.locator('article').filter(has_text=task).get_by_role('button',name='据此创建任务').click()
        page.get_by_label('技能名称').fill('SQL');button('保存成长任务').click();button('开始任务').click();button('标记完成').click()
        expect(button('重新打开')).to_be_visible()
        plan=ctx.request.get(BASE+'/api/account/growth/plans').json()[0]
        assert plan['status']=='done' and plan['sources'][0]['sessionId'] and plan['sources'][0]['turnNo']==1
        unchanged()
        nav.get_by_role('link',name='岗位库').click()
        card=page.locator('article').filter(has_text='青栈科技').filter(has_text='Java 后端开发实习生')
        card.get_by_role('button',name='收藏岗位').click()
        expect(card.get_by_role('button',name='取消收藏')).to_be_visible()
        nav.get_by_role('link',name='岗位匹配').click()
        button('建立工作台').click()
        button('用 DeepSeek 分析').click()
        button('取消，不发送').click()
        prep=ctx.request.get(BASE+'/api/account/workbenches').json()[0]['id']
        base=BASE+f'/api/account/workbenches/{prep}'
        assert ctx.request.get(base+'/gap').json()==[]
        if live_preparation:
            button('用 DeepSeek 分析').click();button('同意并发送给 DeepSeek').click()
            expect(page.get_by_text('报告 #',exact=False).first).to_be_visible(timeout=120000)
            assert ctx.request.get(base+'/gap').json()[0]['modelMode']=='deepseek'
        nav.get_by_role('link',name='求职材料').click()
        button('打开该版本已有的工作台').click();button('生成求职信').click()
        if live_preparation:
            button('同意并发送给 DeepSeek').click();expect(button('确认另存')).to_be_visible(timeout=120000)
            button('确认另存').click();expect(button('编辑材料')).to_be_visible()
            page.reload();button('打开该版本已有的工作台').click();expect(button('编辑材料')).to_be_visible()
            assert ctx.request.get(base+'/materials').json()[0]['modelMode']=='deepseek'
        else:
            button('取消，不发送').click()
        if live_interview:
            nav.get_by_role('link',name='模拟面试').click();select_job()
            button('DeepSeek 面试').click();button('同意并开始面试').click();button('生成第一题').click()
            expect(page.get_by_label('我的回答')).to_be_visible(timeout=120000)
            page.get_by_label('我的回答').fill('我在合成订单样本上对比了执行计划，针对分页过滤条件增加组合索引，并用边界用例验证结果没有变化。')
            button('查看脱敏回答').click();button('同意并保存回答').click();button('结束本场面试').click()
            button('用 DeepSeek 复盘').click();button('同意并提交复盘').click()
            expect(page.get_by_role('heading',name='确认学习建议')).to_be_visible(timeout=150000)
            assert len(ctx.request.get(BASE+'/api/account/learning-tasks').json())==1
            button('全部跳过').click()
            sid=page.url.rsplit('/',1)[-1];review_path=BASE+'/api/interviews/'+sid+'/review'
            import time
            deadline=time.monotonic()+30
            while time.monotonic()<deadline and ctx.request.get(review_path).json()['state']!='completed':time.sleep(.4)
            assert ctx.request.get(review_path).json()['state']=='completed'
            assert len(ctx.request.get(BASE+'/api/account/learning-tasks').json())==1
            print('PASS: synthetic live DeepSeek interview, answer disclosure, live review, explicit skip without new tasks')
        unchanged()
        print('PASS: application revision, stage and history untouched by simulated activity')
        print('PASS: owned learning tasks and preparation workspace; provider path:', 'live DeepSeek gap + persisted cover letter' if live_preparation else 'cancellation without send')
        assert not errors, errors
        browser.close()
        print('PASS: register/profile -> global interview -> public job without favorite -> private Markdown resume -> practice -> draft/refresh -> answer -> offline review -> confirm -> explicit cross-session practice')


if __name__ == '__main__':
    import argparse
    parser=argparse.ArgumentParser()
    parser.add_argument("--live-preparation",action="store_true",help="Send synthetic demo inputs to DeepSeek; may incur charges")
    parser.add_argument("--live-interview",action="store_true",help="Use a synthetic interview for live DeepSeek questions and review; may incur charges")
    args=parser.parse_args()
    if args.live_preparation or args.live_interview:
        import os
        if os.environ.get('CAREER_M3_LIVE_SYNTHETIC')!='1': parser.error('Set CAREER_M3_LIVE_SYNTHETIC=1 for paid synthetic tests')
    main(args.live_preparation,args.live_interview)
