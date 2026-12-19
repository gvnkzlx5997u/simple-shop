<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { fetchGoodsDetail } from '../api/buyer'
import { addFavorite, fetchFavoriteStatus, removeFavorite } from '../api/favorite'
import { ApiError } from '../api/http'
import { ApiCode } from '../api/types'
import type { GoodsDetail, GoodsSkuData } from '../api/types'
import EmptyState from '../components/common/EmptyState.vue'
import DescriptionBlocks from '../components/goods/DescriptionBlocks.vue'
import GoodsGallery from '../components/goods/GoodsGallery.vue'
import SkuSelector from '../components/goods/SkuSelector.vue'
import { useAuthStore } from '../stores/auth'
import { useCartStore } from '../stores/cart'
import { describeError } from '../utils/errorText'
import { formatMoney } from '../utils/format'
import { buildSkuAxes, defaultSelection, resolveSku } from '../utils/sku'
import type { SkuSelection } from '../utils/sku'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const cart = useCartStore()

const goods = ref<GoodsDetail | null>(null)
const activeImage = ref('')
const loading = ref(false)
const errorText = ref('')
/** 已下架与不存在都是正常结果，给空态而不是错误提示。 */
const notFound = ref(false)

const adding = ref(false)
const notice = ref('')
/** 提示后面跟的跳转入口：加购给「去购物车」、收藏给「去我的收藏」，取消类操作不给。 */
const noticeTarget = ref<{ to: string; text: string } | null>(null)
/** 加购或收藏失败单独一份，避免和「详情加载失败」互相覆盖。 */
const actionError = ref('')

/** 收藏态：按选中变体查，切规格要重新问；没登录就不问。 */
const favorited = ref(false)
const favoriteBusy = ref(false)

const goodsId = computed(() => String(route.params.id ?? ''))
const allImages = computed(() => {
  if (!goods.value) return []
  // 防御：images 理论上不会为 null，但少一个兜底就多一种白屏可能。
  const list = (goods.value.images ?? []).map((i) => i.url)
  if (goods.value.main_image_url && !list.includes(goods.value.main_image_url)) {
    list.unshift(goods.value.main_image_url)
  }
  return list
})

/** 当前选中的规格组合；旧商品（单变体无规格）恒为空对象。 */
const selection = ref<SkuSelection>({})
const skus = computed(() => goods.value?.skus ?? [])
/** 命中的变体：价格、库存、主图、加购与收藏都以它为准。 */
const selectedSku = computed(() => resolveSku(skus.value, selection.value))
/** 只有一个变体或没有任何规格时不显示选择器——旧商品不该出现一个空的选择框。 */
const showSelector = computed(
  () => skus.value.length > 1 && buildSkuAxes(skus.value).length > 0,
)
const priceMinMax = computed(() => {
  const g = goods.value
  if (!g) return ''
  const min = formatMoney(g.price_min)
  return g.price_min === g.price_max ? `¥${min}` : `¥${min} ~ ¥${formatMoney(g.price_max)}`
})
/** 未选中变体时显示款的区间价，选中后切成该变体的价格。 */
const priceText = computed(() => {
  const sku = selectedSku.value
  return sku ? `¥${formatMoney(sku.price)}` : priceMinMax.value
})
/**
 * 库存按变体算，不是款的合计。
 *
 * 款上的 `stock` 是全部变体之和；买家选了「黑/500ml」却看到「库存 11」，
 * 数字是同款别的变体的，看着对、用起来错。
 * 组合没命中时不给数字——显示款的合计会让人以为这个组合还有货。
 */
const stockValue = computed(() => selectedSku.value?.stock ?? 0)
const skuUnavailable = computed(() => !!selectedSku.value && !selectedSku.value.purchasable)
/** 组合不存在（矩阵有缺口时才会出现）：说清楚是「这组规格没有」，不是「缺货」。 */
const comboMissing = computed(
  () => !selectedSku.value && skus.value.length > 0 && Object.keys(selection.value).length > 0,
)
/** 加购与收藏都以选中变体的可售性为准。 */
const canAddToCart = computed(() => selectedSku.value?.purchasable === true && goods.value?.status === 'ON_SALE')
/**
 * 「已选」文案。
 *
 * 组合没命中时仍按选中的值拼出来：这行突然消失会让买家以为自己点丢了，
 * 而实际是这组规格不提供。
 */
