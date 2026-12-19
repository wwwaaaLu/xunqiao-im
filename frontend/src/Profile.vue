<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { Camera, X } from 'lucide-vue-next'
import { account, api, describe, save } from './api'
import Avatar from './Avatar.vue'
const emit = defineEmits<{ close: []; notice: [s: string] }>()
const dialog = ref<HTMLDialogElement>(),
  file = ref<HTMLInputElement>()
const preview = ref(''),
  error = ref(''),
  busy = ref(false)
onMounted(() => dialog.value?.showModal())
async function pick() {
  const input = file.value!,
    f = input.files?.[0]
  input.value = ''
  if (!f) return
  busy.value = true
  preview.value = error.value = ''
  try {
    if (!['image/png', 'image/jpeg', 'image/webp'].includes(f.type) || f.size > 5 * 1024 * 1024)
      throw Error('请选择不超过 5 MB 的 PNG、JPEG 或 WebP 图片')
    const image = await createImageBitmap(f)
    const canvas = document.createElement('canvas'),
      ctx = canvas.getContext('2d')!
    const side = Math.min(image.width, image.height)
    try {
      for (const size of [96, 72, 56, 40, 32, 24]) {
        canvas.width = canvas.height = size
        ctx.fillStyle = 'white'
        ctx.fillRect(0, 0, size, size)
        ctx.drawImage(
          image,
          (image.width - side) / 2,
          (image.height - side) / 2,
          side,
          side,
          0,
          0,
          size,
          size,
        )
        const uri = canvas.toDataURL('image/webp', 0.72)
        if (uri.startsWith('data:image/webp;') && uri.length <= 1024) {
          preview.value = uri
          return
        }
      }
      throw Error('图片过于复杂，请换一张背景简单的图片')
    } finally {
      image.close()
    }
  } catch (e) {
    error.value = e instanceof DOMException ? '图片读取失败' : describe(e)
  } finally {
    busy.value = false
  }
}
async function update() {
  if (!account.value || !preview.value || busy.value) return
  const uid = account.value.userId
  busy.value = true
  try {
    const ok = await api<boolean>('user/update/avatar', { userId: uid, uri: preview.value })
    if (!ok) throw Error('头像保存失败')
    if (account.value?.userId === uid) {
      save({ ...account.value, avatar: preview.value })
      emit('close')
      emit('notice', '头像已更新')
    }
  } catch (e) {
    error.value = describe(e)
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <dialog ref="dialog" @cancel.prevent="!busy && emit('close')" @click.self="!busy && emit('close')">
    <section class="modal" v-if="account">
      <header>
        <h3>个人资料</h3>
        <button class="icon" aria-label="关闭" :disabled="busy" @click="emit('close')"><X /></button>
      </header>
      <div class="row">
        <Avatar :name="account.nickname" :url="preview || account.avatar" />
        <div>
          <b>{{ account.nickname }}</b
          ><br /><button class="link" :disabled="busy" @click="file?.click()"><Camera />更换头像</button>
        </div>
      </div>
      <input hidden type="file" ref="file" accept="image/png,image/jpeg,image/webp" @change="pick" />
      <dl>
        <dt>账号 ID</dt>
        <dd>{{ account.userId }}</dd>
        <dt>邮箱</dt>
        <dd>{{ account.email }}</dd>
        <dt>简介</dt>
        <dd>{{ account.description || '暂未填写' }}</dd>
      </dl>
      <div class="warn" role="alert">{{ error }}</div>
      <div v-if="preview" class="stack">
        <small>头像将居中裁剪并压缩成方形缩略图。</small
        ><button class="primary" :disabled="busy" @click="update">保存头像</button>
      </div>
    </section>
  </dialog>
</template>
<style scoped>
.avatar {
  width: 76px;
  height: 76px;
  font-size: 24px;
  border-radius: 21px;
}
b {
  font-size: 18px;
}
dl {
  display: grid;
  grid-template-columns: 84px 1fr;
  row-gap: 15px;
  border-top: 1px solid var(--rule);
  padding-top: 18px;
  margin-top: 24px;
}
dt {
  color: var(--gray);
}
dd {
  margin: 0;
}
</style>
