<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import { updateGoods } from '../../api/goods'
import { uploadMedia } from '../../api/media'
import type { GoodsDetailData, GoodsUpdateRequest } from '../../api/types'
import { apiCodeMessage, M10 } from '../../constants/messages'
import { useToast } from '../../composables/useToast'
import { errorMessage } from '../../utils/error'
import {
  validateAttributes,
  validateDescriptionBlocks,
  validatePublishForm,
  validateCustomText,
  ATTRIBUTE_KEY_MAX_CHARS,
  ATTRIBUTE_VALUE_MAX_CHARS,
  CUSTOM_TEXT_MAX_CHARS,
  DESCRIPTION_TOTAL_MAX_CHARS,
  MAX_ATTRIBUTES,
} from '../../validation/goods'
import { countChars, hasAngleBracket } from '../../validation/shared'
import CategoryCascadeSelect from './CategoryCascadeSelect.vue'
import DescriptionBlockEditor from './DescriptionBlockEditor.vue'
import {
  countDescriptionText,
  linesFromBlocks,
  pendingMediaLines,
  toDescriptionBlocks,
} from './descriptionEditor'
import type { DescriptionEditorLine } from './descriptionEditor'

/**
 * 商品编辑弹窗：发布后可改的款级字段都在这里——名称、类别、描述、属性与
 * 定制描述／售后政策。SKU、价格与库存不在这个弹窗里（库存仍在详情页逐变体改）。
 */
const props = defineProps<{ open: boolean; goods: GoodsDetailData }>()

const emit = defineEmits<{
  saved: [goods: GoodsDetailData]
  cancel: []
}>()

const toast = useToast()
const saving = ref(false)

const name = ref('')
const categoryL1 = ref<string | null>(null)
const categoryL2 = ref<string | null>(null)
const editorLines = ref<DescriptionEditorLine[]>([])
const attributeRows = ref<{ key: string; value: string }[]>([])
const customizationDescription = ref('')
const aftersalePolicy = ref('')

const nameError = ref('')
const categoryError = ref('')
const attrError = ref('')
const customError = ref('')
const policyError = ref('')
const descError = ref('')

function resetFromGoods(): void {
  const current = props.goods
  name.value = current.name
  categoryL1.value = current.category.l1_id
  categoryL2.value = current.category.l2_id
  editorLines.value = linesFromBlocks(current.description ?? [])
  attributeRows.value = Object.entries(current.attributes ?? {}).map(([key, value]) => ({
    key,
    value,
  }))
  customizationDescription.value = current.customization_description ?? ''
  aftersalePolicy.value = current.aftersale_policy ?? ''
  nameError.value = ''
  categoryError.value = ''
  attrError.value = ''
  customError.value = ''
  policyError.value = ''
  descError.value = ''
}

watch(
  () => props.open,
  (open) => {
    if (open) {
      resetFromGoods()
    }
  },
  { immediate: true },
)

const nameCount = computed(() => countChars(name.value.trim()))
const customCount = computed(() => countChars(customizationDescription.value.trim()))
const policyCount = computed(() => countChars(aftersalePolicy.value.trim()))
const descCount = computed(() => countDescriptionText(editorLines.value))
const descOver = computed(() => descCount.value > DESCRIPTION_TOTAL_MAX_CHARS)
const customOver = computed(() => customCount.value > CUSTOM_TEXT_MAX_CHARS)
const policyOver = computed(() => policyCount.value > CUSTOM_TEXT_MAX_CHARS)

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

function cancel(): void {
  if (!saving.value) {
    emit('cancel')
  }
}

