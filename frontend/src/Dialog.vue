<script setup lang="ts">
import { computed, ref, onMounted } from 'vue'
import { X, Search, Gift, RotateCw, LogOut } from 'lucide-vue-next'
import Avatar from './Avatar.vue'
import { account, api, clear, describe, pages } from './api'
import { stamp, cents, type Application, type Message, type Packet, type Person } from './protocol'
import type { Room } from './rooms'
const props = defineProps<{
  kind: string
  room?: Room
  me: Person
  friends: Person[]
  message?: Message
  person?: Person
  enter: boolean
}>()
const emit = defineEmits<{
  close: []
  change: [id?: string, group?: boolean]
  notice: [s: string]
  preferences: [id: string, alias: string, muted: boolean]
  invite: []
  enter: [on: boolean]
}>()
const alias = ref(props.room?.alias || ''),
  muted = ref(!!props.room?.muted)
const matches = computed(() =>
  Object.entries(props.room?.names || {}).filter(([id, name]) =>
    (name + ' ' + id).toLowerCase().includes(keyword.value.trim().toLowerCase()),
  ),
)
function saveGroup() {
  emit('preferences', props.room!.id, alias.value, muted.value)
  emit('close')
}
const base = 'contact/' + props.me.userId + '/'
const busy = ref(false),
  error = ref(''),
  keyword = ref(''),
  greeting = ref('你好，我是' + props.me.nickname)
const user = ref<Person>(),
  applications = ref<Application[]>([]),
  members = ref<string[]>([])
const amount = ref(''),
  parts = ref(1),
  random = ref(false),
  wish = ref('恭喜发财，万事如意')
const packet = ref<Packet>(),
  result = ref(''),
  page = ref(1),
  basic = ref(false),
  confirmDelete = ref(false)
