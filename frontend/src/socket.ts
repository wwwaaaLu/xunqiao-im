import { ref, onUnmounted } from 'vue'
import { account, api, describe } from './api'
import { decode, type Message } from './protocol'

export function useSocket(receive: (m: Message) => void, sync: () => void, notify: (s: string) => void) {
  const status = ref('连接中')
  let ws: WebSocket | undefined,
    stopped = false,
    attempt = 0,
    connecting = false
  let beat: number, wait: number, retry: number, deadline: number
  function disconnect() {
    clearInterval(beat)
    clearTimeout(wait)
    clearTimeout(deadline)
    clearTimeout(retry)
    if (ws) {
      ws.onclose = null
      ws.onmessage = null
      ws.close()
      ws = undefined
    }
  }
  function schedule() {
    disconnect()
    if (stopped) return
    status.value = '已断开'
    if (navigator.onLine) retry = window.setTimeout(connect, Math.min(30000, 1500 * 2 ** attempt++))
  }
  async function connect() {
    if (connecting || stopped || !account.value) return
    connecting = true
    disconnect()
    status.value = '连接中'
    try {
      // refresh/uri shares a gateway prefix with refresh. Check authentication separately.
      const uid = account.value.userId
      await api('contact/' + uid + '/applyCount')
      const uri = await api<string>('user/refresh/uri?userId=' + uid)
      if (stopped || !account.value) return
      if (!uri) throw Error('未找到可用的实时节点')
      const s = (ws = new WebSocket('ws://' + location.host + '/socket'))
      deadline = window.setTimeout(schedule, 12000)
      s.onopen = () => {
        if (ws === s) s.send(JSON.stringify({ uri, token: account.value?.accessToken }))
      }
      s.onclose = schedule
      s.onmessage = ({ data }) => {
        if (data === 'ready') {
          clearTimeout(deadline)
          attempt = 0
          status.value = '已连接'
          beat = window.setInterval(() => {
            if (s.readyState !== 1) return schedule()
            s.send('ping')
            wait = window.setTimeout(schedule, 10000)
          }, 25000)
          sync()
        } else if (data === 'pong') clearTimeout(wait)
        else {
          try {
            receive(decode<Message>(data))
          } catch {
            notify('无法解析实时消息，请刷新会话')
          }
        }
      }
    } catch (e) {
      if (!attempt) notify(describe(e))
      schedule()
    } finally {
      connecting = false
    }
  }
  function send(obj: unknown) {
    if (!ws || ws.readyState !== 1 || status.value !== '已连接') throw Error('连接已断开，请重连后发送')
    ws.send(JSON.stringify(obj))
  }
  function stop() {
    stopped = true
    disconnect()
  }
  function resume() {
    if (status.value === '已断开') void connect()
  }
  function restore(e: PageTransitionEvent) {
    if (e.persisted) void connect()
  }
  window.addEventListener('pageshow', restore)
  window.addEventListener('online', resume)
  window.addEventListener('offline', schedule)
  window.addEventListener('pagehide', disconnect)
  onUnmounted(() => {
    stop()
    window.removeEventListener('pageshow', restore)
    window.removeEventListener('online', resume)
    window.removeEventListener('offline', schedule)
    window.removeEventListener('pagehide', disconnect)
  })
  return { connect, status, send, stop }
}
