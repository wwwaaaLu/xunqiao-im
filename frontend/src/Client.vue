<script setup lang="ts">
import { computed, ref, watch, nextTick } from 'vue'
import {
  MessagesSquare,
  ContactRound,
  UsersRound,
  Settings,
  Plus,
  Search,
  UserRoundPlus,
  RefreshCw,
  ChevronDown,
  Gift,
  SendHorizontal,
  Info,
  UserRoundCheck,
  ArrowDown,
  X,
  PanelLeft,
  Clock3,
  Pin,
  PinOff,
  WalletCards,
  BellOff,
} from 'lucide-vue-next'
import { account } from './api'
import Tools from './Tools.vue'
import FileCard from './FileCard.vue'
import Wallet from './Wallet.vue'
import { unpack, label } from './attachment'
import Profile from './Profile.vue'
import HistorySearch from './HistorySearch.vue'
import Avatar from './Avatar.vue'
import Dialog from './Dialog.vue'
import { useRooms } from './rooms'
import { stamp, type Message, type Person } from './protocol'

const toast = ref('')
let timer: number
function notice(s: string) {
  toast.value = s
  clearTimeout(timer)
  timer = window.setTimeout(() => (toast.value = ''), 4500)
}
const {
  pinned,
  togglePin,
  markRead,
  room,
  ordered,
  select,
  scroller,
  loading,
  refresh,
  load,
  friends,
  count,
  pending,
  status,
  connect,
  groupKnown,
  submit,
  preferences,
} = useRooms(notice)
const me = computed(() => account.value!)
const finder = ref(false),
  unreadOnly = ref(false)
const total = computed(() => ordered.value.reduce((n, r) => n + (r.muted ? 0 : r.unread), 0))
async function jump(id: string) {
  finder.value = false
  await nextTick()
  const node = Array.from(scroller.value?.querySelectorAll('article') || []).find(
    (el) => el.dataset.messageId === id,
  )
  node?.scrollIntoView({ block: 'center' })
  node?.animate([{ background: '#cbe2ff' }, { background: 'transparent' }], { duration: 1800 })
}
const nav = [
  { name: '消息', icon: MessagesSquare },
  { name: '通讯录', icon: ContactRound },
  { name: '群聊', icon: UsersRound },
]
const tab = ref('消息'),
  query = ref(''),
  kind = ref(''),
  menu = ref(false),
  compact = ref(false)
const person = ref<Person>(),
  message = ref<Message>(),
  enter = ref(sessionStorage.getItem('xq.enter') !== 'false')
