<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { Gift, Eye, EyeOff, X, RotateCw, ChevronRight, ArrowLeft } from 'lucide-vue-next'
import { api, describe } from './api'
import { yuan, signedYuan, type Packet } from './protocol'
interface Entry {
  logId: string
  type: number
  amount: string
  packetId: string
  createdTime: string
  wish?: string
}
interface Ledger {
  balance: string
  items: Entry[]
  more: boolean
}
const emit = defineEmits<{ close: [] }>()
const modal = ref<HTMLDialogElement>(),
  data = ref<Ledger>(),
  selected = ref<Entry>(),
  packet = ref<Packet>()
const busy = ref(false),
  error = ref(''),
  page = ref(1),
  filter = ref(-1),
  hidden = ref(false)
const names = ['发出', '领取', '退回']
async function load(n = page.value, t = filter.value) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    if (selected.value) {
      packet.value = await api<Packet>(
        'chat/redPacket/?redPacketId=' + selected.value.packetId + '&pageNum=1',
      )
    } else {
      data.value = await api<Ledger>('local/wallet?page=' + n + '&type=' + (t < 0 ? 'all' : t))
      filter.value = t
      page.value = n
    }
  } catch (e) {
    error.value = describe(e)
  } finally {
    busy.value = false
  }
}
function select(item?: Entry) {
  selected.value = item
  packet.value = undefined
  error.value = ''
  if (item) void load()
}
onMounted(() => {
  modal.value?.showModal()
  void load()
})
</script>
<template>
  <dialog ref="modal" @close="emit('close')">
    <section class="modal stack">
      <header>
        <button v-if="selected" class="icon" aria-label="返回流水" :disabled="busy" @click="select()">
          <ArrowLeft />
        </button>
        <h3 class="grow">{{ selected ? '红包记录' : '我的钱包' }}</h3>
        <button class="icon" :disabled="busy" aria-label="刷新钱包" @click="load()"><RotateCw /></button>
        <button class="icon" aria-label="关闭" @click="emit('close')"><X /></button>
      </header>
      <p class="warn" v-if="error">{{ error }}</p>
      <template v-if="selected">
        <div class="balance">
          <div>{{ names[selected.type] }}红包 · {{ selected.createdTime.slice(0, 19) }}</div>
          <strong>¥ {{ signedYuan(selected.amount, selected.type) }}</strong
          >{{ selected.wish }}
        </div>
        <template v-if="packet">
          <b
            >{{ packet.senderNickname || packet.senderId || '用户' }}的{{
              packet.redPacketType ? '拼手气' : '普通'
            }}红包 · {{ ['领取中', '已领完', '已过期'][packet.status] }}</b
          >
          <div>
            已领 {{ packet.receivedCount }} / {{ packet.totalCount }} 份，合计 ¥
            {{ Number(packet.receivedAmount).toFixed(2) }} / {{ Number(packet.totalAmount).toFixed(2) }}
          </div>
        </template>
        <small>红包编号 {{ selected.packetId }}</small
        ><small>流水编号 {{ selected.logId }}</small>
      </template>
      <template v-else-if="data">
        <div class="balance">
          <div class="row">
            模拟余额（元）<button aria-label="切换余额显示" @click="hidden = !hidden">
              <EyeOff v-if="hidden" /><Eye v-else />
            </button>
          </div>
          <strong>{{ hidden ? '••••••' : yuan(data.balance) }}</strong
          >仅用于本地演示
        </div>
        <b>资金流水</b>
        <div class="switch">
          <button
            v-for="(name, i) in ['全部', ...names]"
            :key="name"
            :disabled="busy"
            :class="{ on: filter === i - 1 }"
            @click="load(1, i - 1)"
          >
            {{ name }}
          </button>
        </div>
        <div>
          <button
            v-for="e in data.items"
            :key="e.logId"
            class="entry row"
            :disabled="busy"
            @click="select(e)"
          >
            <Gift /><span class="grow cut"
              >{{ names[e.type] }}红包 {{ e.wish }}<small>{{ e.createdTime.slice(0, 19) }}</small></span
            >
            <b :class="{ income: e.type !== 0 }">{{ signedYuan(e.amount, e.type) }}</b
            ><ChevronRight />
          </button>
        </div>
        <small v-if="!data.items.length">暂无已结算流水</small>
        <div class="row" v-if="data.more || page > 1">
          <button class="link" :disabled="page === 1 || busy" @click="load(page - 1)">上一页</button
          ><span class="grow">第 {{ page }} 页</span
          ><button class="link" :disabled="!data.more || busy" @click="load(page + 1)">下一页</button>
        </div>
      </template>
      <small v-if="busy">正在查询…</small>
    </section>
  </dialog>
</template>
<style scoped>
.modal.stack {
  padding: 0 24px 24px;
}
.switch .on {
  color: var(--blue);
}
.balance {
  background: linear-gradient(115deg, #1648ba, #3277fa);
  border-radius: 14px;
  color: white;
  padding: 20px;
  font-size: 13px;
}
.balance button {
  color: white;
}
strong {
  display: block;
  font-size: 31px;
  margin: 8px 0 14px;
}
.entry {
  width: 100%;
  padding: 14px 0;
  border-bottom: 1px solid var(--rule);
  text-align: left;
  font-size: 14px;
}
.entry:hover {
  background: var(--fog);
}
.entry svg:first-child {
  color: #ef533f;
}
.entry small {
  display: block;
  margin-top: 5px;
}
.income {
  color: #07865a;
}
</style>