const selectedSpecText = computed(() => {
  if (selectedSku.value?.spec_text) return selectedSku.value.spec_text
  return Object.values(selection.value).join(' / ')
})
const addLabel = computed(() => {
  if (adding.value) return '加入中…'
  if (!selectedSku.value) return '该组合不可售'
  return selectedSku.value.purchasable ? '加入购物车' : '该规格缺货'
})

const attrEntries = computed(() => Object.entries(goods.value?.attributes ?? {}))

function imageFor(sku: GoodsSkuData | null): string {
  return sku?.image_url || goods.value?.main_image_url || allImages.value[0] || ''
}

async function load() {
  loading.value = true
  errorText.value = ''
  notFound.value = false
  try {
    goods.value = await fetchGoodsDetail(goodsId.value)
    selection.value = defaultSelection(goods.value.skus ?? [])
  } catch (err) {
    goods.value = null
    // 买家只在售商品可见;下架后详情返回 404 + 20011，不是故障。
    notFound.value =
      err instanceof ApiError && (err.code === ApiCode.GOODS_NOT_FOUND || err.httpStatus === 404)
    if (!notFound.value) {
      errorText.value = describeError(err)
    }
  } finally {
    loading.value = false
  }
}

/**
 * 查收藏状态。失败就当没收藏——这只影响按钮文案，不该让整页报错。
 * 未登录不问，避免必定的 401 打日志。
 */
async function loadFavoriteStatus(): Promise<void> {
  if (!auth.isLoggedIn) return
  const skuId = selectedSku.value?.id
  if (!skuId) {
    favorited.value = false
    return
  }
  try {
    const data = await fetchFavoriteStatus(skuId)
    // 连着点几下规格时，前一个请求可能后到；不是当前变体的结果直接丢掉。
    if (selectedSku.value?.id !== skuId) return
    favorited.value = data.favorited
  } catch {
    favorited.value = false
  }
}

