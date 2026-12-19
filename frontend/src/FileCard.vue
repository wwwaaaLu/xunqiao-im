<script setup lang="ts">
import { computed, ref, onMounted, onUnmounted } from 'vue'
import { FileText, Download, X, RotateCw } from 'lucide-vue-next'
import { api, describe } from './api'
import { safeName, sizeText, type Attachment } from './attachment'
const props = defineProps<{ item: Attachment; session: string }>()
const picture = computed(() => props.item.type.startsWith('image/'))
const preview = ref<HTMLDialogElement>()
const url = ref(''),
  busy = ref(false),
  error = ref('')
let alive = true
async function fetchFile() {
  if (url.value || busy.value) return
  busy.value = true
  error.value = ''
  try {
    const blob = await api<Blob>('local/files/' + props.session + '/' + props.item.id)
    if (blob.size !== props.item.size || blob.type !== props.item.type) throw Error('文件信息不匹配')
    if (alive) url.value = URL.createObjectURL(blob)
  } catch (e) {
    error.value = describe(e)
  } finally {
    busy.value = false
  }
}
async function download() {
  await fetchFile()
  if (!alive || !url.value) return
  const a = document.createElement('a')
  a.href = url.value
  a.download = safeName(props.item.name)
  a.click()
}
onMounted(() => {
  if (picture.value) void fetchFile()
})
onUnmounted(() => {
  alive = false
  if (url.value) URL.revokeObjectURL(url.value)
})
</script>
<template>
  <div class="card">
    <button v-if="picture && url" class="photo" aria-label="查看大图" @click="preview?.showModal()">
      <img :src="url" :alt="item.name" @error="error = '图片无法解码'" />
    </button>
    <div v-else-if="picture && !error" class="photo"></div>
    <div class="row">
      <FileText v-if="!picture" class="doc" />
      <div class="grow">
        <b class="cut" :title="item.name">{{ item.name }}</b
        ><small>{{ busy ? '加载中…' : sizeText(item.size) }}</small>
      </div>
      <button class="icon" aria-label="下载附件" title="下载附件" :disabled="busy" @click="download">
        <RotateCw v-if="error" /><Download v-else />
      </button>
    </div>
    <small class="warn" v-if="error">{{ error }}</small>
  </div>
  <dialog ref="preview" v-if="picture" @click.self="preview?.close()">
    <header>
      <b class="grow cut">{{ item.name }}</b
      ><button class="icon" aria-label="保存图片" @click="download"><Download /></button
      ><button class="icon" aria-label="关闭大图" @click="preview?.close()"><X /></button>
    </header>
    <img v-if="url" :src="url" :alt="item.name" />
  </dialog>
</template>
<style scoped>
.card {
  width: 252px;
  max-width: 100%;
  background: white;
  border: 1px solid var(--rule);
  border-radius: 12px;
  overflow: hidden;
}
.card .row {
  padding: 11px 12px;
}
.doc {
  color: var(--blue);
  height: 30px;
  width: 30px;
}
.photo {
  display: block;
  width: 100%;
  height: 156px;
  background: var(--fog);
  cursor: zoom-in;
}
.photo img {
  width: 100%;
  height: 100%;
  object-fit: contain;
}
.card .warn {
  padding: 0 12px 10px;
  display: block;
}
dialog {
  width: fit-content;
  max-width: 90vw;
}
dialog img {
  display: block;
  max-width: 88vw;
  max-height: 74vh;
  margin: auto;
}
dialog header {
  height: 56px;
  padding: 0 14px;
}
</style>
