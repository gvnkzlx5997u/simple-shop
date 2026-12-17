<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { sendPhoneCode } from '../api/buyer'
import { useCountdown } from '../composables/useCountdown'
import { useAuthStore } from '../stores/auth'
import { describeError } from '../utils/errorText'
import { safeRedirect } from '../utils/redirect'
import { validateCode, validatePhone } from '../validation/auth'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

type Mode = 'password' | 'phone'
const mode = ref<Mode>('password')

const username = ref('')
const password = ref('')
const phone = ref('')
const code = ref('')
const submitting = ref(false)
const sendingCode = ref(false)
const errorText = ref('')
const phoneNotice = ref('')
const resendDeadline = ref<string | null>(null)
const { remainingMs } = useCountdown(resendDeadline)
const resendSeconds = computed(() => Math.ceil(remainingMs.value / 1000))

const infoText = computed(() => {
  if (route.query.changed === '1') return '密码已修改，请使用新密码重新登录'
  if (route.query.reset === '1') return '密码已设置，请使用新密码登录'
  return ''
})

function switchMode(next: Mode) {
  if (mode.value === next) return
  mode.value = next
  errorText.value = ''
  phoneNotice.value = ''
}

async function onSubmit() {
  if (mode.value === 'phone') {
    await onPhoneSubmit()
    return
  }
  // 分开提示：只缺一项时告诉用户缺的是哪一项，不要笼统说"都要填"。
  const u = username.value.trim()
  if (!u && !password.value) {
    errorText.value = '请输入用户名和密码'
    return
  }
  if (!u) {
    errorText.value = '请输入用户名'
    return
  }
  if (!password.value) {
    errorText.value = '请输入密码'
    return
  }
  submitting.value = true
  errorText.value = ''
  try {
    await auth.login({ username: u, password: password.value })
    router.replace(safeRedirect(route.query.redirect) || { name: 'goods-list' })
  } catch (err) {
    errorText.value = describeError(err)
  } finally {
    submitting.value = false
  }
}

async function onSendLoginCode() {
  const reason = validatePhone(phone.value)
  if (reason) {
    errorText.value = reason
    return
  }
  if (remainingMs.value > 0 || sendingCode.value) return
  sendingCode.value = true
  errorText.value = ''
  phoneNotice.value = ''
  try {
    const data = await sendPhoneCode({ phone: phone.value.trim(), purpose: 'LOGIN' })
    resendDeadline.value = new Date(Date.now() + data.resend_after * 1000).toISOString()
    const minutes = Math.max(1, Math.round((new Date(data.expire_at).getTime() - Date.now()) / 60000))
    phoneNotice.value = `验证码已发送，${minutes} 分钟内有效。请查看后端终端日志获取验证码（当前未接短信网关）。`
  } catch (err) {
    errorText.value = describeError(err)
  } finally {
    sendingCode.value = false
  }
}

async function onPhoneSubmit() {
  const phoneReason = validatePhone(phone.value)
  if (phoneReason) {
    errorText.value = phoneReason
    return
  }
  const codeReason = validateCode(code.value)
  if (codeReason) {
    errorText.value = codeReason
    return
  }
  submitting.value = true
  errorText.value = ''
  try {
    const data = await auth.loginByPhone({ phone: phone.value.trim(), code: code.value.trim() })
    if (data.new_account) {
      // 隐式建号的账号只有随机占位密码，先引导用户用验证码设置登录密码。
      router.replace({
        name: 'reset-password',
        query: { phone: phone.value.trim(), first: '1' },
      })
      return
    }
    router.replace(safeRedirect(route.query.redirect) || { name: 'goods-list' })
  } catch (err) {
    errorText.value = describeError(err)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="mx-auto max-w-[960px] p-4">
    <div class="panel mx-auto mt-10 max-w-[400px] space-y-3">
      <h1 class="text-lg">买家登录</h1>

      <div role="tablist" class="tabs tabs-box">
        <button
          type="button"
          role="tab"
          class="tab"
          :class="{ 'tab-active': mode === 'password' }"
          :aria-selected="mode === 'password'"
          @click="switchMode('password')"
        >
          用户名密码登录
        </button>
        <button
          type="button"
          role="tab"
          class="tab"
          :class="{ 'tab-active': mode === 'phone' }"
          :aria-selected="mode === 'phone'"
          @click="switchMode('phone')"
        >
          手机验证码登录
        </button>
      </div>

      <p v-if="infoText" class="text-sm text-success">{{ infoText }}</p>

      <template v-if="mode === 'password'">
        <label class="block">
          <span class="mb-1 block text-base-content/60">用户名</span>
          <input
            v-model="username"
            class="input w-full"
            autocomplete="username"
            @keyup.enter="onSubmit"
          />
        </label>

        <label class="block">
          <span class="mb-1 block text-base-content/60">密码</span>
          <input
            v-model="password"
            type="password"
            class="input w-full"
            autocomplete="current-password"
            @keyup.enter="onSubmit"
          />
        </label>
      </template>

      <template v-else>
        <label class="block">
          <span class="mb-1 block text-base-content/60">手机号</span>
          <input
            v-model="phone"
            class="input w-full"
            inputmode="tel"
            autocomplete="tel"
            aria-label="手机号"
          />
        </label>

        <label class="block">
          <span class="mb-1 block text-base-content/60">验证码</span>
          <div class="flex gap-2">
            <input
              v-model="code"
              class="input w-full"
              inputmode="numeric"
              maxlength="6"
              autocomplete="one-time-code"
              aria-label="验证码"
              @keyup.enter="onSubmit"
            />
            <button
              type="button"
              class="btn btn-outline whitespace-nowrap"
              :disabled="sendingCode || resendSeconds > 0"
              @click="onSendLoginCode"
            >
              {{ resendSeconds > 0 ? `${resendSeconds}s 后重发` : '获取验证码' }}
            </button>
          </div>
        </label>
        <p v-if="phoneNotice" class="text-xs text-info">{{ phoneNotice }}</p>
        <p class="text-xs text-base-content/60">未注册的手机号验证通过后会自动创建账号。</p>
      </template>

      <p v-if="errorText" class="text-error">{{ errorText }}</p>

      <button class="btn btn-primary w-full" :disabled="submitting" @click="onSubmit">
        {{ submitting ? '登录中…' : '登录' }}
      </button>

      <p class="muted">
        还没有账号？<RouterLink class="link link-primary" :to="{ name: 'register' }">去注册</RouterLink>
      </p>
      <p class="muted text-sm">
        忘记密码或首次设置密码？
        <RouterLink class="link link-primary" :to="{ name: 'reset-password' }">
          用手机验证码设置/重置
        </RouterLink>
      </p>
    </div>
  </div>
</template>
