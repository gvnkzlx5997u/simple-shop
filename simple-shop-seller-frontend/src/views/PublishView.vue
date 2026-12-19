<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { onBeforeRouteLeave, useRouter } from 'vue-router'
import type { RouteLocationNormalized } from 'vue-router'

import type { GoodsPublishRequest } from '../api/types'
import AppIcon from '../components/common/AppIcon.vue'
import ConfirmDialog from '../components/common/ConfirmDialog.vue'
import CategoryCascadeSelect from '../components/goods/CategoryCascadeSelect.vue'
import DescriptionBlockEditor from '../components/goods/DescriptionBlockEditor.vue'
import ImageFilePicker from '../components/goods/ImageFilePicker.vue'
import SkuMatrixEditor from '../components/goods/SkuMatrixEditor.vue'
import { emptyRow } from '../components/goods/skuMatrix'
import type { SkuDraftRow } from '../components/goods/skuMatrix'
import { countDescriptionText, createTextLine } from '../components/goods/descriptionEditor'
import type { DescriptionEditorLine, PickedImage } from '../components/goods/descriptionEditor'
import { usePublishFlow } from '../composables/usePublishFlow'
import { M10 } from '../constants/messages'
import { useToast } from '../composables/useToast'
import {
  ATTRIBUTE_KEY_MAX_CHARS,
  ATTRIBUTE_VALUE_MAX_CHARS,
  CUSTOM_TEXT_MAX_CHARS,
  DESCRIPTION_TOTAL_MAX_CHARS,
  GOODS_NAME_MAX_CHARS,
  MAX_ATTRIBUTES,
  MAX_SKUS_PER_GOODS,
  validateAttributes,
  validateCustomText,
  validatePublishForm,
  validateSkuRows,
} from '../validation/goods'
import { countChars, hasAngleBracket } from '../validation/shared'

const router = useRouter()
const toast = useToast()
const { submitting, phase, uploadedCount, uploadTotal, attemptFailed, run } = usePublishFlow()

const name = ref('')
const categoryL1 = ref<string | null>(null)
const categoryL2 = ref<string | null>(null)
const mainImages = ref<PickedImage[]>([])
const galleryImages = ref<PickedImage[]>([])
const editorLines = ref<DescriptionEditorLine[]>([createTextLine()])
/** 变体行：没有任何规格维度时就是一行「默认规格」。 */
const skuRows = ref<SkuDraftRow[]>([emptyRow()])
/** 款级属性（材质、保温时长……）：描述这款的共性，不分变体。 */
const attributeRows = ref<{ key: string; value: string }[]>([])
/** 定制描述与售后政策：卖家自配的口径文本，可空，各自最多 500 字。 */
const customizationDescription = ref('')
const aftersalePolicy = ref('')
/** 规格与变体的编辑放在弹窗里，不占发布页主表单。 */
const skuModalOpen = ref(false)

const errors = ref<{ name?: string; category?: string }>({})
/** 变体行的校验错误，单独放一份，避免和款级字段互相覆盖。 */
const skuError = ref('')
/** 属性行的校验错误，同上。 */
const attrError = ref('')
const confirmOpen = ref(false)

/** 校验通过后暂存的发布基干,确认弹窗后使用。 */
const pendingPayload = ref<GoodsPublishRequest | null>(null)

// ---- 离开保护：脏表单且未发布成功时拦截，防误丢内容 ----

const published = ref(false)
const leaveConfirmOpen = ref(false)
let leaveTarget: RouteLocationNormalized | null = null
let allowLeave = false

const isDirty = computed(
  () =>
    name.value.trim() !== '' ||
    categoryL1.value !== null ||
    mainImages.value.length > 0 ||
    galleryImages.value.length > 0 ||
    editorLines.value.some((line) => line.kind === 'media' || line.content.trim() !== '') ||
    skuRows.value.some(
      (row) => row.specs.length > 0 || row.price.trim() !== '' || row.sku_code.trim() !== '',
    ) ||
    attributeRows.value.some((row) => row.key.trim() !== '' || row.value.trim() !== '') ||
    customizationDescription.value.trim() !== '' ||
    aftersalePolicy.value.trim() !== '',
)

onBeforeRouteLeave((to) => {
  if (published.value || !isDirty.value || allowLeave) {
    return true
  }
  leaveTarget = to
  leaveConfirmOpen.value = true
  return false
})

function confirmLeave(): void {
  leaveConfirmOpen.value = false
  allowLeave = true
  if (leaveTarget) {
    void router.push(leaveTarget).finally(() => {
      allowLeave = false
    })
  }
}

