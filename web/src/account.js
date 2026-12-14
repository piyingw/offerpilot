export class AccountError extends Error {
  constructor(status, message) { super(message); this.status = status }
}

export function localMailbox(development, hostname, value) {
  const loopback = host => ['localhost', '127.0.0.1', '[::1]'].includes(host)
  if (!development || !loopback(hostname) || !value) return ''
  try {
    const url = new URL(value)
    return ['http:', 'https:'].includes(url.protocol) && loopback(url.hostname) && !url.username && !url.password ? url.href : ''
  } catch { return '' }
}

export function verificationDelivery(mode, development, hostname, mailboxUrl) {
  if (mode === 'smtp') return {
    inbox: '', manual: '',
    hint: '请到上方填写的 QQ 邮箱查收验证码。若未看到邮件，也请检查垃圾箱。',
    accepted: '请求已受理。如该邮箱可用于本次操作，请在 QQ 邮箱查收验证码。',
  }
  const inbox = localMailbox(development, hostname, mailboxUrl)
  return {
    inbox, manual: inbox ? '' : '在项目里双击 scripts/open-test-mailbox.cmd，点「刷新邮件」取码。请使用虚构的 @qq.com 地址。',
    hint: '当前使用本地测试收件箱，不发送真实邮件。',
    accepted: '请求已受理。如该邮箱可用于本次操作，请到本地测试收件箱查看验证码。',
  }
}

export function accountClient(transport = (...args) => fetch(...args)) {
  async function request(path, method = 'GET', body) {
    const init = { method, credentials: 'same-origin', cache: 'no-store', redirect: 'error', headers: { Accept: 'application/json' } }
    if (method !== 'GET') {
      Object.assign(init.headers, { 'Content-Type': 'application/json', 'X-Career-Local': '1' })
      init.body = JSON.stringify(body ?? {})
    }
    const response = await transport(path, init)
    if (response.status === 204) return null
    const data = await response.json().catch(() => null)
    if (!response.ok) throw new AccountError(response.status, typeof data?.error === 'string' ? data.error : '请求未完成，请稍后再试。')
    if (!data || typeof data !== 'object') throw new AccountError(response.status, '账号服务返回了无法识别的响应，请重试。')
    return data
  }
  return {
    me: () => request('/api/me'),
    challenge: (email, purpose) => request('/api/auth/challenges', 'POST', { email, purpose }),
    login: (email, password) => request('/api/auth/login', 'POST', { email, password }),
    register: (challengeId, code, password) => request('/api/auth/register', 'POST', { challengeId, code, password }),
    reset: (challengeId, code, password) => request('/api/auth/reset-password', 'POST', { challengeId, code, password }),
    profile: ({ nickname, targetRole, targetCity }) => request('/api/me/profile', 'PATCH', { nickname, targetRole, targetCity }),
    logout: () => request('/api/auth/logout', 'POST'),
  }
}
