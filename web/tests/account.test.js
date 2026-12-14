import test from 'node:test'
import assert from 'node:assert/strict'
import { accountClient, AccountError, localMailbox, verificationDelivery } from '../src/account.js'

test('SMTP verification directs users to their own QQ mailbox and never offers the local viewer', () => {
  const delivery = verificationDelivery('smtp', true, 'localhost', 'http://127.0.0.1:8081/#private')
  assert.equal(delivery.inbox, '')
  assert.match(delivery.hint, /QQ 邮箱/)
  assert.match(delivery.hint, /垃圾箱/)
  assert.match(delivery.accepted, /请求已受理/)
  assert.doesNotMatch(JSON.stringify(delivery), /虚构|本地测试|localhost|127\.0\.0\.1|已送达/)
  assert.equal(delivery.manual, '')
})

test('default local verification provides actionable local-only guidance', () => {
  const delivery = verificationDelivery(undefined, false, 'localhost', '')
  assert.match(delivery.hint, /不发送真实邮件/)
  assert.match(delivery.accepted, /本地测试收件箱/)
  assert.match(delivery.manual, /open-test-mailbox\.cmd/)
  const withLink = verificationDelivery('local', true, 'localhost', 'http://127.0.0.1:8081/')
  assert.equal(withLink.inbox, 'http://127.0.0.1:8081/')
  assert.equal(withLink.manual, '')
})

test('only local development on loopback may show a loopback test inbox link', () => {
  const inbox = 'http://127.0.0.1:18682/'
  assert.equal(localMailbox(true, 'localhost', inbox), inbox)
  for (const settings of [[false,'localhost',inbox],[true,'host.example',inbox],[true,'localhost',''],[true,'localhost','https://example.com/'],[true,'localhost','http://user@localhost:1234/'],[true,'localhost','javascript:alert(1)']]) {
    assert.equal(localMailbox(...settings), '')
  }
})

test('account operations use the same-origin session and never send an owner supplied by the form', async () => {
  const seen = []
  const api = accountClient(async (url, init) => {
    seen.push({url, init}); return new Response(JSON.stringify({email:'pilot@qq.com'}), {status:200, headers:{'Content-Type':'application/json'}})
  })
  await api.me(); await api.challenge('pilot@qq.com','register'); await api.register('test','123456','not-a-real-password'); await api.login('pilot@qq.com','not-a-real-password'); await api.profile({nickname:'小飞',targetRole:'Java',targetCity:'杭州',userId:18,email:'other@qq.com'}); await api.reset('test','123456','not-a-real-password'); await api.logout()
  assert.deepEqual(seen.map(({url})=>url), ['/api/me','/api/auth/challenges','/api/auth/register','/api/auth/login','/api/me/profile','/api/auth/reset-password','/api/auth/logout'])
  assert.deepEqual(seen.map(({init})=>init.method), ['GET','POST','POST','POST','PATCH','POST','POST'])
  assert.ok(seen.every(({init})=>init.credentials==='same-origin' && init.cache==='no-store'))
  assert.ok(seen.slice(1).every(({init})=>init.headers['X-Career-Local']==='1' && init.headers['Content-Type']==='application/json'))
  assert.deepEqual(JSON.parse(seen[4].init.body), {nickname:'小飞',targetRole:'Java',targetCity:'杭州'})
})

test('accepts an empty logout response, preserves rejection status, and does not present non-JSON as success', async () => {
  assert.equal(await accountClient(async()=>new Response(null,{status:204})).logout(), null)
  await assert.rejects(accountClient(async()=>Response.json({error:'登录已失效'},{status:401})).me(), e=> e instanceof AccountError && e.status===401 && e.message==='登录已失效')
  await assert.rejects(accountClient(async()=>new Response('<html>oops</html>')).me(),e=>e instanceof AccountError && !e.message.includes('<html>'))
})