function onBeforeUnload(event: BeforeUnloadEvent): void {
  if (isDirty.value && !published.value) {
    event.preventDefault()
  }
}

onMounted(() => window.addEventListener('beforeunload', onBeforeUnload))
onBeforeUnmount(() => window.removeEventListener('beforeunload', onBeforeUnload))

// ---- 表单展示与提交 ----

const nameCharCount = computed(() => countChars(name.value.trim()))
const nameOverLimit = computed(() => nameCharCount.value > GOODS_NAME_MAX_CHARS)
const customCharCount = computed(() => countChars(customizationDescription.value.trim()))
const customOverLimit = computed(() => customCharCount.value > CUSTOM_TEXT_MAX_CHARS)
const policyCharCount = computed(() => countChars(aftersalePolicy.value.trim()))
const policyOverLimit = computed(() => policyCharCount.value > CUSTOM_TEXT_MAX_CHARS)

const progressText = computed(() => {
  if (phase.value === 'uploading') {
    return uploadTotal.value > 0
      ? `上传媒体 ${uploadedCount.value}/${uploadTotal.value}…`
      : '准备中…'
  }
  if (phase.value === 'publishing') {
    return '发布中…'
  }
  return ''
})

const submitLabel = computed(() => {
  if (submitting.value) {
    return progressText.value || '处理中…'
  }
  return attemptFailed.value ? '重试发布' : '发布商品'
})

/** 属性行只增删不重排：顺序就是发布后的展示顺序（后端按数组顺序存）。 */
function addAttribute(): void {
  if (attributeRows.value.length >= MAX_ATTRIBUTES) {
    return
  }
  attributeRows.value = [...attributeRows.value, { key: '', value: '' }]
  attrError.value = ''
}

function removeAttribute(index: number): void {
  attributeRows.value = attributeRows.value.filter((_, i) => i !== index)
  attrError.value = ''
}

function onSubmit(): void {
  const result = validatePublishForm({
    name: name.value,
    categoryL1: categoryL1.value,
    categoryL2: categoryL2.value,
  })
  errors.value = result.errors
  skuError.value = ''
  attrError.value = ''
  if (!result.values) {
    return
  }

  // 变体逐行校验：查到第一个错就停下，让卖家一处一处改，不要一次抛一堆。
  if (skuRows.value.length === 0) {
    skuError.value = '至少需要一个变体'
    return
  }
  if (skuRows.value.length > MAX_SKUS_PER_GOODS) {
    skuError.value = `一款最多 ${MAX_SKUS_PER_GOODS} 个变体`
    return
  }
  const skuResult = validateSkuRows(skuRows.value)
  if (!skuResult.values) {
    const first = skuResult.errors[0]!
    skuError.value = `第 ${first.index + 1} 行：${first.message}`
    return
  }

  // 属性可选；填了就必须成对、不重名，否则后端回 20028 且不指位置。
  const attrResult = validateAttributes(attributeRows.value)
  if (!attrResult.values) {
    attrError.value = attrResult.error ?? '商品属性不合法'
    return
  }

  const customResult = validateCustomText(customizationDescription.value)
  const policyResult = validateCustomText(aftersalePolicy.value)
  if (!customResult.ok || !policyResult.ok) {
    toast.error(M10.customTextInvalid)
    return
  }

  // 描述与图片的快速预检(结构性的最终校验在上传回填 URL 后进行)。
  // 后端要求至少有一个文本块，先在前端拦住，别让卖家点了确认才被打回。
  if (countDescriptionText(editorLines.value) === 0) {
    toast.error(M10.descriptionRequired)
    return
  }
  if (countDescriptionText(editorLines.value) > DESCRIPTION_TOTAL_MAX_CHARS) {
    toast.error(M10.descriptionInvalid)
    return
  }
  if (editorLines.value.some((line) => line.kind === 'text' && hasAngleBracket(line.content))) {
    toast.error(M10.descriptionInvalid)
    return
  }
  if (galleryImages.value.length > 0 && mainImages.value.length === 0) {
    toast.error(M10.mainImageRequired)
    return
  }

  pendingPayload.value = {
    name: result.values.name,
    category_id: result.values.categoryId,
    skus: skuResult.values,
    ...(attrResult.values.length > 0 ? { attributes: attrResult.values } : {}),
    ...(customResult.value !== null ? { customization_description: customResult.value } : {}),
    ...(policyResult.value !== null ? { aftersale_policy: policyResult.value } : {}),
  }
  confirmOpen.value = true
}

