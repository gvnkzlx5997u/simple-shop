import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

import * as api from '../api/buyer'
import { onUnauthorized } from '../api/http'
import { clearToken, getToken, saveToken } from '../api/token'
import type {
  LoginRequest,
  PhoneLoginData,
  PhoneLoginRequest,
  RegisterRequest,
} from '../api/types'
import { clearCartLocal } from '../utils/cartStorage'

/**
 * 登录态。
 *
 * 后端没有「查当前登录态」的接口，所以刷新页面后只能靠 localStorage 里有没有 token
 * 判断已登录；令牌真失效时由第一个业务请求返回 401 / code 10002 触发统一跳登录。
 */
export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(getToken())
  const username = ref<string | null>(localStorage.getItem('simple-shop.buyer.username'))

  const isLoggedIn = computed(() => !!token.value)

  function setSession(t: string, expireAt: string, name: string): void {
    saveToken(t, expireAt)
    localStorage.setItem('simple-shop.buyer.username', name)
    token.value = t
    username.value = name
  }

  function clearSession(): void {
    // 先按当前用户名清掉购物车本地状态：数量与勾选只存本地，换账号不能串数据（D3-1）。
    if (username.value) {
      clearCartLocal(username.value)
    }
    clearToken()
    localStorage.removeItem('simple-shop.buyer.username')
    token.value = null
    username.value = null
  }

  async function login(payload: LoginRequest): Promise<void> {
    const data = await api.login(payload)
    setSession(data.token, data.expire_at, payload.username)
  }

  async function registerAndLogin(payload: RegisterRequest): Promise<void> {
    await api.register(payload)
    // 注册接口不返回令牌，按交接文档需再登录一次。
    await login({ username: payload.username, password: payload.password })
  }

  /** 手机号 + 验证码登录；未注册手机号由后端自动建号并回报 new_account。 */
  async function loginByPhone(payload: PhoneLoginRequest): Promise<PhoneLoginData> {
    const data = await api.loginByPhone(payload)
    setSession(data.token, data.expire_at, payload.phone.trim())
    return data
  }

  /** 改密成功后全部会话立即失效（含本次），因此本地状态必须同步清空。 */
  async function changePassword(oldPassword: string, newPassword: string): Promise<void> {
    await api.changePassword({ old_password: oldPassword, new_password: newPassword })
    clearSession()
  }

  async function logout(): Promise<void> {
    try {
      await api.logout()
    } catch {
      // 令牌已失效时退出接口也会报错，本地清掉即可。
    }
    clearSession()
  }

  // 401 / code 10002 统一清会话；跳转由 main.ts 里注册的回调负责。
  onUnauthorized(() => {
    clearSession()
  })

  return {
    token,
    username,
    isLoggedIn,
    login,
    loginByPhone,
    registerAndLogin,
    changePassword,
    logout,
    clearSession,
  }
})