async function save(): Promise<void> {
  if (saving.value) {
    return
  }
  nameError.value = ''
  categoryError.value = ''
  attrError.value = ''
  customError.value = ''
  policyError.value = ''
  descError.value = ''
  const form = validatePublishForm({
    name: name.value,
    categoryL1: categoryL1.value,
    categoryL2: categoryL2.value,
  })
  nameError.value = form.errors.name ?? ''
  categoryError.value = form.errors.category ?? ''
  if (!form.values) {
    return
  }

  const attrResult = validateAttributes(attributeRows.value)
  if (!attrResult.values) {
    attrError.value = attrResult.error ?? '商品属性不合法'
    return
  }
  // 校验提示都写在各自字段下方：弹窗可滚动，顶部全局提示条离得远也不该漏看。
  const customResult = validateCustomText(customizationDescription.value)
  const policyResult = validateCustomText(aftersalePolicy.value)
  if (!customResult.ok) {
    customError.value = M10.customTextInvalid
  }
  if (!policyResult.ok) {
    policyError.value = M10.customTextInvalid
  }
  if (!customResult.ok || !policyResult.ok) {
    return
  }

  if (countDescriptionText(editorLines.value) === 0) {
    descError.value = M10.descriptionRequired
    return
  }
  if (countDescriptionText(editorLines.value) > DESCRIPTION_TOTAL_MAX_CHARS) {
    descError.value = M10.descriptionInvalid
    return
  }
  if (editorLines.value.some((line) => line.kind === 'text' && hasAngleBracket(line.content))) {
    descError.value = M10.descriptionInvalid
    return
  }

  saving.value = true
  try {
    // 新插入的描述媒体先上传并回填 URL；已保存的媒体行自带 URL，不会重复上传。
    for (const line of pendingMediaLines(editorLines.value)) {
      line.url = (await uploadMedia(line.file, 'DESCRIPTION_MEDIA')).url
    }
    const blocks = toDescriptionBlocks(editorLines.value)
    const descCheck = validateDescriptionBlocks(blocks)
    if (!descCheck.ok) {
      descError.value = apiCodeMessage(descCheck.code)
      return
    }
    const payload: GoodsUpdateRequest = {
      name: form.values.name,
      category_id: form.values.categoryId,
      description: blocks,
      attributes: attrResult.values,
      customization_description: customResult.value,
      aftersale_policy: policyResult.value,
    }
    const updated = await updateGoods(props.goods.id, payload)
    toast.success(M10.goodsUpdated)
    emit('saved', updated)
  } catch (caught) {
    toast.error(errorMessage(caught))
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <div
      v-if="open"
      class="modal modal-open"
      role="dialog"
      aria-modal="true"
      data-testid="goods-edit-modal"
    >
      <!-- 不点遮罩关闭：这里改的是一整份表单，误触外侧会直接丢输入，只认「取消 / 保存」 -->
      <div class="modal-box max-w-[760px]">
        <h3 class="text-base font-semibold">编辑商品</h3>
        <p class="mt-1 text-xs text-base-content/60">
          可改名称、类别、描述、属性、定制描述与售后政策；变体、价格与库存不变。
        </p>

        <div class="mt-4 flex max-h-[65vh] flex-col gap-4 overflow-y-auto pr-1">
          <fieldset class="fieldset">
            <legend class="fieldset-legend text-xs">商品名称</legend>
            <input
              v-model="name"
              class="input w-full"
              type="text"
              :disabled="saving"
              data-testid="edit-goods-name"
            />
            <div class="mt-1 flex items-baseline gap-2">
              <p v-if="nameError" class="m-0 text-xs text-error">{{ nameError }}</p>
              <span
                class="ml-auto text-xs tabular-nums"
                :class="nameCount > 50 ? 'font-semibold text-error' : 'text-base-content/60'"
              >
                {{ nameCount }}/50
              </span>
            </div>
          </fieldset>

          <fieldset class="fieldset">
            <legend class="fieldset-legend text-xs">所属类别</legend>
            <CategoryCascadeSelect
              v-model:l1-id="categoryL1"
              v-model:l2-id="categoryL2"
              :disabled="saving"
            />
            <p v-if="categoryError" class="mt-1 text-xs text-error">{{ categoryError }}</p>
          </fieldset>

          <fieldset class="fieldset">
            <legend class="fieldset-legend text-xs">定制描述（可选）</legend>
            <textarea
              v-model="customizationDescription"
              class="textarea w-full"
              rows="3"
              :disabled="saving"
              data-testid="edit-goods-customization"
            ></textarea>
            <div class="mt-1 flex items-baseline gap-2">
              <p
                v-if="customError"
                class="m-0 text-xs text-error"
                data-testid="edit-goods-custom-error"
              >
                {{ customError }}
              </p>
              <span
                class="ml-auto text-xs tabular-nums"
                :class="customOver ? 'font-semibold text-error' : 'text-base-content/60'"
              >
                {{ customCount }}/{{ CUSTOM_TEXT_MAX_CHARS }}
              </span>
            </div>
          </fieldset>

          <fieldset class="fieldset">
            <legend class="fieldset-legend text-xs">售后政策（可选）</legend>
            <textarea
              v-model="aftersalePolicy"
              class="textarea w-full"
              rows="3"
              :disabled="saving"
              data-testid="edit-goods-policy"
            ></textarea>
            <div class="mt-1 flex items-baseline gap-2">
              <p
                v-if="policyError"
                class="m-0 text-xs text-error"
                data-testid="edit-goods-policy-error"
              >
                {{ policyError }}
              </p>
              <span
                class="ml-auto text-xs tabular-nums"
                :class="policyOver ? 'font-semibold text-error' : 'text-base-content/60'"
              >
                {{ policyCount }}/{{ CUSTOM_TEXT_MAX_CHARS }}
              </span>
            </div>
          </fieldset>

          <fieldset class="fieldset">
            <legend class="fieldset-legend text-xs">商品属性（可选）</legend>
            <div class="flex flex-col gap-2">
              <div
                v-for="(attribute, index) in attributeRows"
                :key="index"
                class="flex flex-wrap items-center gap-2"
                data-testid="edit-attr-row"
              >
                <input
                  v-model="attribute.key"
                  class="input input-sm w-32"
                  type="text"
                  placeholder="如 材质"
                  :maxlength="ATTRIBUTE_KEY_MAX_CHARS"
                  :disabled="saving"
                />
                <input
                  v-model="attribute.value"
                  class="input input-sm w-56"
                  type="text"
                  placeholder="如 316 不锈钢"
                  :maxlength="ATTRIBUTE_VALUE_MAX_CHARS"
                  :disabled="saving"
                />
                <button
                  type="button"
                  class="btn btn-sm btn-ghost text-error"
                  :disabled="saving"
                  @click="removeAttribute(index)"
                >
                  删除
                </button>
              </div>
              <button
                type="button"
                class="btn btn-sm btn-outline self-start"
                :disabled="saving || attributeRows.length >= MAX_ATTRIBUTES"
                @click="addAttribute"
              >
                添加属性
              </button>
            </div>
            <p v-if="attrError" class="mt-1 text-xs text-error">{{ attrError }}</p>
          </fieldset>

          <fieldset class="fieldset">
            <legend class="fieldset-legend text-xs">商品描述</legend>
            <DescriptionBlockEditor v-model="editorLines" :disabled="saving" />
            <div class="mt-1 flex items-baseline gap-2">
              <p
                v-if="descError"
                class="m-0 text-xs text-error"
                data-testid="edit-goods-desc-error"
              >
                {{ descError }}
              </p>
              <span
                class="ml-auto text-xs tabular-nums"
                :class="descOver ? 'font-semibold text-error' : 'text-base-content/60'"
              >
                {{ descCount }}/{{ DESCRIPTION_TOTAL_MAX_CHARS }}
              </span>
            </div>
          </fieldset>
        </div>

        <div class="modal-action">
          <button
            type="button"
            class="btn btn-sm btn-outline"
            :disabled="saving"
            data-testid="edit-goods-cancel"
            @click="cancel"
          >
            取消
          </button>
          <button
            type="button"
            class="btn btn-sm btn-primary"
            :disabled="saving"
            data-testid="edit-goods-save"
            @click="save"
          >
            {{ saving ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>
  </Teleport>
</template>