const tools = ref<InstanceType<typeof Tools>>()
function paste(e: ClipboardEvent) {
  const file = e.clipboardData?.files[0]
  if (file && status.value === '已连接') {
    e.preventDefault()
    tools.value?.stage(file)
  }
}
const draft = ref<HTMLTextAreaElement>()
const matches = (name: string) => (name || '').toLowerCase().includes(query.value.trim().toLowerCase())
const visible = computed(() =>
  ordered.value.filter(
    (r) => (tab.value !== '群聊' || r.group) && matches(r.name) && (!unreadOnly.value || r.unread > 0),
  ),
)
const filtered = computed(() => friends.value.filter((p) => matches(p.nickname)))
const waiting = computed(() => Object.entries(pending).filter(([, m]) => m.id === room.value?.id))
watch(tab, () => {
  unreadOnly.value = false
  query.value = ''
  menu.value = false
  compact.value = false
})
function open(type: string, p?: Person, m?: Message) {
  menu.value = false
  person.value = p
  message.value = m
  kind.value = type
}
function choose(id: string) {
  unreadOnly.value = false
  finder.value = false
  select(id)
  compact.value = true
  nextTick(() => draft.value?.focus())
}
async function changed(id?: string, group = false) {
  kind.value = ''
  if (group && id) groupKnown(id)
  await refresh()
  if (id) {
    tab.value = '消息'
    query.value = ''
    await nextTick()
    choose(id)
  }
}
function scroll() {
  const el = scroller.value,
    r = room.value
  if (!el || !r) return
  if (r.unread && el.clientHeight && el.scrollHeight - el.scrollTop - el.clientHeight < 50) markRead(r)
  if (el.scrollTop < 5 && r.before && !r.error && el.scrollHeight > el.clientHeight) void load(r, true)
}
function keydown(e: KeyboardEvent) {
  if (e.key === 'Enter' && !e.isComposing && !e.shiftKey && (enter.value || e.ctrlKey || e.metaKey)) {
    e.preventDefault()
    submit()
  }
}
function snippet(m?: Message) {
  const file = unpack(m)
  if (file) return label(file)
  return !m
    ? '暂无消息'
    : m.type === 3
      ? '[红包] ' + (m.body.redPacketWrapperText || '')
      : m.type === 0
        ? m.body.content
        : '[暂不支持的消息]'
}
function switchTab(name: string) {
  tab.value = name
  compact.value = false
}
function setEnter(on: boolean) {
  sessionStorage.setItem('xq.enter', String(on))
  enter.value = on
}
</script>
<template>
  <main class="client" :class="{ compact }" @click="menu = false" @keydown.esc="menu = false">
    <nav>
      <img class="mark" src="/bridge.svg" alt="讯桥" />
      <button
        v-for="n in nav"
        :key="n.name"
        :class="{ active: tab === n.name }"
        @click="switchTab(n.name)"
      >
        <component :is="n.icon" />{{ n.name }}
        <i class="dot" v-if="n.name === '通讯录' && count"></i>
      </button>
      <button @click="open('钱包')"><WalletCards />钱包</button>
      <span class="grow" />
      <button aria-label="设置" title="设置" @click="open('设置')"><Settings /></button>
      <button class="profile" aria-label="个人资料" :title="me.nickname" @click="open('个人资料')">
        <Avatar :name="me.nickname" :url="me.avatar" />
      </button>
    </nav>
    <aside class="sidebar">
      <header>
        <h2>{{ tab }}</h2>
        <button class="icon" aria-label="刷新列表" @click="refresh">
          <RefreshCw :class="{ spin: loading }" />
        </button>
        <button class="plus" aria-label="新增" @click.stop="menu = !menu"><Plus /></button>
        <div class="menu" v-if="menu">
          <button @click="open('添加好友')"><UserRoundPlus />添加好友</button
          ><button @click="open('发起群聊')"><UsersRound />发起群聊</button>
        </div>
      </header>
      <div class="search">
        <Search /><input
          :placeholder="'搜索' + (tab === '消息' ? '会话' : tab === '通讯录' ? '好友' : '群聊')"
          v-model="query"
        /><button v-if="query" aria-label="清除搜索" @click="query = ''"><X /></button>
      </div>
      <div class="filters" v-if="tab === '消息'">
        <button :class="{ on: !unreadOnly }" @click="unreadOnly = false">全部</button>
        <button :class="{ on: unreadOnly }" @click="unreadOnly = true">未读 {{ total || '' }}</button>
      </div>
      <div class="list">
        <template v-if="tab === '通讯录'">
          <button class="item" aria-label="好友申请" @click="open('好友申请')">
            <span class="avatar apply"><UserRoundCheck /></span><b class="grow">好友申请</b
            ><em v-if="count">{{ count }}</em>
          </button>
          <div class="label">我的好友 · {{ friends.length }}</div>
          <button class="item" v-for="f in filtered" :key="f.userId" @click="open('好友资料', f)">
            <Avatar :name="f.nickname" :url="f.avatar" /><b class="cut">{{ f.nickname }}</b>
          </button>
          <button class="link more" @click="open('添加好友')"><UserRoundPlus />添加好友</button>
        </template>
        <template v-else>
          <button
            v-for="r in visible"
            class="item conversation"
            :key="r.id"
            :class="{ selected: r.id === room?.id }"
            @click="choose(r.id)"
          >
            <Avatar :name="r.name" :group="r.group" :url="r.avatar" />
            <span class="grow">
              <span class="row"
                ><Pin v-if="pinned(r.id)" class="pinmark" /><b class="cut grow">{{ r.name }}</b
                ><small v-if="r.messages.length">{{
                  stamp(r.messages.at(-1)!.createdTime, true)
                }}</small></span
              >
              <span class="row"
                ><span class="cut muted grow" :class="{ hot: r.messages.at(-1)?.type === 3 }">{{
                  r.draft && room?.id !== r.id ? '[草稿] ' + r.draft : snippet(r.messages.at(-1))
                }}</span
                ><BellOff v-if="r.muted" class="pinmark" aria-label="已静音" /><em
                  v-else-if="r.unread"
                  >{{ r.unread }}</em
                ></span
              >
            </span>
          </button>
          <div class="empty-list" v-if="!visible.length">
            <p>
              {{
                loading
                  ? '正在加载…'
                  : query
                    ? '没有匹配的会话'
                    : unreadOnly
                      ? '没有未读消息'
                      : tab === '群聊'
                        ? '还没有群聊'
                        : '还没有会话'
              }}
            </p>
            <button
              v-if="!loading && !query && !unreadOnly"
              class="link"
              @click="open(tab === '群聊' ? '发起群聊' : '添加好友')"
            >
              {{ tab === '群聊' ? '发起群聊' : '添加好友' }}
            </button>
          </div>
        </template>
      </div>
      <footer>
        <span class="cut grow">{{ me.nickname }}</span
        ><button class="status" :disabled="status !== '已断开'" @click="connect">
          <i :class="{ ok: status === '已连接' }" />{{ status
          }}{{ status === '已断开' ? ' · 重连' : '' }}
        </button>
      </footer>
    </aside>
    <section class="chat" v-if="room">
      <header>
        <button class="icon back" aria-label="会话列表" @click="compact = false"><PanelLeft /></button>
        <h3 class="cut">{{ room.name }}</h3>
        <span v-if="room.group" class="muted">({{ Object.keys(room.names).length }})</span>
        <span class="grow" />
        <button class="icon" aria-label="搜索聊天记录" title="搜索聊天记录" @click="finder = !finder">
          <Search />
        </button>
        <button
          class="icon"
          :class="{ highlight: pinned(room.id) }"
          :aria-label="pinned(room.id) ? '取消置顶' : '置顶会话'"
          :title="pinned(room.id) ? '取消置顶' : '置顶会话'"
          @click="togglePin(room.id)"
        >
          <PinOff v-if="pinned(room.id)" /><Pin v-else />
        </button>
        <button
          v-if="room.group && (!room.roles || room.roles[me.userId] < 2)"
          class="icon"
          aria-label="邀请好友"
          @click="open('邀请好友')"
        >
          <UserRoundPlus />
        </button>
        <button
          v-if="room.peer || room.group"
          class="icon"
          aria-label="会话信息"
          @click="room.group ? open('群聊信息') : open('好友资料', room.peer)"
        >
          <Info />
        </button>
      </header>
      <HistorySearch v-if="finder" :room="room" :load="load" @close="finder = false" @jump="jump" />
      <div class="timeline" ref="scroller" @scroll="scroll">
        <div class="history">
          <span v-if="room.loading">加载中…</span>
          <button v-else-if="room.error" class="warn" @click="load(room, !!room.before)">
            {{ room.error }} · 重试
          </button>
          <button v-else-if="!room.end" @click="load(room, true)"><Clock3 />加载更早的消息</button>
          <span v-else-if="room.messages.length">已是最早的可查询消息</span>
        </div>
        <div v-if="!room.loading && !room.error && !room.messages.length" class="empty-list">
          暂无消息，发一句问候吧
        </div>
        <article
          v-for="(m, i) in room.messages"
          :key="m.messageId"
          :data-message-id="m.messageId"
          :class="{ mine: m.senderId === me.userId }"
        >
          <time v-if="i === 0 || stamp(m.createdTime) !== stamp(room.messages[i - 1].createdTime)">{{
            stamp(m.createdTime)
          }}</time>
          <div class="line">
            <Avatar
              :name="room.names[m.senderId] || m.nickname || m.senderId"
              :url="
                m.senderId === me.userId
                  ? me.avatar
                  : m.avatar || friends.find((f) => f.userId === m.senderId)?.avatar
              "
            />
            <div class="content">
              <small v-if="room.group && m.senderId !== me.userId">{{
                room.names[m.senderId] || m.nickname || m.senderId
              }}</small>
              <button
                v-if="m.type === 3 && m.body.redPacketId"
                class="envelope"
                @click="open('红包详情', undefined, m)"
              >
                <span class="row"
                  ><span class="coin">¥</span
                  ><b class="cut">{{ m.body.redPacketWrapperText || '讯桥红包' }}</b></span
                >
                <span>讯桥红包 <ChevronDown /></span>
              </button>
              <FileCard v-else-if="unpack(m)" :item="unpack(m)!" :session="room.id" />
              <div v-else class="bubble" :title="m.createdTime">{{ snippet(m) }}</div>
            </div>
          </div>
        </article>
        <div class="pending" v-for="[key, p] in waiting" :key="key">
          {{ p.text }} · {{ p.lost ? '未收到回送，结果未知' : '等待回送…'
          }}<button aria-label="隐藏提示" @click="delete pending[key]"><X /></button>
        </div>
      </div>
      <div class="composer" v-if="room.group || room.peer">
        <button v-if="room.unread" class="jump" @click="scroller?.scrollTo(0, scroller.scrollHeight)">
          <ArrowDown />{{ room.unread }} 条新消息
        </button>
        <div class="row">
          <Tools
            :key="room.id"
            ref="tools"
            :draft="draft"
            :room="room"
            :online="status === '已连接'"
            @send="submit"
            @notice="notice"
          />
          <button class="gift" @click="open('发红包')" :disabled="status !== '已连接'">
            <Gift />发红包</button
          ><span class="grow" /><small v-if="status !== '已连接'">{{ status }}</small>
        </div>
        <textarea
          ref="draft"
          @paste="paste"
          :key="room.id"
          v-model="room.draft"
          maxlength="4000"
          @keydown="keydown"
          placeholder="输入消息…"
          aria-label="消息内容"
        ></textarea>
        <div class="row">
          <span class="grow" /><small>{{
            enter ? 'Enter 发送，Shift + Enter 换行' : 'Ctrl + Enter 发送'
          }}</small
          ><button
            class="primary send"
            :disabled="status !== '已连接' || !room.draft.trim()"
            @click="submit()"
          >
            发送<SendHorizontal />
          </button>
        </div>
      </div>
      <p class="empty-list" v-else>暂时无法确认会话类型，仅可查看记录。</p>
    </section>
    <div class="blank" v-else>
      <img src="/bridge.svg" alt="" />
      <h2>讯桥</h2>
      <p>{{ loading ? '正在同步会话…' : '选择会话，或从通讯录发起聊天' }}</p>
    </div>
    <Wallet v-if="kind === '钱包'" @close="kind = ''" />
    <Profile v-else-if="kind === '个人资料'" @close="kind = ''" @notice="notice" />
    <Dialog
      v-else-if="kind"
      :key="kind"
      v-bind="{ kind, room, friends, me, message, person, enter }"
      @close="kind = ''"
      @change="changed"
      @notice="notice"
      @preferences="preferences"
      @invite="open('邀请好友')"
      @enter="setEnter"
    />
    <div role="status" class="toast" v-if="toast">{{ toast }}</div>
  </main>
</template>
