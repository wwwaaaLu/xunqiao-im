import test from 'node:test'
import assert from 'node:assert/strict'
import { decode, merge, millis, cents } from '../src/protocol.ts'
test('parse long IDs and small IDs before Number rounding', () => {
  const data = decode(
    '{"code":200,"userId":101,"messageId":9213372036854775807,"totalAmount":3.21,"data":[9213372036854775806]}',
  )
  assert.deepEqual(data, {
    code: 200,
    userId: '101',
    messageId: '9213372036854775807',
    totalAmount: 3.21,
    data: ['9213372036854775806'],
  })
})
test('merge offline history and live frames without session crossover', () => {
  const m = {
    sessionId: '1',
    messageId: '5',
    createdTime: '2026-12-14 00:00:00',
    type: 0,
    body: { content: 'hi' },
  }
  const past = { ...m, createdTime: String(millis(m.createdTime) + 53) }
  const sorted = merge(
    [m],
    [past, { ...past, sessionId: '2', messageId: '6' }, { ...past, type: 103, messageId: '7' }],
    '1',
  )
  assert.deepEqual(sorted, [past])
  assert.equal(millis(m.createdTime), Date.UTC(2026, 11, 13, 16))
})
test('recover historical packet metadata', () => {
  const m = {
    type: 3,
    sessionId: '1',
    messageId: '1',
    body: { content: '{"redPacketId":9213372036854775807}' },
  }
  assert.equal(merge([], [m], '1')[0].body.redPacketId, '9213372036854775807')
})
test('cents do not truncate floats', () => {
  assert.deepEqual(['0.29', '1.1', '0.009', '-1', '1e2', '200'].map(cents), [29, 110, 0, 0, 0, 20000])
})
