import { computed, nextTick, onMounted, onUnmounted, reactive, ref } from 'vue'
import { account, api, describe, pages } from './api'
import { millis, merge, type Message, type Person } from './protocol'
import { useSocket } from './socket'

const PAGE_SIZE = 10
export interface Room {
  id: string
  name: string
  official?: string
  alias?: string
  muted?: boolean
  roles?: Record<string, number>
  peer?: Person
  group: boolean
  avatar?: string
  names: Record<string, string>
  messages: Message[]
  unread: number
  loading: boolean
  error: string
  end: boolean
  before?: number
  draft: string
}
export function useRooms(notify: (s: string) => void) {
  const me = account.value!
  const key = 'xq.prefs.' + me.userId
  const prefs = reactive<
    Record<string, { alias?: string; muted?: boolean; pin: boolean; ids: string[]; read: number }>
  >(JSON.parse(localStorage.getItem(key) || '{}'))
  const pref = (id: string) => (prefs[id] ??= { pin: false, ids: [], read: 0 })
  function persist() {
    localStorage.setItem(key, JSON.stringify(prefs))
  }
  const pinned = (id: string) => !!prefs[id]?.pin
  function applyGroup(r: Room) {
    r.alias = prefs[r.id]?.alias
    r.muted = prefs[r.id]?.muted
    r.name = r.alias || r.official || r.name
  }
  function preferences(id: string, alias: string, muted: boolean) {
    const r = rooms[id]
    if (!r?.group) return
    Object.assign(pref(id), { alias: alias.trim(), muted })
    persist()
    applyGroup(r)
    notify('已保存本机群设置')
  }
  function togglePin(id: string) {
    pref(id).pin = !pinned(id)
    persist()
  }
  function markRead(r: Room) {
    if (document.hidden || stopped) return
    const p = pref(r.id)
    p.ids = []
    p.read = Date.now()
    r.unread = 0
    persist()
  }
  function incoming(r: Room, list: Message[], offline = false) {
    const p = pref(r.id)
    for (const m of list) {
      if (m.senderId === me.userId || m.type >= 100 || p.ids.includes(m.messageId)) continue
      if (offline && millis(m.createdTime) <= Math.max(p.read, lastSyncStart)) continue
      p.ids.push(m.messageId)
    }
    r.unread = p.ids.length
    persist()
  }
  const contact = 'contact/' + me.userId + '/'
  const friends = ref<Person[]>([])
  const count = ref(0)
  const rooms = reactive<Record<string, Room>>({})
  const current = ref(sessionStorage.getItem('xq.room') || '')
  const room = computed(() => rooms[current.value])
  const scroller = ref<HTMLElement>()
  const pending = reactive<Record<string, { id: string; text: string; lost: boolean }>>({})
  const groups: Record<string, string> = JSON.parse(sessionStorage.getItem('xq.groups') || '{}')
  const loading = ref(false)
  let stopped = false,
    revision = 0
  const socket = useSocket(receive, sync, notify)
  function groupKnown(id: string, name = '') {
    groups[id] = name || groups[id] || ''
    if (!stopped) sessionStorage.setItem('xq.groups', JSON.stringify(groups))
  }
  function bottom(r: Room) {
    nextTick(() => {
      if (scroller.value && room.value === r) scroller.value.scrollTop = scroller.value.scrollHeight
    })
  }
  function ingest(r: Room, items: Message[]) {
    r.messages = merge(r.messages, items, r.id)
    for (const m of items) {
      if (m.clientMessageId && m.senderId === me.userId && pending[m.clientMessageId]?.id === r.id)
        delete pending[m.clientMessageId]
    }
  }
  function receive(m: Message) {
    if (m.type >= 100) {
      if (m.type === 103 && m.sessionId) groupKnown(m.sessionId, m.body?.sessionName)
      window.setTimeout(() => {
        if (!stopped) void refresh()
      }, 450)
      return
    }
    const r = rooms[m.sessionId]
    if (!r) {
      void refresh().then(() => {
        if (!stopped && rooms[m.sessionId]) receive(m)
      })
      return
    }
    const el = scroller.value
    const follow =
      m.senderId === me.userId || !el || el.scrollHeight - el.scrollTop - el.clientHeight < 100
    const length = r.messages.length
    ingest(r, [m])
    if (r === room.value && follow && !document.hidden && el?.clientHeight) {
      bottom(r)
      markRead(r)
    } else if (length !== r.messages.length) incoming(r, [m])
  }
  function submit(attachment?: { content: string; label: string; type: number; sessionId: string }) {
    const r = room.value,
      text = attachment?.content || r?.draft.trim()
    if (attachment && attachment.sessionId !== r?.id) {
      notify('已切换会话，附件未发送')
      return
    }
    if (!text || !r || (!r.peer && !r.group)) return
    const clientMessageId = crypto.randomUUID()
    try {
      socket.send({
        sessionId: r.id,
        sessionType: r.group ? 1 : 0,
        receiverId: r.peer?.userId,
        type: attachment?.type ?? 0,
        clientMessageId,
        body: { content: text },
      })
      pending[clientMessageId] = { id: r.id, text: attachment?.label || text, lost: false }
      if (!attachment) r.draft = ''
      bottom(r)
      window.setTimeout(() => {
        if (pending[clientMessageId]) pending[clientMessageId].lost = true
      }, 10000)
    } catch (e) {
      notify(describe(e))
    }
  }
  function history(id: string, limit: number, beforeTime = Date.now() + 1) {
    return api<Message[]>('message/history', { sessionId: id, beforeTime, limit })
  }
  async function load(r: Room, older = false) {
    if (stopped || !r || r.loading || (older && r.end)) return
    r.loading = true
    r.error = ''
    const el = scroller.value
    let height = 0
    try {
      const list = await history(r.id, PAGE_SIZE, older ? r.before : undefined)
      height = el?.scrollHeight || 0
      ingest(r, list)
      if (older || !r.before) {
        r.end = list.length < PAGE_SIZE
        if (list.length) r.before = Number(list.at(-1)!.createdTime)
      }
    } catch (e) {
      r.error = describe(e)
    } finally {
      r.loading = false
    }
    await nextTick()
    if (room.value !== r || r.error) return
    if (older && el) el.scrollTop += el.scrollHeight - height
    else bottom(r)
  }
  function select(id: string) {
    const r = rooms[id]
    if (!r || stopped) return
    current.value = id
    sessionStorage.setItem('xq.room', id)
    nextTick(() => {
      if (room.value === r && scroller.value?.clientHeight) markRead(r)
    })
    bottom(r)
    void load(r)
  }
  async function details(id: string, people: Person[]) {
    const peer = people.find((p) => p.sessionId === id && p.status === 0)
    const [members, names, last] = await Promise.all([
      api<(string | number)[]>('user/get/receivers?sessionId=' + id).then((x) => x.map(String)),
      api<Record<string, string>>('user/get/nickname?sessionId=' + id),
      history(id, 1).catch(() => null),
    ])
    if (!members.includes(me.userId) || members.includes('111111111') || last?.[0]?.sessionType === 2)
      return
    for (const uid of members) names[uid] ||= uid
    const type = last?.[0]?.sessionType
    const group =
      !peer &&
      (type === 1 ||
        (type === undefined &&
          (id in groups ||
            members.length > 2 ||
            (members.length === 2 &&
              people.some((p) => p.sessionId && p.sessionId !== id && members.includes(p.userId))))))
    const label = members.map((uid) => names[uid]).join('、')
    const name = peer?.nickname || groups[id] || (group ? label : '会话 ' + id.slice(-6))
    return { id, group, names, name, peer, avatar: peer?.avatar, last }
  }
  async function refresh() {
    if (stopped) return
    const rev = ++revision
    loading.value = true
    try {
      const [people, ids, unread, members] = await Promise.all([
        pages<Person>(contact + 'friend'),
        api<(string | number)[]>('user/get/sessions?userId=' + me.userId),
        api<{ count: number }>(contact + 'applyCount'),
        api<{ sessionId: string; userId: string; role: number; name: string }[]>('local/groups').catch(
          () => [],
        ),
      ])
      const keys = ids.map(String)
      const infos = []
      for (let i = 0; i < keys.length; i += 4) {
        const batch = await Promise.allSettled(keys.slice(i, i + 4).map((id) => details(id, people)))
        if (rev !== revision || stopped) return
        for (const item of batch) {
          if (item.status === 'fulfilled') infos.push(item.value)
          else notify('部分会话无法加载，点击刷新重试')
        }
      }
      if (rev !== revision || stopped) return
      knownIds = [...keys].sort().join()
      friends.value = people
      count.value = unread.count
      for (const id of Object.keys(rooms)) if (!keys.includes(id)) delete rooms[id]
      for (const info of infos) {
        if (!info) continue
        const { last, ...meta } = info
        const id = info.id
        rooms[id] ??= {
          ...meta,
          unread: pref(id).ids.length,
          messages: [],
          end: false,
          loading: false,
          error: '',
          draft: '',
        }
        Object.assign(rooms[id], meta)
        const groupRows = members.filter((m) => m.sessionId === id)
        rooms[id].roles = undefined
        if (groupRows.length && !meta.peer) {
          rooms[id].group = true
          rooms[id].name = groupRows[0].name || meta.name
          rooms[id].roles = Object.fromEntries(groupRows.map((m) => [m.userId, m.role]))
        }
        if (rooms[id].group) {
          rooms[id].official = rooms[id].name
          applyGroup(rooms[id])
        }
        if (last) ingest(rooms[id], last)
        else rooms[id].error = '最近消息加载失败'
      }
      if (!room.value || (!room.value.before && !room.value.loading)) {
        const id = room.value?.id || ordered.value[0]?.id
        if (id) select(id)
      }
    } catch (e) {
      if (!stopped) notify(describe(e))
    } finally {
      if (rev === revision) loading.value = false
    }
  }
  const ordered = computed(() =>
    Object.values(rooms).sort((a, b) => {
      if (pinned(a.id) !== pinned(b.id)) return pinned(a.id) ? -1 : 1
      const x = a.messages.at(-1),
        y = b.messages.at(-1)
      return (
        (y ? millis(y.createdTime) : 0) - (x ? millis(x.createdTime) : 0) || b.id.localeCompare(a.id)
      )
    }),
  )
  let lastSync = Number(sessionStorage.getItem('xq.sync')) || me.offlineTime || Date.now()
  let lastSyncStart = lastSync
  let followup: number
  async function sync() {
    clearTimeout(followup)
    const since = lastSync
    lastSyncStart = since
    await refresh()
    if (stopped) return
    followup = window.setTimeout(() => void pull(since), 7500)
    await pull(since)
  }
  async function pull(since: number) {
    try {
      const map = await api<Record<string, Message[]>>('message/offline', {
        userId: me.userId,
        offlineTime: since - 15000,
      })
      for (const [id, list] of Object.entries(map)) {
        if (rooms[id]) {
          ingest(rooms[id], list)
          const el = scroller.value
          if (
            room.value?.id === id &&
            el?.clientHeight &&
            !document.hidden &&
            el.scrollHeight - el.scrollTop - el.clientHeight < 100
          ) {
            bottom(rooms[id])
            markRead(rooms[id])
          } else incoming(rooms[id], list, true)
        }
      }
    } catch (e) {
      notify('离线消息同步失败，' + describe(e))
    }
  }
  let poll: number
  async function check() {
    if (document.hidden || stopped || !navigator.onLine) return
    try {
      const [unread, ids] = await Promise.all([
        api<{ count: number }>(contact + 'applyCount'),
        api<(string | number)[]>('user/get/sessions?userId=' + me.userId),
      ])
      if (stopped) return
      count.value = unread.count
      if (ids.map(String).sort().join() !== knownIds && !loading.value) {
        await refresh()
      }
    } catch (e) {
      if (!stopped) notify(describe(e))
    }
  }
  function onVisibility() {
    const el = scroller.value
    if (room.value && el?.clientHeight && el.scrollHeight - el.scrollTop - el.clientHeight < 50)
      markRead(room.value)
  }
  let knownIds = ''
  onMounted(() => {
    document.addEventListener('visibilitychange', onVisibility)
    sessionStorage.setItem('xq.sync', String(lastSync))
    void socket.connect()
    // Keep HTTP history accessible even if the realtime node is down.
    window.setTimeout(() => {
      if (!stopped && !loading.value && socket.status.value !== '已连接') void refresh()
    }, 1500)
    poll = window.setInterval(() => {
      if (socket.status.value === '已连接') {
        lastSync = Date.now()
        sessionStorage.setItem('xq.sync', String(lastSync))
      }
      void check()
    }, 12000)
  })
  onUnmounted(() => {
    document.removeEventListener('visibilitychange', onVisibility)
    stopped = true
    clearInterval(poll)
    clearTimeout(followup)
  })
  return {
    preferences,
    pinned,
    togglePin,
    markRead,
    contact,
    room,
    rooms,
    ordered,
    friends,
    count,
    scroller,
    pending,
    loading,
    refresh,
    select,
    load,
    submit,
    groupKnown,
    ...socket,
  }
}
