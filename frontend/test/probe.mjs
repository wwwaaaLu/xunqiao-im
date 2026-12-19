import WebSocket from 'ws'
import { parse, parseNumberAndBigInt } from 'lossless-json'
import assert from 'node:assert/strict'
const origin = 'http://127.0.0.1:' + (process.env.XQ_PORT || 5217)
async function api(path, body, user) {
  const r = await fetch(origin + '/api/' + path, {
    method: body ? 'POST' : 'GET',
    headers: {
      'X-XQ-Client': 'web',
      'Content-Type': 'application/json',
      ...(user ? { 'Access-Token': user.accessToken } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  })
  assert.equal(r.status, 200, path)
  const v = parse(await r.text(), null, parseNumberAndBigInt)
  if (v.code) assert.equal(Number(v.code), 200, path)
  return v.data ?? v
}
const users = await Promise.all(
  [201, 202].map(async (id) => {
    const u = await api('user/login/password', {
      email: 'im' + id + '@example.com',
      password: process.env.XQ_TEST_PASSWORD,
    })
    assert.equal(String(u.userId), String(id))
    const ws = new WebSocket(origin.replace('http', 'ws') + '/socket', { origin })
    await new Promise((resolve, reject) => {
      const timeout = setTimeout(() => reject(Error('timeout')), 12000)
      ws.on('error', reject)
      ws.on('open', () => ws.send(JSON.stringify({ uri: u.nettyUri, token: u.accessToken })))
      ws.on('message', (m) => {
        if (String(m) === 'ready') ws.send('ping')
        if (String(m) === 'pong') {
          clearTimeout(timeout)
          resolve()
        }
      })
    })
    console.log(id, 'login + netty pong', u.nettyUri)
    return { ws, u }
  }),
)
try {
  const u = users[0].u
  const ids = await api('user/get/sessions?userId=201', null, u)
  console.log('sessions', ids.length)
  console.log('friends', Number((await api('contact/201/friend', null, u)).total))
  console.log('applications', Number((await api('contact/201/apply', null, u)).total))
  for (const sessionId of ids) {
    console.log(
      'members',
      Object.keys(await api('user/get/nickname?sessionId=' + sessionId, null, u)).length,
    )
    const messages = await api(
      'message/history',
      { sessionId: String(sessionId), limit: 3, beforeTime: Date.now() },
      u,
    )
    console.log('history rows', messages.length)
  }
} finally {
  users.forEach(({ ws }) => ws.close())
}
