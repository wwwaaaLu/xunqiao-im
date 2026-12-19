import type { Message } from './protocol'
export interface Attachment {
  id: string
  name: string
  size: number
  type: string
}
export const maxSize = 10 * 1024 * 1024
const prefix = 'xq:attachment:1:'
export const pack = (a: Attachment) => prefix + JSON.stringify(a)
export function unpack(m?: Message): Attachment | undefined {
  const s = m?.body.content
  if (typeof s !== 'string' || !s.startsWith(prefix) || s.length > 1024 || ![0, 1].includes(m!.type))
    return
  try {
    const a = JSON.parse(s.slice(prefix.length))
    if (
      typeof a.id === 'string' &&
      /^[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}$/.test(a.id) &&
      typeof a.name === 'string' &&
      a.name.length <= 200 &&
      a.name.length > 0 &&
      Number.isInteger(a.size) &&
      a.size > 0 &&
      a.size <= maxSize &&
      ['image/jpeg', 'image/png', 'image/gif', 'image/webp', 'application/octet-stream'].includes(a.type)
    )
      return a
  } catch {
    /* plain text */
  }
}
export function label(a: Attachment) {
  return (a.type.startsWith('image/') ? '[图片] ' : '[文件] ') + a.name
}
export function sizeText(n: number) {
  return n < 1024
    ? n + ' B'
    : n < 1048576
      ? (n / 1024).toFixed(1) + ' KB'
      : (n / 1048576).toFixed(1) + ' MB'
}
export function safeName(value: string) {
  const name = value
    .replace(/[\x00-\x1f\u202a-\u202e\u2066-\u2069\\/:*?"<>|]/g, '_')
    .trim()
    .slice(0, 190)
  return /\.(png|jpg|jpeg|gif|webp|pdf|docx|xlsx|pptx|csv|zip|txt|md|mp3|mp4)$/i.test(name)
    ? name
    : name + '.download'
}
