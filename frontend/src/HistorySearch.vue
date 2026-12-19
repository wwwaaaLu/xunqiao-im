<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { Search, X } from 'lucide-vue-next'
import type { Room } from './rooms'
import { stamp, type Message } from './protocol'
const props = defineProps<{ room: Room; load: (r: Room, older: boolean) => Promise<void> }>()
const emit = defineEmits<{ close: []; jump: [id: string] }>()
const keyword = ref(''),
  input = ref<HTMLInputElement>()
const query = computed(() => keyword.value.trim().toLowerCase())
import { unpack, label } from './attachment'
const text = (m: Message) =>
  unpack(m)
    ? label(unpack(m)!)
    : m.type === 3
      ? '[红包] ' + (m.body.redPacketWrapperText || '')
      : m.body.content || ''
const matches = computed(() =>
  props.room.messages
    .filter((m) => query.value && text(m).toLowerCase().includes(query.value))
    .reverse(),
)
watch(
  () => props.room.id,
  () => {
    keyword.value = ''
    nextTick(() => input.value?.focus())
  },
  { immediate: true },
)
async function more() {
  const r = props.room,
    q = query.value,
    n = matches.value.length
  for (let i = 0; i < 5 && r === props.room && q === query.value && !r.end && !r.loading; i++) {
    await props.load(r, true)
    if (r.error || matches.value.length > n) break
  }
}
</script>
<template>
  <section class="finder" @keydown.esc.stop="emit('close')">
    <div class="search">
      <Search /><input
        placeholder="搜索当前聊天记录"
        v-model="keyword"
        ref="input"
        @keydown.enter="more"
      /><button aria-label="关闭搜索" @click="emit('close')"><X /></button>
    </div>
    <template v-if="query">
      <div class="row">
        <small class="grow">已加载 {{ room.messages.length }} 条 · 匹配 {{ matches.length }} 条</small>
        <button v-if="!room.end" class="link" @click="more" :disabled="room.loading">
          {{ room.loading ? '查询中…' : '搜索更早消息' }}</button
        ><small v-else>已查到历史末页</small>
      </div>
      <p v-if="room.error" class="warn">{{ room.error }}</p>
      <button v-for="m in matches" :key="m.messageId" class="hit" @click="emit('jump', m.messageId)">
        <small>{{ room.names[m.senderId] || m.senderId }} · {{ stamp(m.createdTime) }}</small>
        <span class="cut">{{ text(m) }}</span>
      </button>
    </template>
  </section>
</template>
<style scoped>
.finder {
  padding: 12px 24px;
  background: white;
  border-bottom: 1px solid var(--rule);
  max-height: 36vh;
  overflow: auto;
}
.search {
  margin: 0 0 6px;
}
.hit {
  display: grid;
  text-align: left;
  justify-content: stretch;
  width: 100%;
  gap: 2px;
  padding: 7px;
  border-bottom: 1px solid var(--rule);
}
.hit:hover {
  background: var(--fog);
}
</style>
