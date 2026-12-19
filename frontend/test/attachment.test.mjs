import test from 'node:test'
import assert from 'node:assert/strict'
import { pack, unpack, safeName, maxSize, label } from '../src/attachment.ts'
import { signedYuan, yuan } from '../src/protocol.ts'
const file = {
  name: '方案.pdf',
  type: 'application/octet-stream',
  size: maxSize,
  id: '10000000-2222-3333-4444-555555555555',
}
const message = (item, type = 0) => ({ type, body: { content: pack(item) } })
test('attachment roundtrip, file names and thumbnail labels', () => {
  assert.deepEqual(unpack(message(file)), file)
  assert.equal(label(file), '[文件] 方案.pdf')
  assert.equal(
    label(unpack(message({ ...file, name: '照片.png', type: 'image/png' }, 1))),
    '[图片] 照片.png',
  )
  assert.equal(safeName('a/b.exe'), 'a_b.exe.download')
})
test('reject invalid attachment metadata', () => {
  for (const change of [
    { size: 0 },
    { size: maxSize + 1 },
    { id: '../file' },
    { type: 'text/html' },
    { name: '' },
  ]) {
    assert.equal(unpack(message({ ...file, ...change })), undefined)
  }
  assert.equal(unpack(message(file, 3)), undefined)
  assert.equal(unpack({ body: { content: 42 } }), undefined)
})
test('wallet renders fen with a single sign and no floating point loss', () => {
  assert.equal(signedYuan('-200', 0), '−2.00')
  assert.equal(signedYuan('200', 0), '−2.00')
  assert.equal(signedYuan('1', 1), '+0.01')
  assert.equal(signedYuan(10, 2), '+0.10')
  assert.equal(yuan('9007199254740993'), '90071992547409.93')
})
