<script setup lang="ts">
import { nextTick, ref, onUnmounted } from 'vue'
import { Smile, ImagePlus, Paperclip, X } from 'lucide-vue-next'
import { api, describe } from './api'
import { pack, label, maxSize, sizeText, type Attachment } from './attachment'
import type { Room } from './rooms'
const props = defineProps<{ room: Room; draft?: HTMLTextAreaElement; online: boolean }>()
const emit = defineEmits<{
  send: [item: { sessionId: string; content: string; type: number; label: string }]
  notice: [s: string]
}>()
const emojis = Array.from(
  '😀😄😁😆😂🤣😊😉😍🥰😘🤗😎🤔😅😬🙃😴🥲😭😤😮🥳🤝👍👏🙌🙏💪👌🎉🎁🌹🌟💡🔥✅🚀💙💬',
)
const open = ref(false),
  file = ref<File>(),
  picture = ref(''),
  busy = ref(false)
const picker = ref<HTMLInputElement>(),
  modal = ref<HTMLDialogElement>()
let alive = true
function insert(char: string) {
  const input = props.draft
  if (!input) return
  const { selectionStart: start, selectionEnd: end, value } = input
  if (value.length + char.length - (end - start) > 4000) return
  props.room.draft = value.slice(0, start) + char + value.slice(end)
  open.value = false
  nextTick(() => {
    input.focus()
    input.setSelectionRange(start + char.length, start + char.length)
  })
}
function reset() {
  if (picture.value) URL.revokeObjectURL(picture.value)
  picture.value = ''
  file.value = undefined
  modal.value?.close()
}
function choose(image: boolean) {
  open.value = false
  const el = picker.value!
  el.accept = image ? 'image/png,image/jpeg,image/webp,image/gif' : ''
  el.click()
}
function stage(f?: File) {
  if (!f || busy.value || file.value) return
  if (!f.size || f.size > maxSize || f.name.length > 200)
    return emit('notice', '请选择 10 MB 以内的非空文件，文件名最长 200 字符')
  file.value = f
  if (/^image\/(png|jpeg|gif|webp)$/.test(f.type)) picture.value = URL.createObjectURL(f)
  modal.value?.showModal()
}
function picked() {
  const el = picker.value!
  stage(el.files?.[0])
  el.value = ''
}
async function send() {
  if (!file.value || busy.value || !props.online) return
  busy.value = true
  const f = file.value,
    sessionId = props.room.id
  try {
    const result = await api<Attachment>('local/files/' + sessionId, f)
    if (!alive) return
    const item = { ...result, name: f.name }
    emit('send', {
      sessionId,
      content: pack(item),
      label: label(item),
      type: item.type.startsWith('image/') ? 1 : 0,
    })
    reset()
  } catch (e) {
    reset()
    emit('notice', describe(e))
  } finally {
    busy.value = false
  }
}
onUnmounted(() => {
  alive = false
  reset()
})
defineExpose({ stage })
</script>
<template>
  <div
    class="actions"
    @keydown.esc="open = false"
    @focusout="
      !($event.currentTarget as HTMLElement).contains($event.relatedTarget as Node) && (open = false)
    "
  >
    <button class="icon" title="表情" aria-label="表情" @click="open = !open"><Smile /></button>
    <button
      class="icon"
      title="发送图片"
      aria-label="发送图片"
      :disabled="!online"
      @click="choose(true)"
    >
      <ImagePlus />
    </button>
    <button
      class="icon"
      title="发送文件"
      aria-label="发送文件"
      :disabled="!online"
      @click="choose(false)"
    >
      <Paperclip />
    </button>
    <input ref="picker" hidden type="file" @change="picked" />
    <div v-if="open" class="faces">
      <button v-for="c in emojis" :key="c" @click="insert(c)">{{ c }}</button>
    </div>
    <dialog ref="modal" @cancel.prevent="!busy && reset()">
      <section class="modal">
        <header>
          <h3>发送给 {{ room.name }}</h3>
          <button class="icon" aria-label="关闭" :disabled="busy" @click="reset"><X /></button>
        </header>
        <div class="stack" v-if="file">
          <img v-if="picture" :src="picture" alt="图片预览" />
          <div>
            <b>{{ file.name }}</b>
            <p>{{ sizeText(file.size) }} · 仅保存在本机演示环境</p>
          </div>
          <button class="primary" :disabled="busy || !online" @click="send">
            {{ busy ? '上传中…' : '确认发送' }}
          </button>
        </div>
      </section>
    </dialog>
  </div>
</template>
<style scoped>
.actions {
  display: flex;
  gap: 5px;
  position: relative;
}
.faces {
  position: absolute;
  bottom: 42px;
  left: 0;
  display: grid;
  grid-template-columns: repeat(8, 1fr);
  width: min(328px, 80vw);
  padding: 9px;
  box-shadow: 0 6px 24px #162c581a;
  background: white;
  border-radius: 14px;
  border: 1px solid var(--rule);
  z-index: 2;
}
.faces button {
  font-size: 21px;
  height: 38px;
  border-radius: 7px;
}
.faces button:hover {
  background: var(--fog);
}
img {
  max-height: 32vh;
  width: 100%;
  object-fit: contain;
  border-radius: 8px;
}
</style>
