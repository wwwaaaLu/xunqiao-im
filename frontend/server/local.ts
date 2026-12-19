import type { IncomingMessage, ServerResponse } from 'node:http'
import { randomUUID } from 'node:crypto'
import { mkdir, readFile, writeFile } from 'node:fs/promises'
import { resolve } from 'node:path'
import mysql, { type Pool, type RowDataPacket } from 'mysql2/promise'
import { parse } from 'lossless-json'

const root = resolve(process.cwd(), '../.local')
let pool: Pool | undefined
async function connection() {
  if (!pool) {
    const local = JSON.parse(await readFile(resolve(root, 'demo/local.json'), 'utf8'))
    pool ??= mysql.createPool({
      host: '127.0.0.1',
      port: 13306,
      database: 'infinitechat',
      user: local.MYSQL_USER,
      password: local.MYSQL_PASSWORD,
      connectionLimit: 4,
      connectTimeout: 4500,
      dateStrings: true,
      supportBigNumbers: true,
      bigNumberStrings: true,
      charset: 'utf8mb4',
    })
  }
  return pool.getConnection()
}
export function closePool() {
  void pool?.end()
  pool = undefined
}
class Problem extends Error {
  constructor(
    public status: number,
    message: string,
    public code = status,
  ) {
    super(message)
  }
}
function check(value: unknown): asserts value {
  if (!value) throw new Problem(400, '请求参数有误')
}
// Gateway validates the exact token. The caller cannot supply an account ID.
async function authenticate(gateway: string, req: IncomingMessage) {
  const token = req.headers['access-token']
  let user: string
  try {
    if (typeof token !== 'string') throw Error()
    user = JSON.parse(Buffer.from(token.split('.')[1], 'base64url').toString()).sub
    if (typeof user !== 'string' || !/^\d{1,19}$/.test(user)) throw Error()
  } catch {
    throw new Problem(401, '请重新登录', 40100)
  }
  const result = await fetch(gateway + '/api/user/get/sessions?userId=' + user, {
    headers: { 'Access-Token': token, 'Refresh-Token': String(req.headers['refresh-token'] || '') },
    signal: AbortSignal.timeout(6000),
    redirect: 'error',
  })
  const data = parse(await result.text(), null, (n) => n) as string[] | { code?: string }
  if (!result.ok || !Array.isArray(data)) {
    if (
      result.status === 401 &&
      data &&
      !Array.isArray(data) &&
      ['40100', '40103'].includes(data.code || '')
    )
      throw new Problem(401, '登录凭据需更新', Number(data.code))
    throw new Problem(503, '网关暂不可用')
  }
  return { user, sessions: data.map(String) }
}
async function query(path: string, uid: string, page: number, filter: string) {
  const db = await connection()
  try {
    await db.query('START TRANSACTION READ ONLY')
    if (path === 'groups') {
      const [rows] = await db.execute<RowDataPacket[]>(
        `
        SELECT s.session_id AS sessionId,s.name,m.user_id AS userId,m.role
        FROM user_session own JOIN session s ON s.session_id=own.session_id
        JOIN user_session m ON m.session_id=s.session_id
        WHERE own.user_id=? AND own.status=0 AND s.type=1 AND s.status=0 AND m.status=0
        ORDER BY m.role,m.user_id`,
        [uid],
      )
      return rows
    }
    const [balance] = await db.execute<RowDataPacket[]>(
      'SELECT balance FROM user_balance WHERE user_id=?',
      [uid],
    )
    if (!balance.length) throw new Problem(404, '未找到模拟余额账户')
    const [items] = await db.execute<RowDataPacket[]>(
      `
      SELECT l.balance_log_id AS logId,l.type,l.amount,l.related_id AS packetId,l.created_time AS createdTime,
             p.red_packet_wrapper_text AS wish,p.red_packet_type AS packetType,p.status,p.total_count AS totalCount,
             p.total_amount AS totalAmount,p.session_id AS sessionId
      FROM balance_log l LEFT JOIN red_packet p ON p.red_packet_id=l.related_id
      WHERE l.user_id=? AND (?='all' OR l.type=CAST(? AS UNSIGNED))
      ORDER BY l.created_time DESC,l.balance_log_id DESC LIMIT 11 OFFSET ${(page - 1) * 10}`,
      [uid, filter, filter === 'all' ? '0' : filter],
    )
    return { balance: balance[0].balance, items: items.slice(0, 10), more: items.length > 10 }
  } finally {
    try {
      await db.rollback()
      db.release()
    } catch {
      db.destroy()
    }
  }
}
const limit = 10 * 1024 * 1024
function imageType(data: Buffer) {
  if (data.subarray(0, 8).toString('hex') === '89504e470d0a1a0a') return 'image/png'
  if (data.subarray(0, 3).toString('hex') === 'ffd8ff') return 'image/jpeg'
  if (data.subarray(0, 4).toString() === 'RIFF' && data.subarray(8, 12).toString() === 'WEBP')
    return 'image/webp'
  if (/^GIF8[79]a/.test(data.subarray(0, 6).toString())) return 'image/gif'
  return 'application/octet-stream'
}
async function upload(req: IncomingMessage, dir: string) {
  const size = Number(req.headers['content-length'])
  if (!Number.isInteger(size) || size < 1 || size > limit)
    throw new Problem(413, '文件大小须在 1 字节至 10 MB 之间')
  const parts: Buffer[] = []
  let received = 0
  for await (const part of req) {
    received += part.length
    check(received <= limit)
    parts.push(part)
  }
  check(received === size)
  const bytes = Buffer.concat(parts)
  const type = imageType(bytes),
    id = randomUUID()
  await mkdir(dir, { recursive: true })
  await writeFile(resolve(dir, id), bytes, { flag: 'wx' })
  return { id, type, size }
}
export async function local(req: IncomingMessage, res: ServerResponse, gateway: string) {
  res.setHeader('Cache-Control', 'no-store')
  res.setHeader('X-Content-Type-Options', 'nosniff')
  res.setHeader('Content-Type', 'application/json')
  const ok = (data: unknown) => res.end(JSON.stringify({ code: 200, data }))
  try {
    const url = new URL(req.url!, 'http://127.0.0.1')
    const path = url.pathname.slice('/api/local/'.length)
    const { user, sessions } = await authenticate(gateway, req)
    if (req.method === 'GET' && (path === 'wallet' || path === 'groups')) {
      const page = Number(url.searchParams.get('page') || 1),
        filter = url.searchParams.get('type') || 'all'
      check(
        Number.isInteger(page) && page >= 1 && page <= 100000 && ['all', '0', '1', '2'].includes(filter),
      )
      return ok(await query(path, user, page, filter))
    }
    const match =
      /^files\/(\d{1,19})(?:\/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}))?$/.exec(
        path,
      )
    check(match)
    const [, sid, id] = match
    if (!sessions.includes(sid)) throw new Problem(403, '仅会话成员可访问附件')
    const db = await connection()
    try {
      const [rows] = await db.execute<RowDataPacket[]>(
        'SELECT 1 FROM user_session m JOIN session s ON s.session_id=m.session_id WHERE m.user_id=? AND m.session_id=? AND m.status=0 AND s.status=0 AND s.type IN (0,1)',
        [user, sid],
      )
      if (!rows.length) throw new Problem(403, '会话不可用')
    } finally {
      db.release()
    }
    const dir = resolve(root, 'im-attachments', sid)
    if (!id && req.method === 'POST') return ok(await upload(req, dir))
    check(id && req.method === 'GET')
    const bytes = await readFile(resolve(dir, id))
    res.setHeader('Content-Type', imageType(bytes))
    res.setHeader('Content-Disposition', 'attachment')
    res.end(bytes)
  } catch (e) {
    const failure =
      e instanceof Problem
        ? e
        : (e as NodeJS.ErrnoException).code === 'ENOENT'
          ? new Problem(404, '未找到本机附件或演示配置')
          : new Problem(503, '本地服务不可用，请检查网关、演示库和文件目录')
    res.writeHead(failure.status).end(JSON.stringify({ code: failure.code, message: failure.message }))
  }
}
