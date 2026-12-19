import { chromium } from 'playwright-core'
import WebSocket from 'ws'
import assert from 'node:assert/strict'
import { once } from 'node:events'
const origin = 'http://127.0.0.1:' + (process.env.XQ_PORT || 5217)
const url = origin.replace('http', 'ws') + '/socket'
const denied = new WebSocket(url, { origin: 'http://localhost:9999' })
await new Promise((resolve, reject) => {
  denied.once('error', resolve)
  denied.once('open', () => reject(Error('unexpected origin accepted')))
})
const wrong = new WebSocket(url, { origin })
await once(wrong, 'open')
wrong.send(JSON.stringify({ uri: 'invalid', token: 'invalid' }))
assert.equal((await once(wrong, 'close'))[0], 1008)
console.log('foreign origin and invalid destination refused')
const b = await chromium.launch({ channel: 'chrome' })
try {
  const p = await b.newPage()
  p.setDefaultTimeout(15000)
  let refreshed = 0,
    challenged = 0,
    closed = false
  p.on('websocket', (s) => {
    if (s.url() === url) s.on('close', () => (closed = true))
  })
  p.on('request', (r) => {
    if (r.url() === origin + '/api/user/refresh') refreshed++
  })
  await p.goto(origin)
  await p.locator('#email').fill('im203@example.com')
  await p.locator('#password').fill(process.env.XQ_TEST_PASSWORD)
  await p.locator('.login').click()
  await p.getByText('已连接', { exact: true }).waitFor()
  await p.locator('.conversation').first().waitFor()
  // Omit access credentials on two reads. The actual gateway must challenge
  // both requests and verify the current refresh token itself.
  await p.route('**/api/**', async (route) => {
    const req = route.request()
    if (challenged < 2 && /\/friend\?|\/get\/sessions\?/.test(req.url())) {
      challenged++
      const headers = req.headers()
      delete headers['access-token']
      await route.continue({ headers })
    } else await route.continue()
  })
  await p.getByLabel('刷新列表').click()
  await p.waitForResponse((r) => r.url() === origin + '/api/user/refresh' && r.status() === 200)
  await p.waitForTimeout(1200)
  assert.equal(challenged, 2)
  assert.equal(refreshed, 1)
  assert.equal(await p.locator('.toast').count(), 0)
  await p.reload()
  await p.getByText('已连接', { exact: true }).waitFor()
  console.log('2 real gateway challenges, 1 refresh, successful reconnect')
  await p.locator('.conversation').first().waitFor()
  await p.locator('.spin').waitFor({ state: 'hidden' })
  closed = false
  // Revoke the test user's session through the normal logout endpoint.
  const result = await p.evaluate(async () => {
    const user = JSON.parse(sessionStorage.getItem('xq.user'))
    const r = await fetch('/api/user/logout', {
      headers: { 'X-XQ-Client': 'web', 'Access-Token': user.accessToken },
    })
    return (await r.json()).code
  })
  assert.equal(result, 200)
  await p.getByLabel('刷新列表').dispatchEvent('click')
  await p.getByText('登录已失效或账号已在其他设备登录').waitFor()
  assert.equal(await p.evaluate(() => sessionStorage.getItem('xq.user') === null), true)
  await p.waitForTimeout(500)
  assert.equal(closed, true)
  console.log('session invalidation and WS teardown OK')
} finally {
  await b.close()
}
