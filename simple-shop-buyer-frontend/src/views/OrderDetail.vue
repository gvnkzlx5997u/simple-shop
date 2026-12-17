<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'

import { fetchAftersales } from '../api/aftersale'
import { ApiError } from '../api/http'
import { cancelOrder, confirmReceipt, fetchOrder, fetchOrderItems, updateOrderAddress } from '../api/order'
import { ApiCode } from '../api/types'
import type { AftersaleData, OrderData, OrderItemData } from '../api/types'
import EmptyState from '../components/common/EmptyState.vue'
import FormModal from '../components/common/FormModal.vue'
import StatusTag from '../components/common/StatusTag.vue'
import OrderItemsTable from '../components/order/OrderItemsTable.vue'
import { useCountdown } from '../composables/useCountdown'
import { useAddressStore } from '../stores/address'
import {
  AFTERSALE_STATUS_TONES,
  aftersaleResultText,
  aftersaleStatusText,
} from '../utils/aftersaleStatus'
import { describeError } from '../utils/errorText'
import { formatMoney, formatTime } from '../utils/format'
import {
  ORDER_STATUS_TONES,
  canApplyAftersale,
  canCancelByBuyer,
  canConfirmReceipt,
  canPayByBuyer,
  canUpdateAddressByBuyer,
  isTerminal,
  orderStatusText,
  paymentChannelText,
} from '../utils/orderStatus'

const route = useRoute()
const router = useRouter()
const orderId = computed(() => String(route.params.id ?? ''))

/**
 * 订单头与明细**分开加载、分开报错**。
 * 明细接口挂了不该让整页变成错误页——订单号、状态、金额这些照样能读。
 */
const order = ref<OrderData | null>(null)
const orderLoading = ref(false)
const orderError = ref('')
const notFound = ref(false)

const items = ref<OrderItemData[]>([])
const itemsLoading = ref(false)
const itemsError = ref('')

/** 售后列表不内嵌在订单详情里，按 order_id 单独查，也单独报错。 */
const aftersales = ref<AftersaleData[]>([])
const aftersalesLoading = ref(false)
const aftersalesError = ref('')

const cancelling = ref(false)
const confirmingCancel = ref(false)
const receiving = ref(false)
const confirmingReceipt = ref(false)
const notice = ref('')
const actionError = ref('')

const payable = computed(() => !!order.value && canPayByBuyer(order.value.status))
const cancellable = computed(() => !!order.value && canCancelByBuyer(order.value.status))
const receivable = computed(() => !!order.value && canConfirmReceipt(order.value.status))
const finished = computed(() => !!order.value && isTerminal(order.value.status))
/** 已支付的单取消要全额退款，确认文案要说清楚，待支付的没有这回事。 */
const paid = computed(() => !!order.value?.paid_at)

/** 补/改收货地址的弹窗：只在未发货状态露出入口，选的是地址簿里的已有条目。 */
const addresses = useAddressStore()
const addressDialogOpen = ref(false)
const selectedAddressId = ref('')
const savingAddress = ref(false)
const addressError = ref('')
const addressEditable = computed(
  () => !!order.value && canUpdateAddressByBuyer(order.value.status),
)

function closeAddressDialog(): void {
  if (savingAddress.value) return
  addressDialogOpen.value = false
  addressError.value = ''
}

/** 快照恰好来自某条地址就选它，否则用默认地址；不在本地推算地址内容，只按地址簿当前数据选。 */
function preselectAddress(): void {
  const snapshot = order.value
  if (!snapshot) return
  const current = addresses.items.find(
    (item) =>
      item.receiver_name === snapshot.receiver_name &&
      item.receiver_phone === snapshot.receiver_phone &&
      item.detail_address === snapshot.receiver_address,
  )
  selectedAddressId.value =
    current?.id ?? addresses.defaultAddress?.id ?? addresses.items[0]?.id ?? ''
}

/** 打开时重拉地址簿；已有缓存就先预选，避免弹窗先亮出空选项再跳变。 */
async function openAddressDialog(): Promise<void> {
  if (!order.value || !addressEditable.value) return
  actionError.value = ''
  notice.value = ''
  addressError.value = ''
  selectedAddressId.value = ''
  addressDialogOpen.value = true
  if (addresses.loaded) preselectAddress()
  await addresses.load()
  if (!addressDialogOpen.value) return
  preselectAddress()
}

