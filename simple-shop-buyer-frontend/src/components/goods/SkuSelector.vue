<script setup lang="ts">
import { computed } from 'vue'

import type { GoodsSkuData } from '../../api/types'
import { buildSkuAxes, hasValue } from '../../utils/sku'
import type { SkuSelection } from '../../utils/sku'

/**
 * 规格选择器：一个维度一行，值按发布顺序排列。
 *
 * 只负责「维度 → 值 → 选中组合」，不判断当前该展示哪个变体——
 * 那件事由页面用 `resolveSku` 算，组件不重复一份匹配规则。
 */
const props = defineProps<{
  skus: GoodsSkuData[]
  modelValue: SkuSelection
}>()

const emit = defineEmits<{ 'update:modelValue': [value: SkuSelection] }>()

const axes = computed(() => buildSkuAxes(props.skus))

/**
 * 点哪个值就只改哪个维度。
 *
 * 不去「顺手修正」另一个维度：买家点「800ml」却看到颜色被换成黑色，
 * 会以为页面自己乱跳。组合不存在或没货，由页面把话说清楚，用户自己再选一次。
 */
function pick(key: string, value: string): void {
  if (props.modelValue[key] === value) return
  emit('update:modelValue', { ...props.modelValue, [key]: value })
}

/** 规格矩阵有缺口时，某个值可能在任何变体里都没有：这种才真正点不了。 */
function available(key: string, value: string): boolean {
  return hasValue(props.skus, key, value)
}
</script>

<template>
  <div v-if="axes.length" class="mt-3 space-y-2" data-testid="sku-selector">
    <div v-for="axis in axes" :key="axis.key">
      <div class="mb-1 text-sm text-base-content/60">{{ axis.key }}</div>
      <div class="flex flex-wrap gap-2">
        <button
          v-for="value in axis.values"
          :key="value"
          type="button"
          class="btn btn-sm"
          :class="modelValue[axis.key] === value ? 'btn-primary' : 'btn-outline'"
          :disabled="!available(axis.key, value)"
          :aria-pressed="modelValue[axis.key] === value"
          :data-testid="`sku-option-${axis.key}-${value}`"
          @click="pick(axis.key, value)"
        >
          {{ value }}
        </button>
      </div>
    </div>
  </div>
</template>
