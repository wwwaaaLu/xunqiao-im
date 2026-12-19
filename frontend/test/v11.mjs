import { chromium } from 'playwright-core'
import assert from 'node:assert/strict'
import { mkdir } from 'node:fs/promises'
const origin = 'http://127.0.0.1:5217'
const inbox = 'http://127.0.0.1:18025/api/v1/'
const email = 'v11-' + Date.now() + '@example.com'
const password = crypto.randomUUID().slice(0, 17)
await mkdir('evidence', { recursive: true })
const b = await chromium.launch({ channel: 'chrome' })
const p = await b.newPage({ viewport: { width: 1360, height: 850 } })
p.setDefaultTimeout(13000)
const button = (name) => p.getByRole('button', { name, exact: true }).click()
const snap = (name) => p.screenshot({ path: 'evidence/' + name + '.png' })
const seen = (text) => p.getByText(text, { exact: true }).first().waitFor()
const used = new Set()
async function verify() {
  await p.locator('#email').fill(email)
  await button('获取验证码')
  for (let i = 0; i < 18; i++) {
    await p.waitForTimeout(500)
    const list = await (await fetch(inbox + 'messages')).json()
    const mail = list.messages.find((m) => m.To.some((x) => x.Address === email) && !used.has(m.ID))
    if (mail) {
      used.add(mail.ID)
      const msg = await (await fetch(inbox + 'message/' + mail.ID)).json()
      await p.locator('#code').fill(msg.Text.match(/\d{6}/)[0])
      return
    }
  }
  throw Error('local SMTP did not receive mail')
}
try {
  await p.goto(origin)
  await snap('login11')
  await button('没有账号？立即注册')
  await snap('register')
  await p.getByPlaceholder('选填，默认使用邮箱前缀').fill('新桥测试')
  await verify()
  await p.locator('#password').fill(password)
  await p.locator('#confirm').fill(password)
  await button('注册并登录')
  await seen('已连接')
  console.log('registration + WebSocket OK')
  await button('个人资料')
  await p.locator('input[type=file]').setInputFiles('evidence/login11.png')
  await button('保存头像')
  await p.locator('.profile img').waitFor()
  await button('设置')
  await button('退出登录')
  await button('验证码登录')
  await verify()
  await button('登录')
  await seen('已连接')
  await p.locator('.profile img').waitFor()
  await button('个人资料')
  await snap('profile')
  assert.ok(await p.locator('dialog img').evaluate((e) => e.naturalWidth > 0))
  console.log('code login and avatar persistence OK')
} catch (e) {
  console.log(e.name, e.message.split('\n')[0], await p.locator('.warn').allTextContents())
  process.exitCode = 1
} finally {
  await b.close()
}