/** 地址簿首次加载失败后重试：加载成功照常预选，不要用户再手选一次。 */
async function retryAddressDialog(): Promise<void> {
  await addresses.load()
  if (addressDialogOpen.value && addresses.loaded) preselectAddress()
}

async function submitAddressChange(): Promise<void> {
  if (!order.value || !selectedAddressId.value || savingAddress.value) return
  savingAddress.value = true
  addressError.value = ''
  try {
    await updateOrderAddress(order.value.order_id, selectedAddressId.value)
    addressDialogOpen.value = false
    notice.value = '收货地址已更新'
    actionError.value = ''
    await loadOrder()
  } catch (err) {
    addressError.value = describeError(err)
    if (err instanceof ApiError && err.code === ApiCode.ADDRESS_REQUIRED) {
      // 选中的地址可能刚被删掉：重拉地址簿并重新预选，不用关弹窗重来。
      await addresses.load()
      preselectAddress()
    }
    if (
      err instanceof ApiError &&
      (err.code === ApiCode.ORDER_STATUS_INVALID || err.code === ApiCode.ORDER_NOT_FOUND)
    ) {
      // 订单可能已在别处发货或取消：收起弹窗、把原因放到详情页，并刷新订单真实状态。
      addressDialogOpen.value = false
      actionError.value = addressError.value
      addressError.value = ''
      await loadOrder()
    }
  } finally {
    savingAddress.value = false
  }
}

const deadline = computed(() => order.value?.pay_deadline ?? null)
const { text: countdown, expired } = useCountdown(deadline)

/**
 * 真实渠道（支付宝）回跳后的结果确认。
 *
 * 异步通知与浏览器回跳没有顺序保证：用户可能先回到页面，通知几十秒后才到。
 * 这期间订单还是待支付，如果不解释，用户会以为没付成功而重复付款。
 * 轮询只解决「看」的问题，不改任何状态——真正的状态由后端通知推进。
 */
const PAY_RETURN_POLL_TIMES = 10
const PAY_RETURN_POLL_INTERVAL_MS = 1500

const confirmingPayment = ref(false)
const payConfirmPending = ref(false)
let payReturnAborted = false

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => {
    window.setTimeout(resolve, ms)
  })
}

async function confirmPaymentResult(): Promise<void> {
  if (!order.value) return
  if (order.value.paid_at) {
    notice.value = '支付成功'
    return
  }
  // 已取消 / 已超时等情况不必轮询：它不会因为通知变成已支付。
  if (order.value.status !== 'PENDING_PAYMENT') return

  confirmingPayment.value = true
  for (let attempt = 0; attempt < PAY_RETURN_POLL_TIMES; attempt += 1) {
    await sleep(PAY_RETURN_POLL_INTERVAL_MS)
    if (payReturnAborted) return
    await loadOrder()
    if (payReturnAborted) return
    if (!order.value) break
    if (order.value.paid_at) {
      confirmingPayment.value = false
      notice.value = '支付成功'
      return
    }
    if (order.value.status !== 'PENDING_PAYMENT') break
  }
  if (payReturnAborted) return
  confirmingPayment.value = false
  // 超时只是「还没收到」，不代表失败：提示刷新，而不是催用户重新支付。
  payConfirmPending.value = order.value?.status === 'PENDING_PAYMENT'
}

async function loadOrder(): Promise<void> {
  orderLoading.value = true
  orderError.value = ''
  notFound.value = false
  try {
    order.value = await fetchOrder(orderId.value)
    // 支付结果到了就收掉「确认中」的提示；轮询与手动刷新都会经过这里。
    if (order.value.paid_at) payConfirmPending.value = false
  } catch (err) {
    order.value = null
    // 别人的订单后端也按「不存在」返回，所以 404 / 60001 都当空态处理。
    notFound.value =
      err instanceof ApiError && (err.code === ApiCode.ORDER_NOT_FOUND || err.httpStatus === 404)
    if (!notFound.value) {
      orderError.value = describeError(err)
    }
  } finally {
    orderLoading.value = false
  }
}

