<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'

import { useAuthStore } from '../stores/auth'
import { describeError } from '../utils/errorText'
import { validateNewPassword } from '../validation/auth'

const auth = useAuthStore()
const router = useRouter()

const oldPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const submitting = ref(false)
const errorText = ref('')

async function onSubmit() {
  if (!oldPassword.value) {
    errorText.value = '请填原密码'
    return
  }
  const reason = validateNewPassword(newPassword.value, confirmPassword.value)
  if (reason) {
    errorText.value = reason
    return
  }
  submitting.value = true
  errorText.value = ''
  try {
    await auth.changePassword(oldPassword.value, newPassword.value)
    // 改密会让全部会话失效（含当前），账号安全页也随登录态一起离开。
    router.replace({ name: 'login', query: { changed: '1' } })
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
      <h1 class="text-lg">修改密码</h1>
      <p class="text-sm text-base-content/60">
        修改成功后当前账号的所有登录会话都会失效，需要用新密码重新登录。
      </p>

      <label class="block">
        <span class="mb-1 block text-base-content/60">原密码</span>
        <input
          v-model="oldPassword"
          type="password"
          class="input w-full"
          autocomplete="current-password"
          aria-label="原密码"
        />
      </label>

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
        {{ submitting ? '提交中…' : '修改密码' }}
      </button>

      <hr class="border-base-300" />
      <p class="text-sm text-base-content/60">
        不知道原密码（例如通过手机验证码或智能体下单自动建号）？
      </p>
      <RouterLink class="btn btn-outline w-full" :to="{ name: 'reset-password' }">
        用手机验证码设置 / 重置密码
      </RouterLink>
    </div>
  </div>
</template>
