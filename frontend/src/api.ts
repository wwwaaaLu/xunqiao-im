import { shallowRef } from 'vue'
import { decode, type Account } from './protocol'

const key = 'xq.user'
export const account = shallowRef<Account | null>(JSON.parse(sessionStorage.getItem(key) || 'null'))
export const reason = shallowRef('')
export function save(a: Account) {
  sessionStorage.setItem(key, JSON.stringify(a))
  account.value = a
}
export function clear(message = '') {
  sessionStorage.removeItem('xq.enter')
  sessionStorage.removeItem(key)
  sessionStorage.removeItem('xq.sync')
  sessionStorage.removeItem('xq.groups')
  sessionStorage.removeItem('xq.room')
  account.value = null
  reason.value = message
}
export const describe = (error: unknown) =>
  error instanceof Error ? error.message : '操作失败，请稍后重试'
class Failure extends Error {
  constructor(
    public code: number,
    message: string,
  ) {
    super(message)
  }
}
async function request<T>(
  path: string,
  body?: unknown,
  auth?: Account | null,
  method = body ? 'POST' : 'GET',
): Promise<T> {
  const headers: Record<string, string> = { 'X-XQ-Client': 'web', 'Content-Type': 'application/json' }
  if (body instanceof Blob) headers['Content-Type'] = 'application/octet-stream'
  if (auth) {
    headers['Refresh-Token'] = auth.refreshToken
    if (path !== 'user/refresh') headers['Access-Token'] = auth.accessToken
  }
  const uncertain =
    method !== 'GET' && !path.startsWith('message/') ? '，操作结果未知，请先刷新核对' : ''
  let r: Response, v
  try {
    r = await fetch('/api/' + path, {
      method,
      headers,
      body: body instanceof Blob ? body : JSON.stringify(body),
      signal: AbortSignal.timeout(20000),
      cache: 'no-store',
    })
    if (
      r.ok &&
      path.startsWith('local/files/') &&
      method === 'GET' &&
      r.headers.get('Content-Disposition') === 'attachment'
    )
      return (await r.blob()) as T
    const raw = await r.text()
    v = raw ? decode<{ code?: number; data: T; message?: string }>(raw) : null
  } catch {
    throw Error('无法连接服务或响应异常' + uncertain)
  }
  const rawResult = path.startsWith('user/get/')
  if (!r.ok || !v || (v.code !== 200 && !(rawResult && v.code === undefined))) {
    const text =
      v?.code && v.message && v.message.length < 120 && !/eyJ|exception|sql|jdbc/i.test(v.message)
        ? v.message
        : '服务暂不可用（HTTP ' + r.status + '）' + uncertain
    throw new Failure(v?.code ?? r.status, text)
  }
  return v.code === 200 ? v.data : (v as T)
}
export function captcha(email: string) {
  return request<string>('user/sendCaptcha?targetEmail=' + encodeURIComponent(email))
}
export async function authenticate(
  mode: 'password' | 'code' | 'register',
  input: { email: string; password: string; code: string; confirmPassword: string; nickname: string },
) {
  const { email, password, code } = input
  const path = mode === 'register' ? 'user/register' : 'user/login/' + mode
  const user = await request<Account>(
    path,
    mode === 'register' ? input : mode === 'password' ? { email, password } : { email, code },
  )
  if (!user.accessToken || !user.refreshToken || !user.userId) throw Error('登录响应不完整')
  reason.value = ''
  save(user)
}
let refreshing: Promise<void> | undefined
function refresh(a: Account) {
  if (!refreshing) {
    refreshing = request<Pick<Account, 'accessToken' | 'refreshToken'>>('user/refresh', {}, a)
      .then((tokens) => {
        if (account.value === a) save({ ...a, ...tokens })
      })
      .catch((e) => {
        if (account.value === a && e instanceof Failure && [40100, 40104, 90003, 401].includes(e.code))
          clear('登录已失效，请重新登录')
        throw e
      })
      .finally(() => (refreshing = undefined))
  }
  return refreshing
}
export async function api<T>(path: string, body?: unknown, method?: string): Promise<T> {
  const startUser = account.value?.userId
  if (refreshing) await refreshing
  const a = account.value
  if (startUser !== a?.userId) throw Error('登录账号已变更')
  if (!a) throw Error('请先登录')
  try {
    return await request<T>(path, body, a, method)
  } catch (e) {
    if (e instanceof Failure && e.code === 40103) {
      // Only a definite gateway rejection can be replayed.
      if (account.value === a) await refresh(a)
      else if (refreshing) await refreshing
      if (
        account.value?.userId === a.userId &&
        (!body || path.startsWith('message/')) &&
        method !== 'DELETE'
      )
        return request<T>(path, body, account.value, method)
      throw Error('登录已更新，此操作未执行，请重新提交')
    }
    if (
      account.value === a &&
      e instanceof Failure &&
      [401, 40100, 40102, 40104, 40105, 50005, 90003].includes(e.code)
    )
      clear('登录已失效或账号已在其他设备登录')
    throw e
  }
}
export async function pages<T>(path: string) {
  const result: T[] = []
  for (let i = 1; ; i++) {
    const page = await api<{ list: T[]; hasNext: boolean }>(path + '?pageSize=100&pageNum=' + i)
    result.push(...page.list)
    if (!page.hasNext) return result
  }
}