async function loadItems(): Promise<void> {
  itemsLoading.value = true
  itemsError.value = ''
  try {
    const data = await fetchOrderItems(orderId.value)
    // 顺序直接沿用后端返回，前端不重排。
    items.value = data.items ?? []
  } catch (err) {
    itemsError.value = describeError(err)
    items.value = []
  } finally {
    itemsLoading.value = false
  }
}

async function loadAll(): Promise<void> {
  await loadOrder()
  if (order.value) {
    void loadItems()
    void loadAftersales()
  }
}

async function loadAftersales(): Promise<void> {
  aftersalesLoading.value = true
  aftersalesError.value = ''
  try {
    const data = await fetchAftersales({ order_id: orderId.value, page: 1, page_size: 100 })
    aftersales.value = data.items ?? []
  } catch (err) {
    aftersalesError.value = describeError(err)
    aftersales.value = []
  } finally {
    aftersalesLoading.value = false
  }
}

/** 售后按订单项申请，入口带 order_item_id，不用 sku_id。 */
function onApply(orderItemId: string): void {
  void router.push({
    name: 'aftersale-apply',
    query: { order_id: orderId.value, order_item_id: orderItemId },
  })
}

/** 第一次点先问，第二次点才真做——比 window.confirm 可控，也不会被浏览器拦。 */
function askCancel(): void {
  actionError.value = ''
  notice.value = ''
  confirmingCancel.value = true
}

function askReceipt(): void {
  actionError.value = ''
  notice.value = ''
  confirmingReceipt.value = true
}

async function doCancel(): Promise<void> {
  if (!order.value || cancelling.value) return
  cancelling.value = true
  actionError.value = ''
  try {
    const result = await cancelOrder(order.value.order_id)
    // 就地更新状态，不整页重拉：明细没变，重拉只会闪一下。
    order.value = { ...order.value, status: result.status, update_at: result.update_at }
    notice.value = paid.value ? '订单已取消，已支付金额将原路退回' : '订单已取消'
    confirmingCancel.value = false
    // 已支付的单取消会产生退款，而「已退款」是后端查询时算的派生值，只有重拉才拿得到。
    if (paid.value) await loadOrder()
  } catch (err) {
    actionError.value = describeError(err)
  } finally {
    cancelling.value = false
  }
}

async function doConfirmReceipt(): Promise<void> {
  if (!order.value || receiving.value) return
  receiving.value = true
  actionError.value = ''
  try {
    const result = await confirmReceipt(order.value.order_id)
    order.value = { ...order.value, status: result.status, update_at: result.update_at }
    notice.value = '已确认收货，交易完成'
    confirmingReceipt.value = false
  } catch (err) {
    // 缺货（60004）时订单停在已发货，状态不动，卖家补货后可以再来一次。
    actionError.value = describeError(err)
  } finally {
    receiving.value = false
  }
}

onMounted(() => {
  // Mock 渠道同步成功：支付页跳回来时带 paid=1，可以直接给成功反馈。
  if (route.query.paid === '1') notice.value = '支付成功'
  // 真实渠道回跳带 returned=1：此时结果未知，必须再问后端几次（见 confirmPaymentResult）。
  const fromGateway = route.query.returned === '1'
  void loadAll().then(() => {
    if (fromGateway) void confirmPaymentResult()
  })
})

onBeforeUnmount(() => {
  payReturnAborted = true
})
</script>

