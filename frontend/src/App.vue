<script setup lang="ts">
import { ref, computed, onUnmounted } from 'vue'
import {
  Mail,
  LockKeyhole,
  Eye,
  EyeOff,
  ArrowRight,
  LoaderCircle,
  UserRound,
  KeyRound,
} from 'lucide-vue-next'
import { account, authenticate, captcha, reason, describe } from './api'
import Client from './Client.vue'

const mode = ref<'password' | 'code' | 'register'>('password')
const email = ref(''),
  password = ref(''),
  confirmPassword = ref(''),
  nickname = ref(''),
  code = ref('')
const show = ref(false),
  busy = ref(false),
  sending = ref(false),
  hint = ref('')
const emailInput = ref<HTMLInputElement>()
const mailbox = import.meta.env.VITE_XQ_LOCAL_MAIL === '1'
const deadlines = ref<Record<string, number>>({})
const now = ref(Date.now())
const timer = window.setInterval(() => (now.value = Date.now()), 1000)
onUnmounted(() => clearInterval(timer))
const seconds = computed(() =>
  Math.max(0, Math.ceil(((deadlines.value[email.value] || 0) - now.value) / 1000)),
)
function change(next: typeof mode.value) {
  mode.value = next
  reason.value = hint.value = password.value = confirmPassword.value = code.value = ''
  show.value = false
}
async function sendCode() {
  if (!emailInput.value?.reportValidity() || sending.value || seconds.value) return
  sending.value = true
  reason.value = hint.value = ''
  const address = email.value
  try {
    if (mailbox && !/@example\.com$/i.test(address))
      throw Error('本机收件箱仅供测试，请使用 @example.com 地址')
    await captcha(address)
    deadlines.value[address] = Date.now() + 300000
    hint.value = '请求已受理，请查收邮件。验证码 5 分钟内有效。'
  } catch (e) {
    reason.value = describe(e)
  } finally {
    sending.value = false
  }
}
async function submit() {
  if (busy.value || sending.value) return
  busy.value = true
  reason.value = hint.value = ''
  try {
    if (mode.value === 'register' && password.value !== confirmPassword.value)
      throw Error('两次输入的密码不一致')
    await authenticate(mode.value, {
      email: email.value,
      password: password.value,
      confirmPassword: confirmPassword.value,
      code: code.value,
      nickname: nickname.value.trim() || email.value.split('@')[0].slice(0, 50),
    })
    delete deadlines.value[email.value]
    change('password')
    email.value = nickname.value = ''
  } catch (e) {
    reason.value = describe(e)
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <Client v-if="account" :key="account.userId" />
  <main v-else class="landing">
    <section class="welcome">
      <aside>
        <div class="brand"><img src="/bridge.svg" alt="" />讯桥 <span>Xunqiao</span></div>
        <h1>让沟通跨越距离</h1>
        <p>分布式即时通信平台</p>
        <img class="river" src="/river.svg" alt="" />
      </aside>
      <form @submit.prevent="submit" class="auth">
        <h2>{{ mode === 'register' ? '创建讯桥账号' : '欢迎回来' }}</h2>
        <fieldset :disabled="busy || sending">
          <div v-if="mode !== 'register'" class="auth-tabs">
            <button type="button" :class="{ chosen: mode === 'password' }" @click="change('password')">
              密码登录
            </button>
            <button type="button" :class="{ chosen: mode === 'code' }" @click="change('code')">
              验证码登录
            </button>
          </div>
          <label v-else
            >昵称
            <div class="field">
              <UserRound /><input
                v-model="nickname"
                maxlength="50"
                placeholder="选填，默认使用邮箱前缀"
              /></div
          ></label>
          <label for="email">邮箱</label>
          <div class="field">
            <Mail /><input
              id="email"
              ref="emailInput"
              type="email"
              autocomplete="username"
              placeholder="请输入邮箱地址"
              required
              v-model.trim="email"
              @input="hint = reason = ''"
            />
          </div>
          <template v-if="mode !== 'password'">
            <label for="code">邮箱验证码</label>
            <div class="field">
              <KeyRound /><input
                id="code"
                required
                pattern="[0-9]{6}"
                inputmode="numeric"
                autocomplete="one-time-code"
                maxlength="6"
                placeholder="6 位验证码"
                v-model="code"
              />
              <button type="button" class="link" :disabled="seconds > 0" @click="sendCode">
                {{ sending ? '请求中…' : seconds ? seconds + ' 秒后重发' : '获取验证码' }}
              </button>
            </div>
            <small v-if="mailbox"
              >本机演示请用 @example.com ·
              <a href="http://127.0.0.1:18025/" target="_blank" rel="noopener noreferrer"
                >打开测试收件箱</a
              ></small
            >
          </template>
          <template v-if="mode !== 'code'">
            <label for="password">密码</label>
            <div class="field">
              <LockKeyhole /><input
                id="password"
                :type="show ? 'text' : 'password'"
                required
                minlength="6"
                maxlength="20"
                :autocomplete="mode === 'register' ? 'new-password' : 'current-password'"
                :placeholder="mode === 'register' ? '6 至 20 位密码' : '请输入密码'"
                v-model="password"
              /><button type="button" :aria-label="show ? '隐藏密码' : '显示密码'" @click="show = !show">
                <EyeOff v-if="show" /><Eye v-else />
              </button>
            </div>
            <template v-if="mode === 'register'"
              ><label for="confirm">确认密码</label>
              <div class="field">
                <LockKeyhole /><input
                  id="confirm"
                  type="password"
                  required
                  autocomplete="new-password"
                  placeholder="请再次输入密码"
                  v-model="confirmPassword"
                /></div
            ></template>
          </template>
          <div role="alert" class="warn" :class="{ muted: !reason }">{{ reason || hint }}</div>
          <button class="primary login">
            <LoaderCircle v-if="busy" class="spin" />{{
              busy ? '请稍候' : mode === 'register' ? '注册并登录' : '登录'
            }}<ArrowRight v-if="!busy" />
          </button>
          <button
            class="link toggle"
            type="button"
            @click="change(mode === 'register' ? 'password' : 'register')"
          >
            {{ mode === 'register' ? '已有账号，返回登录' : '没有账号？立即注册' }}
          </button>
        </fieldset>
      </form>
    </section>
  </main>
</template>
<style scoped>
.landing {
  height: auto;
  min-height: 100dvh;
}
.welcome .auth {
  margin-block: 30px;
}
.auth fieldset {
  gap: 0;
}
.auth label {
  margin: 13px 0 5px;
}
.auth small {
  margin-top: 6px;
}
.auth a,
.chosen {
  color: var(--blue);
}
.auth-tabs {
  display: flex;
  gap: 24px;
  margin: 14px 0 5px;
  color: var(--gray);
  border-bottom: 1px solid var(--rule);
}
.auth-tabs button {
  padding: 6px 0 10px;
}
.chosen {
  box-shadow: 0 2px var(--blue);
  font-weight: 600;
}
.toggle {
  margin-top: 18px;
}
.auth .warn {
  min-height: 40px;
}
.auth .muted {
  color: var(--gray);
}
</style>
