<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'

import { resetPassword, sendPhoneCode } from '../api/buyer'
import { useCountdown } from '../composables/useCountdown'
import { useAuthStore } from '../stores/auth'
import { describeError } from '../utils/errorText'
import { validateCode, validateNewPassword, validatePhone } from '../validation/auth'

const route = useRoute()
const auth = useAuthStore()

const phone = ref(typeof route.query.phone === 'string' ? route.query.phone : '')
const code = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const submitting = ref(false)
const sendingCode = ref(false)
const errorText = ref('')
const notice = ref('')
const done = ref(false)
const resendDeadline = ref<string | null>(null)
const { remainingMs } = useCountdown(resendDeadline)
const resendSeconds = computed(() => Math.ceil(remainingMs.value / 1000))
const first = route.query.first === '1'

async function onSendCode() {
  const reason = validatePhone(phone.value)
  if (reason) {
    errorText.value = reason
    return
  }
  if (remainingMs.value > 0 || sendingCode.value) return
  sendingCode.value = true
  errorText.value = ''
  notice.value = ''
  try {
    const data = await sendPhoneCode({ phone: phone.value.trim(), purpose: 'RESET_PASSWORD' })
    resendDeadline.value = new Date(Date.now() + data.resend_after * 1000).toISOString()
    const minutes = Math.max(1, Math.round((new Date(data.expire_at).getTime() - Date.now()) / 60000))
    notice.value = `验证码已发送，${minutes} 分钟内有效。请查看后端终端日志获取验证码（当前未接短信网关）。`
  } catch (err) {
    errorText.value = describeError(err)
  } finally {
    sendingCode.value = false
  }
}

async function onSubmit() {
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
  const passwordReason = validateNewPassword(newPassword.value, confirmPassword.value)
  if (passwordReason) {
    errorText.value = passwordReason
    return
  }
  submitting.value = true
  errorText.value = ''
  try {
    await resetPassword({
      phone: phone.value.trim(),
      code: code.value.trim(),
      new_password: newPassword.value,
    })
    // 重置成功后该账号全部会话已被后端吊销，本地令牌一并清掉。
    auth.clearSession()
    done.value = true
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
      <h1 class="text-lg">设置 / 重置密码</h1>

      <div v-if="done" class="space-y-3">
        <p class="text-success">密码已设置，请使用新密码登录。</p>
        <RouterLink class="btn btn-primary w-full" :to="{ name: 'login', query: { reset: '1' } }">
          去登录
        </RouterLink>
      </div>

      <template v-else>
        <p v-if="first" class="text-sm text-info">
          账号已创建。请用手机号获取验证码，设置登录密码。
        </p>
        <p class="text-sm text-base-content/60">
          适用于手机验证码登录后首次设置密码，或忘记原密码的买家。
        </p>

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
            />
            <button
              type="button"
              class="btn btn-outline whitespace-nowrap"
              :disabled="sendingCode || resendSeconds > 0"
              @click="onSendCode"
            >
              {{ resendSeconds > 0 ? `${resendSeconds}s 后重发` : '获取验证码' }}
            </button>
          </div>
        </label>
        <p v-if="notice" class="text-xs text-info">{{ notice }}</p>

        <label class="block">
          <span class="mb-1 block text-base-content/60">新密码</span>
          <input
            v-model="newPassword"
            type="password"
            class="input w-full"
            autocomplete="new-password"
            aria-label="新密码"
          />
          <small class="mt-1 block text-xs text-base-content/60">至少 8 位</small>
        </label>

        <label class="block">
          <span class="mb-1 block text-base-content/60">确认新密码</span>
          <input
            v-model="confirmPassword"
            type="password"
            class="input w-full"
            autocomplete="new-password"
            aria-label="确认新密码"
          />
        </label>

        <p v-if="errorText" class="text-error">{{ errorText }}</p>

        <button class="btn btn-primary w-full" :disabled="submitting" @click="onSubmit">
          {{ submitting ? '提交中…' : '设置新密码' }}
        </button>

        <p class="muted">
          <RouterLink class="link link-primary" :to="{ name: 'login' }">返回登录</RouterLink>
        </p>
      </template>
    </div>
  </div>
</template>