<template>
  <div class="mx-auto max-w-[960px] space-y-3 p-4">
    <div class="flex items-baseline justify-between">
      <h1 class="text-lg">订单详情</h1>
      <RouterLink to="/orders" class="link text-xs text-base-content/60">返回订单列表</RouterLink>
    </div>

    <p v-if="orderLoading && !order" class="muted">加载中…</p>

    <EmptyState
      v-else-if="notFound"
      title="订单不存在"
      description="这笔订单可能已被删除，或者不属于当前账号。"
    >
      <RouterLink class="btn btn-primary btn-sm" to="/orders">返回我的订单</RouterLink>
    </EmptyState>

    <!-- 订单头自己也要能重试：明细挂了有重试、头挂了却只能干看，就不叫「两块独立处理」了 -->
    <div v-else-if="orderError" class="panel flex items-center gap-3">
      <p class="flex-1 text-error">{{ orderError }}</p>
      <button class="btn btn-outline btn-sm" @click="loadAll">重试</button>
    </div>

    <template v-else-if="order">
      <p v-if="notice" class="notice text-success" data-testid="notice">{{ notice }}</p>
      <p v-if="actionError" class="text-error">{{ actionError }}</p>

      <div
        v-if="confirmingPayment"
        class="alert alert-info alert-soft"
        data-testid="pay-confirming"
      >
        <span class="flex-1">正在确认支付结果，请稍候…</span>
      </div>

      <div
        v-else-if="payConfirmPending"
        class="alert alert-warning alert-soft flex-wrap"
        data-testid="pay-confirm-pending"
      >
        <span class="flex-1">
          还没收到支付结果。如果你已在支付宝完成付款，请稍后刷新本页确认，不要重复支付。
        </span>
        <button class="btn btn-outline btn-sm" @click="loadAll">刷新</button>
      </div>

      <div class="panel">
        <div class="mb-3 flex items-center gap-2.5">
          <span class="text-[15px] font-semibold tracking-wide">{{ order.order_no }}</span>
          <StatusTag :label="orderStatusText(order.status)" :tone="ORDER_STATUS_TONES[order.status]" />
        </div>
        <div class="grid grid-cols-[88px_minmax(0,1fr)] gap-x-3 gap-y-1.5 text-sm">
          <span class="muted">下单时间</span>
          <span>{{ formatTime(order.create_at) }}</span>
          <span class="muted">最近更新</span>
          <span>{{ formatTime(order.update_at) }}</span>
          <span class="muted">商品件数</span>
          <span>{{ order.item_count }} 件</span>
          <span class="muted">订单总额</span>
          <span class="amount font-semibold text-error" data-testid="order-total">
            ¥{{ formatMoney(order.total_amount) }}
          </span>
          <template v-if="order.refunded_amount > 0">
            <span class="muted">已退款</span>
            <span class="font-semibold" data-testid="order-refunded">
              ¥{{ formatMoney(order.refunded_amount) }}
            </span>
          </template>
          <template v-if="order.aftersale_count > 0">
            <span class="muted">售后单</span>
            <span>{{ order.aftersale_count }} 条</span>
          </template>
        </div>
      </div>

      <div v-if="payable" class="alert alert-warning alert-soft flex-wrap">
        <span v-if="expired" class="flex-1">支付时限已过，订单将被系统取消。</span>
        <span v-else class="flex-1">
          待支付，距截止还有
          <span class="font-semibold" data-testid="pay-countdown">{{ countdown }}</span>
        </span>
        <button v-if="expired" class="btn btn-outline btn-sm" @click="loadOrder">刷新</button>
        <RouterLink
          v-else
          class="btn btn-primary btn-sm"
          data-testid="order-pay-entry"
          :to="{ name: 'order-pay', params: { id: order.order_id } }"
        >
          去支付
        </RouterLink>
      </div>

      <div class="panel">
        <div class="mb-2.5 flex flex-wrap items-center justify-between gap-2">
          <h2 class="text-[15px]">收货信息</h2>
          <button
            v-if="addressEditable"
            class="btn btn-outline btn-sm"
            data-testid="order-address-edit"
            @click="openAddressDialog"
          >
            补/改收货地址
          </button>
        </div>
        <div class="grid grid-cols-[88px_minmax(0,1fr)] gap-x-3 gap-y-1.5 text-sm">
          <span class="muted">收货人</span>
          <span>{{ order.receiver_name }}</span>
          <span class="muted">手机号</span>
          <span>{{ order.receiver_phone }}</span>
          <span class="muted">详细地址</span>
          <span>{{ order.receiver_address }}</span>
        </div>
        <p class="muted mt-2 text-xs">
          {{
            addressEditable
              ? '订单只保留下单时的收货快照，改地址簿不会影响本单；发货前可在这里从地址簿重新选一条。'
              : '这是下单时的收货信息快照，改地址簿不会影响这张订单。'
          }}
        </p>
      </div>

      <div v-if="order.paid_at" class="panel">
        <h2 class="mb-2.5 text-[15px]">支付信息</h2>
        <div class="grid grid-cols-[88px_minmax(0,1fr)] gap-x-3 gap-y-1.5 text-sm">
          <span class="muted">支付渠道</span>
          <span>{{ paymentChannelText(order.payment_channel) }}</span>
          <span class="muted">支付时间</span>
          <span>{{ formatTime(order.paid_at) }}</span>
        </div>
      </div>

      <div v-if="order.carrier || order.tracking_no" class="panel" data-testid="order-logistics">
        <h2 class="mb-2.5 text-[15px]">物流信息</h2>
        <div class="grid grid-cols-[88px_minmax(0,1fr)] gap-x-3 gap-y-1.5 text-sm">
          <span class="muted">承运商</span>
          <span>{{ order.carrier }}</span>
          <span class="muted">物流单号</span>
          <!-- 一个订单可能拆成多个包裹，单号是多行文本，换行要保留 -->
          <span class="whitespace-pre-line break-all">{{ order.tracking_no }}</span>
          <template v-if="order.logistics_remark">
            <span class="muted">物流备注</span>
            <span class="whitespace-pre-line">{{ order.logistics_remark }}</span>
          </template>
        </div>
      </div>

      <div class="panel">
        <h2 class="mb-2.5 text-[15px]">商品明细</h2>

        <p v-if="itemsLoading" class="muted">明细加载中…</p>

        <div v-else-if="itemsError" class="flex items-center gap-3">
          <p class="flex-1 text-error">{{ itemsError }}</p>
          <button class="btn btn-outline btn-sm" @click="loadItems">重试</button>
        </div>

        <OrderItemsTable
          v-else-if="items.length"
          :items="items"
          :apply-enabled="canApplyAftersale(order.status)"
          @apply="onApply"
        />

        <p v-else class="muted">这笔订单没有明细</p>
      </div>

      <div
        v-if="aftersalesLoading || aftersalesError || aftersales.length"
        class="panel"
        data-testid="order-aftersales"
      >
        <h2 class="mb-2.5 text-[15px]">售后记录</h2>

        <p v-if="aftersalesLoading" class="muted">售后记录加载中…</p>

        <div v-else-if="aftersalesError" class="flex items-center gap-3">
          <p class="flex-1 text-error">{{ aftersalesError }}</p>
          <button class="btn btn-outline btn-sm" @click="loadAftersales">重试</button>
        </div>

        <div v-else class="space-y-2">
          <RouterLink
            v-for="entry in aftersales"
            :key="entry.aftersale_id"
            :to="{ name: 'aftersale-detail', params: { id: entry.aftersale_id } }"
            class="flex flex-wrap items-center gap-2.5 rounded-field border border-base-300 px-3 py-2"
          >
            <span class="font-semibold">{{ entry.aftersale_no }}</span>
            <StatusTag
              :label="aftersaleStatusText(entry.status)"
              :tone="AFTERSALE_STATUS_TONES[entry.status]"
            />
            <span class="muted text-sm">{{ entry.goods_name }}</span>
            <span v-if="entry.spec_text" class="muted text-sm">{{ entry.spec_text }}</span>
            <span v-if="entry.result" class="muted text-sm">
              {{ aftersaleResultText(entry.result) }}
            </span>
            <span v-if="entry.refund_amount != null" class="ml-auto font-semibold text-error">
              退款 ¥{{ formatMoney(entry.refund_amount) }}
            </span>
          </RouterLink>
        </div>
      </div>

      <div v-if="cancellable || receivable || finished" class="panel flex flex-wrap items-center gap-3">
        <template v-if="receivable">
          <template v-if="confirmingReceipt">
            <span class="muted min-w-[160px] flex-1">
              确认已收到货？确认后交易完成，在售商品会按明细扣减库存。
            </span>
            <button
              class="btn btn-primary btn-sm"
              data-testid="order-confirm-receipt"
              :disabled="receiving"
              @click="doConfirmReceipt"
            >
              {{ receiving ? '提交中…' : '确认收货' }}
            </button>
            <button class="btn btn-ghost btn-sm" :disabled="receiving" @click="confirmingReceipt = false">
              再想想
            </button>
          </template>
          <template v-else>
            <span class="muted min-w-[160px] flex-1">收到货后请确认，交易完成由你确认收货推进。</span>
            <button class="btn btn-primary btn-sm" @click="askReceipt">确认收货</button>
          </template>
        </template>

        <template v-else-if="cancellable">
          <template v-if="confirmingCancel">
            <span class="muted min-w-[160px] flex-1">
              {{ paid ? '确认取消这笔订单？已支付金额将全额原路退回。' : '确认取消这笔订单吗？取消后不可恢复。' }}
            </span>
            <button
              class="btn btn-error btn-sm"
              data-testid="order-cancel"
              :disabled="cancelling"
              @click="doCancel"
            >
              {{ cancelling ? '取消中…' : '确认取消' }}
            </button>
            <button class="btn btn-ghost btn-sm" :disabled="cancelling" @click="confirmingCancel = false">
              再想想
            </button>
          </template>
          <template v-else>
            <span class="muted min-w-[160px] flex-1">发货前可以取消，已发货后请联系卖家。</span>
            <button class="btn btn-outline btn-sm" @click="askCancel">取消订单</button>
          </template>
        </template>

        <span v-else-if="finished" class="muted">
          {{ order.status === 'COMPLETED' ? '这笔订单已交易完成。' : '这笔订单已取消，不能再操作。' }}
        </span>
      </div>
    </template>

    <FormModal :open="addressDialogOpen" title="补/改收货地址" @close="closeAddressDialog">
      <p v-if="addresses.loading && !addresses.loaded" class="muted py-3 text-sm">
        地址加载中…
      </p>
      <div v-else-if="addresses.errorText" class="space-y-2 py-2">
        <p class="text-sm text-error">{{ addresses.errorText }}</p>
        <div class="modal-action">
          <button class="btn btn-ghost btn-sm" @click="closeAddressDialog">关闭</button>
          <button class="btn btn-outline btn-sm" @click="retryAddressDialog">重试</button>
        </div>
      </div>
      <div v-else-if="!addresses.items.length" class="space-y-3 py-2">
        <p class="muted text-sm">
          地址簿里还没有收货地址。先去地址管理新建一条，再回来补到这张订单上。
        </p>
        <div class="modal-action">
          <button class="btn btn-ghost btn-sm" @click="closeAddressDialog">关闭</button>
          <RouterLink
            to="/addresses"
            class="btn btn-primary btn-sm"
            data-testid="order-address-manage"
          >
            去地址管理
          </RouterLink>
        </div>
      </div>
      <template v-else>
        <p class="muted mb-2 text-xs">
          只能从地址簿里已有地址选一条；要新建或修改地址，请去
          <RouterLink to="/addresses" class="link">地址管理</RouterLink>。
        </p>
        <div class="max-h-[320px] space-y-2 overflow-y-auto pr-0.5">
          <label
            v-for="item in addresses.items"
            :key="item.id"
            class="flex cursor-pointer items-start gap-2.5 rounded-field border border-base-300 px-3 py-2"
          >
            <input
              v-model="selectedAddressId"
              type="radio"
              name="order-address"
              class="radio radio-sm mt-0.5"
              :value="item.id"
              data-testid="order-address-option"
            />
            <span class="min-w-0 flex-1">
              <span class="flex flex-wrap items-center gap-2">
                <span class="font-semibold">{{ item.receiver_name }}</span>
                <span class="muted text-sm">{{ item.receiver_phone }}</span>
                <StatusTag v-if="item.is_default" label="默认" tone="info" />
              </span>
              <span class="mt-0.5 block text-sm">{{ item.detail_address }}</span>
            </span>
          </label>
        </div>
        <p
          v-if="addressError"
          class="mt-2 text-sm text-error"
          data-testid="order-address-error"
        >
          {{ addressError }}
        </p>
        <div class="modal-action">
          <button
            class="btn btn-ghost btn-sm"
            :disabled="savingAddress"
            @click="closeAddressDialog"
          >
            取消
          </button>
          <button
            class="btn btn-primary btn-sm"
            data-testid="order-address-confirm"
            :disabled="savingAddress || !selectedAddressId"
            @click="submitAddressChange"
          >
            {{ savingAddress ? '保存中…' : '确认修改' }}
          </button>
        </div>
      </template>
    </FormModal>
  </div>
</template>
