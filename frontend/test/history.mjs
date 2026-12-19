import { chromium } from 'playwright-core'
import assert from 'node:assert/strict'
const origin = 'http://127.0.0.1:' + (process.env.XQ_PORT || 5217)
const b = await chromium.launch({ channel: 'chrome' })
const p = await b.newPage({ viewport: { width: 1360, height: 850 } })
p.setDefaultTimeout(15000)
const login = async (id) => {
  await p.goto(origin)
  await p.locator('#email').fill('im' + id + '@example.com')
  await p.locator('#password').fill(process.env.XQ_TEST_PASSWORD)
  await p.locator('.login').click()
  await p.getByText('已连接', { exact: true }).waitFor()
  await p.locator('.conversation').first().waitFor()
  await p.locator('.history').getByText('加载中…').waitFor({ state: 'hidden' })
}
const chat = (name) => p.locator('.conversation').getByText(name, { exact: true }).click()
const ids = () => p.locator('article').evaluateAll((nodes) => nodes.map((n) => n.dataset.messageId))
try {
  await login(201)
  await chat('讯桥202')
  await p.getByText('加载更早的消息').waitFor()
  await p.waitForTimeout(700)
  const first = await ids()
  assert.equal(first.length, 10)
  console.log(
    'timeline',
    await p.locator('.timeline').evaluate((el) => [el.scrollHeight, el.scrollTop, el.clientHeight]),
  )
  p.on('response', async (r) => {
    if (r.url().endsWith('message/history'))
      console.log('history row count', (await r.json()).data?.length)
  })
  await p.locator('.timeline').evaluate((el) => (el.scrollTop = 0))
  await p.waitForTimeout(1300)
  console.log('after', await p.locator('.history').innerText(), await p.locator('article').count())
  await p.screenshot({ path: 'evidence/history.png' })
  await p.locator('article').nth(10).waitFor()
  const all = await ids()
  assert.equal(all.length, new Set(all).size)
  assert.deepEqual(all.slice(-first.length), first)
  console.log('upward pagination, unique:', first.length, '->', all.length)
  // Delay an actual response until the user has moved to a different chat.
  let release
  const hold = new Promise((resolve) => (release = resolve))
  let started
  const intercepted = new Promise((resolve) => (started = resolve))
  await p.route(
    '**/api/message/history',
    async (route) => {
      started()
      await hold
      await route.continue()
    },
    { times: 1 },
  )
  await chat('讯桥202')
  await intercepted
  await chat('讯桥203')
  await p
    .locator('.chat h3')
    .getByText('讯桥203')
    .or(p.getByRole('heading', { name: '讯桥203', exact: true }))
    .first()
    .waitFor()
  await p.locator('.history').getByText('加载中…').waitFor({ state: 'hidden' })
  const next = await ids()
  release()
  await p.waitForTimeout(800)
  assert.deepEqual(await ids(), next)
  console.log('late history isolated')
  await p.getByRole('button', { name: '通讯录' }).click()
  await p.locator('.item').getByText('讯桥202', { exact: true }).click()
  await p.getByRole('button', { name: '发消息' }).click()
  await p.getByRole('heading', { name: '讯桥202', exact: true }).waitFor()
  console.log('friend profile to chat OK')
  await p.getByRole('button', { name: '设置' }).click()
  await p.getByRole('button', { name: '退出登录' }).click()
  await p.locator('#email').waitFor()
  await login(101)
  await p.locator('.conversation').filter({ hasText: '群聊好运红包' }).first().click()
  await p.locator('.envelope').last().click()
  await p.locator('dialog').getByText('已领完').waitFor()
  await p
    .locator('dialog')
    .getByText(/已记录 2/)
    .waitFor()
  assert.equal(await p.locator('dialog').getByText('领取红包').count(), 0)
  await p.screenshot({ path: 'evidence/settled.png' })
  await p.getByLabel('关闭').click()
  await p.screenshot({ path: 'evidence/main.png' })
  console.log('history packet details OK')
} finally {
  await b.close()
}
