import { del, get, post, put } from './http'
import type {
  CategoryNode,
  ChangePasswordRequest,
  GoodsDetail,
  GoodsSummary,
  LoginData,
  LoginRequest,
  PageData,
  PhoneCodeData,
  PhoneCodeSendRequest,
  PhoneLoginData,
  PhoneLoginRequest,
  RegisterRequest,
  ResetPasswordByPhoneRequest,
} from './types'

/**
 * 买家端接口：浏览类走 /api/public/**（免令牌），账号类走 /api/buyer/**（需登录）。
 * 字段名、枚举值与错误码以 simple-shop-doc/阶段四/openapi.json 与《契约交接》为准。
 */

/** 商品列表/搜索：仅在售；keyword 与 category_id 可叠加。 */
export function fetchGoods(params: {
  keyword?: string
  category_id?: string
  page?: number
  page_size?: number
}): Promise<PageData<GoodsSummary>> {
  return get<PageData<GoodsSummary>>('/public/goods', params)
}

/** 商品详情：仅在售可见；已下架或不存在返回 404 + 20011。 */
export function fetchGoodsDetail(id: string): Promise<GoodsDetail> {
  return get<GoodsDetail>('/public/goods/' + encodeURIComponent(id))
}

/** 类别树（一级带 children）。 */
export function fetchCategories(): Promise<CategoryNode[]> {
  return get<CategoryNode[]>('/public/categories')
}

/** 注册；成功后不返回令牌，需再调登录。 */
export function register(payload: RegisterRequest): Promise<null> {
  return post<null>('/buyer/auth/register', payload)
}

/** 登录；返回令牌与过期时间。 */
export function login(payload: LoginRequest): Promise<LoginData> {
  return post<LoginData>('/buyer/auth/session', payload)
}

/** 退出登录。 */
export function logout(): Promise<null> {
  return del<null>('/buyer/auth/session')
}

/** 发送手机验证码；验证码打印在后端终端，接口响应不回明文。 */
export function sendPhoneCode(payload: PhoneCodeSendRequest): Promise<PhoneCodeData> {
  return post<PhoneCodeData>('/buyer/auth/phone-code', payload)
}

/** 手机号 + 验证码登录；未注册手机号验证通过后自动建号。 */
export function loginByPhone(payload: PhoneLoginRequest): Promise<PhoneLoginData> {
  return post<PhoneLoginData>('/buyer/auth/session/phone-code', payload)
}

/** 登录后凭原密码修改；成功后后端吊销该账号全部会话。 */
export function changePassword(payload: ChangePasswordRequest): Promise<null> {
  return put<null>('/buyer/auth/password', payload)
}

/** 用手机验证码设置/重置密码；成功后后端吊销该账号全部会话。 */
export function resetPassword(payload: ResetPasswordByPhoneRequest): Promise<null> {
  return post<null>('/buyer/auth/password/reset', payload)
}
