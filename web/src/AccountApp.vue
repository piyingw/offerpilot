<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { accountClient, AccountError, verificationDelivery } from './account.js'
import wordmark from './assets/offer-signal-cut.svg'
import './account.css'
import AccountWorkspace from './AccountWorkspace.vue'
import ProfileFields from './ProfileFields.vue'

const api = accountClient()
const mail = verificationDelivery(import.meta.env.VITE_ACCOUNT_MAIL_MODE, import.meta.env.DEV, location.hostname,
  import.meta.env.DEV && import.meta.env.VITE_ACCOUNT_MAIL_MODE !== 'smtp' ? import.meta.env.VITE_TEST_MAILBOX_URL : '')
const screen = ref('checking'), mode = ref('login'), busy = ref(false), loading = ref(false)
const info = ref(''), problem = ref(''), profile = ref(null), heading = ref(null)
const retrySave = ref(false)
const fields = reactive({ email: '', password: '', code: '' })
const details = reactive({ nickname: '', targetRole: '', targetCity: '' })
const sent = ref(null)
const mailAddress = computed(() => fields.email.trim().toLowerCase())
const validChallenge = computed(() => sent.value?.email === mailAddress.value && sent.value?.purpose === mode.value)
const copy = {
  login: ['登录个人空间', '用绑定的 QQ 邮箱和平台密码登录，无需输入 QQ 密码。', '登录并进入'],
  register: ['创建个人账号', '验证邮箱后，设置一个仅用于本平台的密码。', '注册并进入'],
  reset: ['找回密码', '使用注册时绑定的邮箱验证身份，重新设置平台密码。', '重置密码'],
}
function announce(message = '', error = '') { info.value = message; problem.value = error }
function explain(error) { return error instanceof AccountError ? error.message : '无法连接账号服务，请检查网络后重试。' }
function focusHeading() { nextTick(() => heading.value?.focus()) }
function resetForm(nextMode) {
  mode.value = nextMode; sent.value = null; fields.code = ''; fields.password = ''; announce()
}
function discardUser() {
  history.replaceState(null,'',location.pathname+location.search)
  profile.value = null; Object.assign(details, {nickname:'', targetRole:'', targetCity:''})
  fields.email = ''; resetForm('login'); screen.value = 'auth'
}
function openSpace(data) {
  if (!data || typeof data.email !== 'string' || !data.email || typeof data.profileCompleted !== 'boolean') throw new AccountError(502, '未获取到完整的个人资料，请刷新后重试。')
  profile.value = data
  for (const key of Object.keys(details)) details[key] = data[key] ?? ''
  fields.email = ''; fields.password = ''; fields.code = ''; sent.value = null; retrySave.value = false
  screen.value = data.profileCompleted ? 'workspace' : 'editor'
}
async function interviewRequest(path,options={}){
  const response=await fetch(path,{...options,credentials:'same-origin',cache:'no-store',redirect:'error',headers:{Accept:'application/json','Content-Type':'application/json','X-Career-Local':'1'}})
  if(response.status===204)return null
  const data=await response.json().catch(()=>null)
  if(!response.ok){if(response.status===401){discardUser();announce('','登录已失效，请重新登录。')}throw new Error(data?.error||'请求未完成，请重试。')}
  return data
}
function cancelEditing(){openSpace(profile.value);location.hash='overview';announce()}
async function inspectSession() {
  if (loading.value || busy.value) return
  loading.value = true; screen.value = 'checking'; announce()
  try { openSpace(await api.me()) }
  catch (error) {
    discardUser()
    if (!(error instanceof AccountError && error.status === 401)) { screen.value = 'offline'; announce('', explain(error)) }
  } finally { loading.value = false }
}
function changeMode(nextMode) { if (!busy.value) { resetForm(nextMode); focusHeading() } }
function clearCode() { if (sent.value && sent.value.email !== mailAddress.value) { sent.value = null; fields.code = ''; announce() } }
function validEmail() {
  if (/^[a-z\d](?:[a-z\d._+-]{0,62}[a-z\d])?@qq\.com$/i.test(mailAddress.value)) return true
  announce('', '请输入有效的 @qq.com 邮箱。'); return false
}
async function sendCode() {
  if (busy.value || !validEmail()) return
  announce(); busy.value = true
  try {
    const email = mailAddress.value, purpose = mode.value
    const data = await api.challenge(email, purpose)
    if (typeof data?.challengeId !== 'string' || !data.challengeId) throw new AccountError(502, '未收到验证码请求编号，请重试。')
    sent.value = { email, purpose, id: data.challengeId }; fields.code = ''
    announce(mail.accepted)
  } catch (error) { announce('', explain(error)) }
  finally { busy.value = false }
}
async function submit() {
  if (busy.value || !validEmail()) return
  if (mode.value !== 'login' && !validChallenge.value) { announce('', '请先为当前邮箱获取验证码。'); return }
  announce(); busy.value = true
  try {
    if (mode.value === 'login') openSpace(await api.login(mailAddress.value, fields.password))
    else if (mode.value === 'register') openSpace(await api.register(sent.value.id, fields.code.trim(), fields.password))
    else { await api.reset(sent.value.id, fields.code.trim(), fields.password); resetForm('login'); announce('密码已重置，请用新密码登录。') }
    focusHeading()
  } catch (error) { announce('', explain(error)) }
  finally { busy.value = false }
}
function handlePrivateError(error) {
  if (error instanceof AccountError && error.status === 401) { discardUser(); announce('', '登录已失效，请重新登录。'); focusHeading() }
  else announce('', explain(error))
}
async function saveProfile() {
  if (busy.value) return
  announce(); busy.value = true
  try {
    const data = await api.profile(details)
    if (data?.profileCompleted !== true) throw new AccountError(502, '服务端尚未确认保存。')
    openSpace(data); location.hash='overview'; announce('个人资料已保存。'); focusHeading()
  } catch (error) {
    if (error instanceof AccountError && error.status === 401) handlePrivateError(error)
    else { retrySave.value = true; announce('', `${explain(error)} 填写的内容已保留，可重试保存。`) }
  }
  finally { busy.value = false }
}
async function logout() {
  if (busy.value) return
  announce(); busy.value = true
  try { await api.logout(); discardUser(); announce('已退出个人空间。'); focusHeading() }
  catch (error) { handlePrivateError(error) }
  finally { busy.value = false }
}
function recheck(event) { if (event.persisted) inspectSession() }
onMounted(() => { inspectSession(); window.addEventListener('pageshow', recheck) })
onBeforeUnmount(() => window.removeEventListener('pageshow', recheck))
</script>

