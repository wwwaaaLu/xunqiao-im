import { WebSocket, WebSocketServer } from 'ws'
import type { Plugin } from 'vite'
import { local, closePool } from './local'
import { request } from 'node:http'

function loopback(port: number) {
  if (!Number.isInteger(port) || port < 1024 || port > 65535) throw Error('本机端口不合法')
  return '127.0.0.1:' + port
}

export function bridge(port: number): Plugin {
  const host = loopback(port)
  const origin = 'http://' + host
  const gateway = 'http://' + loopback(Number(process.env.XQ_GATEWAY_PORT || 10010))
  const target = loopback(Number(process.env.XQ_NETTY_PORT || 9101)) + '/ws/netty'
  const routes =
    /^\/api\/(user\/(login\/(password|code)|register|sendCaptcha|update\/avatar|refresh(\/uri)?|logout|get\/(sessions|nickname|receivers))|contact\/\d+\/(friend(\/\d+)?|apply|applyCount|application\/[12]|user\/search)|group(\/invite)?|message\/(history|offline)|chat\/redPacket\/(send|receive|basic)?)$/
  return {
    name: 'xunqiao-local',
    configureServer(server) {
      server.httpServer?.on('close', closePool)
      server.middlewares.use((req, res, next) => {
        if (req.headers.host !== host || (req.headers.origin && req.headers.origin !== origin)) {
          res.writeHead(403).end()
          return
        }
        const path = req.url || ''
        if (!path.startsWith('/api/')) return next()
        if (path.startsWith('/api/local/') && req.headers['x-xq-client'] === 'web') {
          void local(req, res, gateway)
          return
        }
        if (
          !routes.test(path.split('?')[0]) ||
          req.headers['x-xq-client'] !== 'web' ||
          !['GET', 'POST', 'DELETE'].includes(req.method || '')
        ) {
          res.writeHead(403).end()
          return
        }
        const headers: Record<string, string> = { 'content-type': 'application/json' }
        for (const name of ['access-token', 'refresh-token']) {
          const value = req.headers[name]
          if (typeof value === 'string') headers[name] = value
        }
        const upstream = request(gateway + path, { method: req.method, headers }, (response) => {
          res.writeHead(response.statusCode || 502, {
            'content-type': 'application/json',
            'cache-control': 'no-store',
          })
          response.on('error', () => res.destroy()).pipe(res)
        })
        upstream.setTimeout(18000, () => upstream.destroy())
        upstream.on('error', () => {
          if (!res.headersSent) res.writeHead(502).end()
          else res.destroy()
        })
        res.on('close', () => upstream.destroy())
        if (path.split('?')[0] === '/api/user/update/avatar') {
          // Match the actor to the same token verified by Gateway. Never forward an arbitrary userId.
          let raw = ''
          req.setEncoding('utf8')
          req.on('data', (chunk) => {
            if (raw.length <= 4096) raw += chunk
          })
          req.on('end', () => {
            try {
              const { sub } = JSON.parse(
                Buffer.from(headers['access-token'].split('.')[1], 'base64url').toString(),
              )
              const { uri } = JSON.parse(raw)
              if (
                !/^\d+$/.test(sub) ||
                typeof uri !== 'string' ||
                uri.length > 1024 ||
                !/^data:image\/webp;base64,[A-Za-z0-9+/]+=*$/.test(uri)
              )
                throw Error()
              upstream.end(JSON.stringify({ userId: sub, uri }))
            } catch {
              res.writeHead(400).end()
              upstream.destroy()
            }
          })
        } else req.pipe(upstream)
      })
      const wss = new WebSocketServer({ noServer: true, maxPayload: 65536, perMessageDeflate: false })
      server.httpServer?.on('upgrade', (req, socket, head) => {
        if (req.url !== '/socket') return // Let Vite validate its own HMR socket.
        if (req.headers.host !== host || req.headers.origin !== origin) {
          socket.destroy()
          return
        }
        wss.handleUpgrade(req, socket, head, (client) => {
          let upstream: WebSocket | undefined
          const timer = setTimeout(() => client.terminate(), 10000)
          client.on('error', () => client.terminate())
          client.on('close', () => {
            clearTimeout(timer)
            upstream?.terminate()
          })
          client.once('message', (data, binary) => {
            try {
              const { uri, token } = JSON.parse(data.toString())
              if (
                binary ||
                uri !== target ||
                typeof token !== 'string' ||
                !/^[\w.-]{12,4096}$/.test(token)
              ) {
                client.close(1008)
                return
              }
              const netty = (upstream = new WebSocket('ws://' + target, {
                headers: { Authorization: token },
                handshakeTimeout: 8000,
                perMessageDeflate: false,
                maxPayload: 65536,
              }))
              netty.on('error', () => client.close(1011))
              netty.on('close', () => client.close(1011))
              netty.once('open', () => {
                clearTimeout(timer)
                if (client.readyState !== WebSocket.OPEN) return netty.terminate()
                client.send('ready')
                client.on('message', (msg, isBinary) => {
                  if (isBinary || netty.bufferedAmount > 262144 || netty.readyState !== WebSocket.OPEN)
                    return client.close(1008)
                  netty.send(msg, { binary: false })
                })
                netty.on('message', (msg) => {
                  if (client.bufferedAmount > 524288) return client.terminate()
                  if (client.readyState === WebSocket.OPEN) client.send(msg, { binary: false })
                })
              })
            } catch {
              client.close(1008)
            }
          })
        })
      })
      server.httpServer?.on('close', () => wss.clients.forEach((c) => c.terminate()))
    },
  }
}