const modal = ref<HTMLDialogElement>()
const packetId = props.message?.body.redPacketId
const endpoint = 'chat/redPacket/'
const available = computed(() =>
  props.friends.filter(
    (f) => f.status === 0 && (props.kind === '发起群聊' || !props.room?.names[f.userId]),
  ),
)
async function run(fn: () => Promise<void>) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    await fn()
  } catch (e) {
    error.value = describe(e)
  } finally {
    busy.value = false
  }
}
async function search() {
  user.value = undefined
  user.value = await api<Person>(
    base + 'user/search?keyword=' + encodeURIComponent(keyword.value.trim()),
  )
}
async function add() {
  const sent = await api<boolean>(base + 'friend/' + user.value!.userId, { msg: greeting.value.trim() })
  if (!sent) throw Error('好友申请未发出，请刷新核对')
  emit('notice', '好友申请已发送')
  emit('close')
}
async function remove() {
  const removed = await api<boolean>(base + 'friend/' + user.value!.userId, undefined, 'DELETE')
  if (!removed) throw Error('删除未完成，请刷新核对')
  emit('change')
}
async function handle(id: string, status: number) {
  const res = await api<true | { sessionId?: string }>(base + 'application/' + status, {
    receiveuserIds: [id],
  })
  emit('notice', status === 1 ? '已添加好友' : '已拒绝申请')
  emit('change', res === true ? undefined : res.sessionId)
}
async function group() {
  if (props.kind === '发起群聊') {
    const r = await api<{ sessionId: string; failedMemberIds?: string[] }>('group', {
      creatorId: props.me.userId,
      memberIds: members.value,
    })
    if (r.failedMemberIds?.length) emit('notice', r.failedMemberIds.length + ' 位好友未能加入')
    emit('change', r.sessionId, true)
  } else {
    const r = await api<{ successIds: string[]; failedIds: string[] }>('group/invite', {
      sessionId: props.room!.id,
      inviteeIds: members.value,
    })
    emit('notice', '已加入 ' + r.successIds.length + ' 人，未加入 ' + r.failedIds.length + ' 人')
    emit('change', props.room!.id)
  }
}
async function send() {
  const r = props.room!
  const n = parts.value,
    fen = cents(amount.value.trim())
  if (!Number.isInteger(n) || n < 1 || n > Object.keys(r.names).length || fen < n || fen > 20000 * n)
    throw Error('请核对份数与总金额，每份平均 0.01 至 200 元')
  if (!random.value && fen % n !== 0) throw Error('普通红包需能按分平均分配')
  await api(endpoint + 'send', {
    sessionId: r.id,
    sessionType: r.group ? 1 : 0,
    receiverId: r.peer?.userId,
    senderId: props.me.userId,
    type: 3,
    clientMessageId: crypto.randomUUID(),
    body: {
      redPacketType: random.value ? 1 : 0,
      totalCount: n,
      totalAmount: (fen / 100).toFixed(2),
      redPacketWrapperText: wish.value.trim() || '恭喜发财',
    },
  })
  emit('notice', '红包接口已受理，请在会话中查看')
  emit('close')
}
async function detail(num = 1) {
  if (!packetId) throw Error('此记录缺少红包编号')
  try {
    packet.value = await api<Packet>(endpoint + '?redPacketId=' + packetId + '&pageNum=' + num)
    basic.value = false
    page.value = num
  } catch (e) {
    if (!account.value) throw e
    packet.value = await api<Packet>(endpoint + 'basic?redPacketId=' + packetId)
    basic.value = true
    error.value = '明细加载失败，以下为基本信息。' + describe(e)
  }
}
async function receive() {
  const r = await api<{ amount?: number; message: string; status: number }>(endpoint + 'receive', {
    redPacketId: packetId,
    userId: props.me.userId,
  })
  result.value = r.message + (r.amount != null ? ' · ¥' + Number(r.amount).toFixed(2) : '')
  await detail()
}
async function logout() {
  try {
    await api('user/logout')
    clear()
  } catch {
    clear('本地已退出，服务端注销结果未知')
  }
}
onMounted(() => {
  modal.value?.showModal()
  void run(async () => {
    if (props.kind === '好友申请') applications.value = await pages<Application>(base + 'apply')
    if (props.kind === '好友资料')
      user.value = await api<Person>(base + 'friend/' + props.person!.userId)
    if (props.kind === '红包详情') await detail()
  })
})
</script>
<template>
  <dialog ref="modal" @cancel.prevent="!busy && emit('close')" @click.self="!busy && emit('close')">
    <section class="modal">
      <header>
        <h3>{{ kind }}</h3>
        <button class="icon" aria-label="关闭" :disabled="busy" @click="emit('close')"><X /></button>
      </header>
      <fieldset :disabled="busy">
        <template v-if="kind === '设置'">
          <div class="person">
            <Avatar :name="me.nickname" :url="me.avatar" />
            <div>
              <b>{{ me.nickname }}</b>
              <p>{{ me.email }} · ID {{ me.userId }}</p>
            </div>
          </div>
          <label class="person"
            ><input type="checkbox" :checked="enter" @change="emit('enter', !enter)" />按 Enter
            发送消息</label
          >
          <button class="danger" @click="run(logout)"><LogOut />退出登录</button>
        </template>
        <template v-if="kind === '添加好友' || kind === '好友资料'">
          <form v-if="kind === '添加好友'" class="row" @submit.prevent="run(search)">
            <input
              class="box"
              required
              placeholder="输入完整邮箱或手机号"
              v-model="keyword"
              @input="user = undefined"
            />
            <button class="primary"><Search />搜索</button>
          </form>
          <template v-if="user">
            <div class="person">
              <Avatar :name="user.nickname" :url="user.avatar" />
              <div>
                <b>{{ user.nickname }}</b>
                <p>{{ user.email }} · ID {{ user.userId }}</p>
              </div>
            </div>
            <p v-if="user.signature">{{ user.signature }}</p>
            <template v-if="user.userId !== me.userId && user.sessionId && user.status === 0">
              <button class="primary" @click="emit('change', user.sessionId)">发消息</button>
              <button
                v-if="kind === '好友资料'"
                class="danger"
                @click="confirmDelete ? run(remove) : (confirmDelete = true)"
              >
                {{ confirmDelete ? '确认删除好友与单聊关系' : '删除好友' }}
              </button>
            </template>
            <template v-else-if="user.userId !== me.userId && kind === '添加好友'">
              <input class="box" v-model="greeting" maxlength="150" placeholder="填写验证消息" />
              <button class="primary" :disabled="!greeting.trim()" @click="run(add)">发送申请</button>
            </template>
          </template>
        </template>
        <template v-if="kind === '好友申请'">
          <p v-if="!applications.length && !busy && !error">还没有好友申请</p>
          <div v-for="a in applications" :key="a.userId + a.time" class="person">
            <Avatar :name="a.nickname" :url="a.avatar" />
            <div class="grow">
              <b>{{ a.nickname }}</b>
              <p>{{ a.isReceiver ? '' : '我发出 · ' }}{{ a.msg }}</p>
              <small>{{ stamp(a.time) }}</small>
            </div>
            <template v-if="a.isReceiver && [0, 3].includes(a.status)">
              <button class="muted" @click="run(() => handle(a.userId, 2))">拒绝</button>
              <button class="primary mini" @click="run(() => handle(a.userId, 1))">
                接受
              </button> </template
            ><small v-else>{{ ['待处理', '已通过', '已拒绝', '待处理', '已过期'][a.status] }}</small>
          </div>
        </template>
        <template v-if="kind === '群聊信息' && room">
          <b>{{ room.official || room.name }}</b>
          <small>群聊 ID {{ room.id }} · {{ Object.keys(room.names).length }} 人</small>
          <label
            >群备注（仅本机）<input
              class="box"
              v-model="alias"
              maxlength="32"
              placeholder="留空显示原群名"
          /></label>
          <label class="row"
            ><input type="checkbox" v-model="muted" />静音并隐藏未读计数（仅本机）</label
          >
          <button class="primary" @click="saveGroup">保存设置</button>
          <div class="row">
            <b class="grow">群成员</b
            ><button
              v-if="!room.roles || room.roles[me.userId] < 2"
              class="link"
              @click="emit('invite')"
            >
              邀请好友
            </button>
          </div>
          <input class="box" v-model="keyword" placeholder="搜索昵称或用户 ID" />
          <small v-if="!matches.length">没有匹配的成员</small>
          <div v-for="[id, name] in matches" :key="id" class="person">
            <Avatar :name="name" /><span class="grow"
              >{{ name }}{{ id === me.userId ? '（我）' : '' }}<br /><small>ID {{ id }}</small></span
            >
            <small v-if="room.roles">{{ ['群主', '管理员', '成员'][room.roles[id]] }}</small>
          </div>
        </template>
        <template v-if="kind === '发起群聊' || kind === '邀请好友'">
          <p>
            {{
              kind === '发起群聊'
                ? '选择好友，群名由系统根据成员昵称生成'
                : '群主和管理员可以邀请好友加入'
            }}
          </p>
          <small v-if="!available.length">{{
            friends.length ? '暂无可邀请的好友' : '先去通讯录添加好友'
          }}</small>
          <label class="person" v-for="f in available" :key="f.userId">
            <input type="checkbox" :value="f.userId" v-model="members" /><Avatar
              :name="f.nickname"
              :url="f.avatar"
            />{{ f.nickname }}
          </label>
          <button class="primary" :disabled="!members.length" @click="run(group)">
            {{ kind === '发起群聊' ? '创建群聊' : '确认邀请' }}（{{ members.length }}）
          </button>
        </template>
        <form class="stack" v-if="kind === '发红包' && room" @submit.prevent="run(send)">
          <div class="person">
            <Avatar :group="room.group" :name="room.name" :url="room.avatar" /><b>{{ room.name }}</b>
          </div>
          <div class="switch" v-if="room.group">
            <button type="button" :class="{ on: !random }" @click="random = false">普通红包</button
            ><button type="button" :class="{ on: random }" @click="random = true">拼手气红包</button>
          </div>
          <label
            >总金额（元）<input
              required
              class="box"
              inputmode="decimal"
              placeholder="0.00"
              v-model="amount"
          /></label>
          <label v-if="room.group"
            >红包个数<input
              required
              class="box"
              type="number"
              min="1"
              :max="Object.keys(room.names).length"
              v-model.number="parts"
          /></label>
          <label>祝福语<input class="box" v-model="wish" maxlength="50" /></label>
          <small>仅使用模拟余额，领取后异步结算</small>
          <button class="red"><Gift />确认发送</button>
        </form>
        <template v-if="kind === '红包详情' && packet">
          <div class="packet-head">
            <Gift /><b
              >{{
                packet.senderNickname || message?.nickname || room?.names[message?.senderId || '']
              }}
              的{{ packet.redPacketType ? '拼手气' : '普通' }}红包</b
            >
            <div>{{ packet.redPacketWrapperText || message?.body.redPacketWrapperText }}</div>
            <strong>¥ {{ Number(packet.totalAmount).toFixed(2) }}</strong
            >{{ ['领取中', '已领完', '已过期'][packet.status] || '状态未知' }}
          </div>
          <button
            v-if="packet.status === 0 && !result && (room?.group || message?.senderId !== me.userId)"
            class="red"
            @click="run(receive)"
          >
            领取红包
          </button>
          <b v-if="result">{{ result }}</b>
          <div class="row">
            <span class="grow"
              >已记录 {{ packet.receivedCount }} / {{ packet.totalCount }} 份 · ¥{{
                Number(packet.receivedAmount).toFixed(2)
              }}</span
            ><button class="link" @click="run(() => detail())"><RotateCw />刷新</button>
          </div>
          <div class="row" v-for="rec in packet.receiveRecords" :key="rec.receiverId">
            <span class="grow">{{
              rec.receiverNickname || room?.names[rec.receiverId] || rec.receiverId
            }}</span
            ><small>{{ stamp(rec.receivedAt) }}</small
            ><b>¥{{ Number(rec.amount).toFixed(2) }}</b>
          </div>
          <div class="row" v-if="!basic && packet.receivedCount > 10">
            <button :disabled="page === 1" @click="run(() => detail(page - 1))">上一页</button>{{ page
            }}<button :disabled="page * 10 >= packet.receivedCount" @click="run(() => detail(page + 1))">
              下一页
            </button>
          </div>
          <small>模拟资金异步结算，领取结果与入账时间可能不同。</small>
        </template>
      </fieldset>
      <p v-if="busy">处理中…</p>
      <div v-if="error" class="warn" role="alert">{{ error }}</div>
    </section>
  </dialog>
</template>