async function doPublish(): Promise<void> {
  const payload = pendingPayload.value
  if (!payload) {
    return
  }
  confirmOpen.value = false
  const ok = await run(payload, {
    mainImages: mainImages.value,
    galleryImages: galleryImages.value,
    lines: editorLines.value,
  })
  if (ok) {
    published.value = true
    toast.success(M10.publishSuccess)
    await router.replace({ name: 'goods-list' })
  }
}
</script>

<template>
  <div class="flex flex-col gap-4">
    <header class="flex flex-wrap items-center justify-between gap-3">
      <h1 class="text-lg font-semibold">发布商品</h1>
      <RouterLink to="/" class="btn btn-sm btn-outline">
        <AppIcon name="arrow-left" />
        返回列表
      </RouterLink>
    </header>

    <!-- novalidate：库存 input 的 min=1 会触发浏览器原生气泡，挡住我们自己的中文文案 -->
    <form
      class="panel flex max-w-[720px] flex-col gap-4"
      novalidate
      @submit.prevent="onSubmit"
    >
      <fieldset class="fieldset">
        <legend class="fieldset-legend text-xs">商品名称</legend>
        <input
          id="goods-name"
          v-model="name"
          class="input w-full"
          type="text"
          maxlength="60"
          :disabled="submitting"
        />
        <div class="mt-1 flex items-baseline gap-2">
          <p v-if="errors.name" class="m-0 text-xs text-error">{{ errors.name }}</p>
          <span
            class="ml-auto text-xs tabular-nums"
            :class="nameOverLimit ? 'font-semibold text-error' : 'text-base-content/60'"
          >
            {{ nameCharCount }}/{{ GOODS_NAME_MAX_CHARS }}
          </span>
        </div>
      </fieldset>

      <fieldset class="fieldset">
        <legend class="fieldset-legend text-xs">所属类别</legend>
        <CategoryCascadeSelect
          v-model:l1-id="categoryL1"
          v-model:l2-id="categoryL2"
          :disabled="submitting"
        />
        <p v-if="errors.category" class="mt-1 text-xs text-error">{{ errors.category }}</p>
      </fieldset>

      <fieldset class="fieldset">
        <legend class="fieldset-legend text-xs">规格与变体</legend>
        <div class="flex flex-wrap items-center gap-3">
          <span class="text-sm" data-testid="sku-summary">
            已配置 {{ skuRows.length }} 个变体
          </span>
          <button
            type="button"
            class="btn btn-sm btn-outline"
            :disabled="submitting"
            data-testid="sku-open-modal"
            @click="skuModalOpen = true"
          >
            编辑规格与变体
          </button>
        </div>
        <p class="mt-1 text-xs text-base-content/60">
          在弹窗里定义规格维度并逐行填价格与初始库存。
        </p>
        <p v-if="skuError" class="mt-1 text-xs text-error" data-testid="publish-sku-error">
          {{ skuError }}
        </p>
      </fieldset>

      <fieldset class="fieldset">
        <legend class="fieldset-legend text-xs">商品属性（可选）</legend>
        <div class="flex flex-col gap-2">
          <div
            v-for="(attribute, index) in attributeRows"
            :key="index"
            class="flex flex-wrap items-center gap-2"
            data-testid="attr-row"
          >
            <input
              v-model="attribute.key"
              class="input input-sm w-32"
              type="text"
              placeholder="如 材质"
              :maxlength="ATTRIBUTE_KEY_MAX_CHARS"
              :disabled="submitting"
              data-testid="attr-key"
            />
            <input
              v-model="attribute.value"
              class="input input-sm w-56"
              type="text"
              placeholder="如 316 不锈钢"
              :maxlength="ATTRIBUTE_VALUE_MAX_CHARS"
              :disabled="submitting"
              data-testid="attr-value"
            />
            <button
              type="button"
              class="btn btn-sm btn-ghost text-error"
              :disabled="submitting"
              data-testid="attr-remove"
              @click="removeAttribute(index)"
            >
              删除
            </button>
          </div>
          <button
            type="button"
            class="btn btn-sm btn-outline self-start"
            :disabled="submitting || attributeRows.length >= MAX_ATTRIBUTES"
            data-testid="attr-add"
            @click="addAttribute"
          >
            添加属性
          </button>
        </div>
        <p class="mt-1 text-xs text-base-content/60">
          写材质、保温时长这类整款通用的信息，不填也能发布；最多 {{ MAX_ATTRIBUTES }} 项。
        </p>
        <p v-if="attrError" class="mt-1 text-xs text-error" data-testid="attr-error">{{ attrError }}</p>
      </fieldset>

      <fieldset class="fieldset">
        <legend class="fieldset-legend text-xs">定制描述（可选）</legend>
        <textarea
          v-model="customizationDescription"
          class="textarea w-full"
          rows="3"
          :disabled="submitting"
          placeholder="如：支持杯身刻字，最多 8 个字，需回 Web 端下单定制"
          data-testid="goods-customization-description"
        ></textarea>
        <div class="mt-1 flex items-baseline gap-2">
          <span class="text-xs text-base-content/60">回答“能不能刻字／定制”时的口径，不填则不能编造。</span>
          <span
            class="ml-auto text-xs tabular-nums"
            :class="customOverLimit ? 'font-semibold text-error' : 'text-base-content/60'"
          >
            {{ customCharCount }}/{{ CUSTOM_TEXT_MAX_CHARS }}
          </span>
        </div>
      </fieldset>

      <fieldset class="fieldset">
        <legend class="fieldset-legend text-xs">售后政策（可选）</legend>
        <textarea
          v-model="aftersalePolicy"
          class="textarea w-full"
          rows="3"
          :disabled="submitting"
          placeholder="如：7 天内可申请退换，退换运费线下协商"
          data-testid="goods-aftersale-policy"
        ></textarea>
        <div class="mt-1 flex items-baseline gap-2">
          <span class="text-xs text-base-content/60">回答保修／退换／售后政策时的口径，不填则不能编造。</span>
          <span
            class="ml-auto text-xs tabular-nums"
            :class="policyOverLimit ? 'font-semibold text-error' : 'text-base-content/60'"
          >
            {{ policyCharCount }}/{{ CUSTOM_TEXT_MAX_CHARS }}
          </span>
        </div>
      </fieldset>

      <ImageFilePicker
        v-model="mainImages"
        label="主图"
        :max="1"
        hint="JPG/PNG，≤5MB；可选，但有图集时必须有主图"
        :disabled="submitting"
      />

      <ImageFilePicker
        v-model="galleryImages"
        label="图集"
        :max="8"
        hint="JPG/PNG，≤5MB；最多 8 张"
        :disabled="submitting"
      />

      <fieldset class="fieldset">
        <legend class="fieldset-legend text-xs">商品描述</legend>
        <DescriptionBlockEditor v-model="editorLines" :disabled="submitting" />
      </fieldset>

      <div class="flex justify-end pt-1">
        <button type="submit" class="btn btn-primary" :disabled="submitting">
          {{ submitLabel }}
        </button>
      </div>

      <div v-if="submitting" class="flex flex-col gap-1.5" role="status">
        <progress
          class="progress progress-primary w-full"
          :value="phase === 'uploading' && uploadTotal > 0 ? uploadedCount : undefined"
          :max="uploadTotal || undefined"
        ></progress>
        <p class="m-0 text-xs text-base-content/60">{{ progressText }}</p>
      </div>
    </form>

    <Teleport to="body">
      <div
        v-if="skuModalOpen"
        class="modal modal-open"
        role="dialog"
        aria-modal="true"
        data-testid="sku-modal"
      >
        <!-- 不点遮罩关闭：规格矩阵填到一半误触外侧会丢输入，只认「完成」 -->
        <div class="modal-box max-w-[900px]">
          <h3 class="text-base font-semibold">规格与变体</h3>
          <p class="mt-1 text-xs text-base-content/60">
            左边定义规格维度与值，右边按组合逐行填价格、初始库存与商家编码。
          </p>
          <div class="mt-4 max-h-[65vh] overflow-y-auto pr-1">
            <SkuMatrixEditor v-model="skuRows" :disabled="submitting" :max-skus="MAX_SKUS_PER_GOODS" />
          </div>
          <div class="modal-action">
            <button
              type="button"
              class="btn btn-sm btn-primary"
              :disabled="submitting"
              data-testid="sku-modal-confirm"
              @click="skuModalOpen = false"
            >
              完成
            </button>
          </div>
        </div>
      </div>
    </Teleport>

    <ConfirmDialog
      :open="confirmOpen"
      :message="attemptFailed ? M10.confirmPublishRetry : M10.confirmPublish"
      :confirm-text="attemptFailed ? '确认重试' : '确认发布'"
      :loading="submitting"
      @confirm="doPublish"
      @cancel="confirmOpen = false"
    />

    <ConfirmDialog
      :open="leaveConfirmOpen"
      :message="M10.confirmLeavePublish"
      confirm-text="离开"
      cancel-text="留下"
      danger
      @confirm="confirmLeave"
      @cancel="leaveConfirmOpen = false"
    />
  </div>
</template>