async function onToggleFavorite(): Promise<void> {
  if (!auth.isLoggedIn) {
    router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  const skuId = selectedSku.value?.id
  if (!skuId || favoriteBusy.value) return
  // 连点保护：收藏接口本身幂等，但按钮连点会让文案在「已收藏/未收藏」之间跳。
  favoriteBusy.value = true
  notice.value = ''
  noticeTarget.value = null
  actionError.value = ''
  try {
    if (favorited.value) {
      await removeFavorite(skuId)
      favorited.value = false
      notice.value = '已取消收藏'
    } else {
      await addFavorite(skuId)
      favorited.value = true
      notice.value = '已加入收藏'
      noticeTarget.value = { to: '/favorites', text: '去我的收藏' }
    }
  } catch (err) {
    actionError.value = describeError(err)
  } finally {
    favoriteBusy.value = false
  }
}

async function onAddToCart() {
  if (!auth.isLoggedIn) {
    // 未登录不拦在详情页，跳登录后回原页。
    router.push({ name: 'login', query: { redirect: route.fullPath } })
    return
  }
  const skuId = selectedSku.value?.id
  if (!skuId) return
  adding.value = true
  notice.value = ''
  noticeTarget.value = null
  actionError.value = ''
  try {
    const result = await cart.add(skuId)
    // 后端加购幂等，重复点不会产生第二行，这里只是把结果说清楚。
    notice.value = result === 'existed' ? '这个规格已经在购物车里了' : '已加入购物车'
    noticeTarget.value = { to: '/cart', text: '去购物车' }
  } catch (err) {
    actionError.value = describeError(err)
  } finally {
    adding.value = false
  }
}

onMounted(load)

/**
 * 换变体就换图、换收藏态。主图回落到款主图，避免变体没配图时图区空着。
 */
watch(selectedSku, (sku) => {
  activeImage.value = imageFor(sku)
  favorited.value = false
  void loadFavoriteStatus()
})

/**
 * 同一组件内从 /goods/A 跳到 /goods/B 时 Vue 会复用组件，onMounted 不再触发。
 * 不监听参数的话页面会继续显示上一个商品的名称与价格——数据看着对，其实不是这件商品。
 */
watch(goodsId, () => {
  favorited.value = false
  selection.value = {}
  notice.value = ''
  noticeTarget.value = null
  actionError.value = ''
  void load()
})
</script>

<template>
  <div class="mx-auto max-w-[960px] space-y-3 p-4">
    <p v-if="loading" class="muted">加载中…</p>

    <EmptyState
      v-else-if="notFound"
      title="商品已下架或不存在"
      description="该商品可能已被卖家下架，可以看看其他在售商品。"
    >
      <RouterLink class="btn btn-primary btn-sm" to="/goods">返回商品列表</RouterLink>
    </EmptyState>

    <p v-else-if="errorText && !goods" class="text-error">{{ errorText }}</p>

    <template v-else-if="goods">
      <div class="panel grid grid-cols-1 gap-5 min-[720px]:grid-cols-[minmax(0,1fr)_280px]">
        <GoodsGallery
          :images="allImages"
          :active="activeImage"
          :alt="goods.name"
          @update:active="activeImage = $event"
        />

        <div class="summary">
          <h1 class="title mb-2 text-xl">{{ goods.name }}</h1>
          <div class="price mb-2 text-2xl font-semibold text-error" data-testid="goods-price">
            {{ priceText }}
          </div>
          <div class="muted">
            {{ goods.category?.l1_name ?? '未分类' }} / {{ goods.category?.l2_name ?? '' }}
          </div>

          <SkuSelector
            v-if="showSelector"
            v-model="selection"
            :skus="skus"
          />

          <!-- 说清「现在选的是哪个」：默认选中方便，但买家得知道买的是哪一款。 -->
          <div
            v-if="selectedSpecText"
            class="mt-2 text-xs text-base-content/60"
            data-testid="selected-spec"
          >
            {{ showSelector ? '已选：' : '规格：' }}{{ selectedSpecText }}
          </div>

          <div v-if="selectedSku" class="muted mt-1" data-testid="goods-stock">
            {{ stockValue > 0 ? `库存 ${stockValue}` : '该规格缺货' }}
          </div>

          <p v-if="skuUnavailable" class="mt-2 text-warning">该规格暂时缺货，换个规格看看</p>
          <p v-else-if="comboMissing" class="mt-2 text-warning">该规格组合暂不提供，换个组合看看</p>

          <div class="mt-4 flex gap-2">
            <button
              class="btn btn-primary flex-1"
              :disabled="adding || !canAddToCart"
              data-testid="add-to-cart"
              @click="onAddToCart"
            >
              {{ addLabel }}
            </button>
            <!-- 不可售的规格不让「收藏」，但已经收藏的必须能取消，否则只能去收藏列表里删。 -->
            <button
              class="btn btn-outline"
              :disabled="favoriteBusy || (!favorited && !selectedSku?.purchasable)"
              data-testid="toggle-favorite"
              @click="onToggleFavorite"
            >
              {{ favorited ? '已收藏' : '收藏' }}
            </button>
          </div>

          <p v-if="notice" class="notice mt-3 text-success" data-testid="notice">
            {{ notice }}
            <RouterLink v-if="noticeTarget" class="link link-primary" :to="noticeTarget.to">
              {{ noticeTarget.text }}
            </RouterLink>
          </p>
          <p v-if="actionError" class="mt-3 text-error">{{ actionError }}</p>
        </div>
      </div>

      <div v-if="attrEntries.length" class="panel">
        <h2 class="mb-3 text-base">商品属性</h2>
        <dl class="grid grid-cols-[auto_minmax(0,1fr)] gap-x-4 gap-y-2 text-sm">
          <template v-for="[key, value] in attrEntries" :key="key">
            <dt class="text-base-content/60">{{ key }}</dt>
            <dd>{{ value }}</dd>
          </template>
        </dl>
      </div>

      <div v-if="goods.customization_description" class="panel" data-testid="goods-customization">
        <h2 class="mb-3 text-base">定制说明</h2>
        <p class="m-0 whitespace-pre-line break-words text-sm">{{ goods.customization_description }}</p>
      </div>

      <div v-if="goods.aftersale_policy" class="panel" data-testid="goods-aftersale-policy">
        <h2 class="mb-3 text-base">售后政策</h2>
        <p class="m-0 whitespace-pre-line break-words text-sm">{{ goods.aftersale_policy }}</p>
      </div>

      <div class="panel">
        <h2 class="mb-3 text-base">商品描述</h2>
        <DescriptionBlocks v-if="goods.description?.length" :blocks="goods.description" />
        <p v-else class="muted">暂无描述</p>
      </div>
    </template>
  </div>
</template>
