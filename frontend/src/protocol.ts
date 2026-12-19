import { parse } from 'lossless-json'

// Parse the original numeric lexeme, before any rounding by the JS engine.
export function decode<T>(raw: string): T {
  return parse(
    raw,
    (key, v) => (/Id$/.test(key) && v != null ? String(v) : v),
    (n) => (/^-?\d{16,}$/.test(n) ? n : Number(n)),
  ) as T
}

export interface Person {
  userId: string
  nickname: string
  avatar?: string
  email?: string
  signature?: string
  description?: string
  sessionId?: string
  status?: number
}
export interface Application extends Person {
  msg: string
  status: number
  time: string
  isReceiver: number
}
export interface Account extends Person {
  accessToken: string
  refreshToken: string
  offlineTime?: number
  nettyUri: string
}
export interface Message {
  messageId: string
  senderId: string
  sessionId: string
  sessionType: number
  type: number
  createdTime: string
  clientMessageId?: string
  nickname?: string
  avatar?: string
  body: { content?: string; redPacketId?: string; redPacketWrapperText?: string; sessionName?: string }
}
export interface Packet {
  redPacketId: string
  senderId?: string
  senderNickname?: string
  redPacketType: number
  redPacketWrapperText?: string
  totalAmount: number
  totalCount: number
  receivedCount: number
  receivedAmount: number
  status: number
  receiveRecords?: {
    receiverId: string
    receiverNickname?: string
    amount: number
    receivedAt: string
  }[]
}
export const millis = (t: string) =>
  /^\d+$/.test(t)
    ? Number(t)
    : Date.parse(t.replace(' ', 'T') + (/Z$|[+-]\d\d:\d\d$/.test(t) ? '' : '+08:00'))
const formatter = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Shanghai',
  dateStyle: 'short',
  timeStyle: 'short',
})
export function stamp(t: string, short = false) {
  const ts = millis(t)
  if (!Number.isFinite(ts)) return ''
  const s = formatter.format(ts)
  return s.slice(0, 10) === formatter.format(Date.now()).slice(0, 10)
    ? s.slice(-5)
    : short
      ? s.slice(5, 10)
      : s.slice(5)
}
export function normalize(m: Message) {
  if (m.type === 3 && !m.body.redPacketId && m.body.content) {
    try {
      const b = decode<Message['body']>(m.body.content)
      if (b?.redPacketId) return { ...m, body: b }
    } catch {
      /* Old, unstructured packet */
    }
  }
  return m
}
export function merge(list: Message[], incoming: Message[], id: string) {
  const byId = new Map(list.map((m) => [m.messageId, m]))
  for (const m of incoming) {
    if (m.sessionId !== id || !m.messageId || m.type >= 100) continue
    const old = byId.get(m.messageId)
    if (!old || !m.clientMessageId) byId.set(m.messageId, normalize(m))
  }
  return [...byId.values()].sort(
    (a, b) => millis(a.createdTime) - millis(b.createdTime) || a.messageId.localeCompare(b.messageId),
  )
}
export function yuan(fen: string | number) {
  const digits = String(fen).replace(/^-/, '').padStart(3, '0')
  return (String(fen).startsWith('-') ? '-' : '') + digits.slice(0, -2) + '.' + digits.slice(-2)
}
export function signedYuan(fen: string | number, type: number) {
  return (type === 0 ? '−' : '+') + yuan(String(fen).replace(/^-/, ''))
}
export function cents(input: string) {
  if (!/^\d{1,7}(\.\d{1,2})?$/.test(input)) return 0
  const [whole, part = ''] = input.split('.')
  return Number(whole) * 100 + Number(part.padEnd(2, '0'))
}
