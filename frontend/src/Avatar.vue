<script setup lang="ts">
import { computed, ref } from 'vue'
import { UsersRound } from 'lucide-vue-next'
const props = defineProps<{ name: string; url?: string; group?: boolean }>()
const bad = ref('')
const colors = ['#3573df', '#108a8b', '#8663d8', '#c27740', '#4872b3', '#b85478']
const bg = computed(
  () => colors[Array.from(props.name || '').reduce((s, c) => s + c.charCodeAt(0), 0) % colors.length],
)
</script>
<template>
  <span class="avatar" :style="{ background: group ? '#6077d5' : bg }">
    <img
      v-if="url && (/^(https?:\/\/|data:image\/webp;base64,)/.test(url)) && bad !== url"
      :src="url"
      referrerpolicy="no-referrer"
      alt=""
      @error="bad = url"
    />
    <UsersRound v-else-if="group" /><template v-else>{{
      name?.match(/\d{2}$/)?.[0] || name?.slice(0, 1) || '?'
    }}</template>
  </span>
</template>