<template>
  <div class="account-shell">
    <header v-if="screen!=='workspace'" class="account-bar"><div class="account-brand"><img :src="wordmark" width="92" height="33" alt="offer"><span>个人求职空间</span></div><span class="account-badge">{{ profile ? '已登录' : '账号中心' }}</span></header>
    <AccountWorkspace v-if="screen==='workspace'" :profile="profile" :request="interviewRequest"><template #messages><p v-if="problem" class="account-error" role="alert">{{problem}}</p><p v-if="info" class="account-info" role="status">{{info}}</p></template><section class="account-card ws-profile"><ProfileFields :profile="profile" :details="details" :busy="busy" :retry-save="retrySave" @save="saveProfile" @logout="logout" @cancel="cancelEditing"/></section></AccountWorkspace>
    <main v-else class="account-layout">
      <aside class="account-hero"><p class="account-kicker">OFFERPILOT　／　个人空间</p><h1>{{ profile ? '我的求职档案' : '从这里开始，' }}<br>{{ profile ? '由我管理。' : '准备下一份 offer。' }}</h1><p class="account-lead">{{ profile ? '设置你的称呼、求职方向和意向城市，让个人档案从这里开始。' : '用 QQ 邮箱建立个人账号，把求职目标保存在自己的空间里。' }}</p><ul class="account-steps"><li><b>01</b> 验证邮箱，建立账号</li><li><b>02</b> 登录个人空间</li><li><b>03</b> 完善求职资料</li></ul></aside>
      <section class="account-card" :aria-busy="busy || loading">
        <template v-if="screen === 'checking' || screen === 'offline'"><p class="account-kicker">账号服务</p><h2>{{ screen === 'checking' ? '正在检查登录状态…' : '暂时无法连接' }}</h2><button v-if="screen === 'offline'" class="account-primary" @click="inspectSession">重新连接</button></template>
        <template v-else-if="screen === 'auth'">
          <p class="account-kicker">账号中心</p><h2 ref="heading" tabindex="-1">{{ copy[mode][0] }}</h2><p class="account-desc">{{ copy[mode][1] }}</p>
          <div v-if="mode !== 'reset'" class="account-switch" aria-label="账号操作"><button v-for="name in ['login','register']" :key="name" type="button" :aria-pressed="mode === name" :disabled="busy" @click="changeMode(name)">{{ name === 'login' ? '登录' : '注册' }}</button></div>
          <form @submit.prevent="submit"><fieldset :disabled="busy"><label for="account-email">QQ 邮箱</label><input id="account-email" v-model="fields.email" type="email" autocomplete="username" placeholder="例如 123456@qq.com" maxlength="120" required @input="clearCode">
            <template v-if="mode !== 'login'"><label for="account-code">邮箱验证码</label><div class="account-inline"><input id="account-code" v-model="fields.code" inputmode="numeric" autocomplete="one-time-code" pattern="[0-9]{6}" maxlength="6" required title="请输入 6 位数字验证码" placeholder="6 位验证码"><button type="button" class="account-secondary" @click="sendCode">{{ validChallenge ? '重新获取' : '获取验证码' }}</button></div><p class="account-mailnote">{{ mail.hint }}<a v-if="mail.inbox" :href="mail.inbox" target="_blank" rel="noopener noreferrer">打开测试收件箱 ↗</a></p></template>
            <p v-if="mode !== 'login' && mail.manual" class="account-mailnote">{{ mail.manual }}</p>
            <label for="account-password">{{ mode === 'login' ? '平台密码' : mode === 'reset' ? '新密码' : '设置平台密码' }}</label><input id="account-password" v-model="fields.password" type="password" :autocomplete="mode === 'login' ? 'current-password' : 'new-password'" :minlength="mode === 'login' ? 1 : 8" :maxlength="mode === 'login' ? 72 : 64" required :placeholder="mode === 'login' ? '请输入平台密码' : '至少 8 位，不要使用 QQ 密码'">
            <button class="account-primary" type="submit">{{ busy ? '处理中…' : copy[mode][2] }}</button>
          </fieldset></form>
          <button class="account-link" type="button" :disabled="busy" @click="changeMode(mode === 'login' ? 'reset' : 'login')">{{ mode === 'login' ? '忘记密码？' : '返回登录' }}</button>
        </template>
        <template v-else-if="screen==='editor'"><ProfileFields :profile="profile" :details="details" :busy="busy" :retry-save="retrySave" @save="saveProfile" @logout="logout" @cancel="cancelEditing"/></template>
        <p v-if="problem" class="account-error" role="alert">{{ problem }}</p><p v-if="info" class="account-info" role="status">{{ info }}</p>
      </section>
    </main>
  </div>
</template>
