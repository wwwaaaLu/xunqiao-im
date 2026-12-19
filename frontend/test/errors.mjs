import { chromium } from 'playwright-core'
import assert from 'node:assert/strict'
const b = await chromium.launch({ channel: 'chrome' })
const origin = 'http://127.0.0.1:' + (process.env.XQ_PORT || 5217)
try {
  const p = await b.newPage()
  await p.goto(origin)
  await p.locator('#email').fill('im203@example.com')
  await p.locator('#password').fill(crypto.randomUUID().slice(0, 14))
  await p.locator('.login').click()
  await p
    .getByRole('alert')
    .filter({ hasText: /密码|登录失败/ })
    .waitFor({ timeout: 7000 })
  assert.equal(await p.locator('.client').count(), 0)
  console.log('invalid demo password rejected')
  // Abort the network call in this browser only. No synthetic data or responses.
  await p.route('**/api/user/login/password', (r) => r.abort('connectionfailed'))
  await p.locator('.login').click()
  await p.getByRole('alert').filter({ hasText: '无法连接服务' }).waitFor({ timeout: 5000 })
  assert.equal(await p.locator('.client').count(), 0)
  console.log('connection failure shown')
} finally {
  await b.close()
}
