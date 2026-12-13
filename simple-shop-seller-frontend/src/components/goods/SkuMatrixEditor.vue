<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'

import { axesFromRows, applyStash, cartesianRows, mergeRows, pruneAxes, renameInKey, renameRows, specText, valuesKey, withoutValue } from './skuMatrix'
import type { SkuDraftRow, SpecAxisInput } from './skuMatrix'
import { SPEC_KEY_MAX_CHARS, SPEC_VALUE_MAX_CHARS } from '../../validation/goods'
import { countChars } from '../../validation/shared'

/**
 * 规格矩阵编辑器：左边定义维度与值，右边按组合逐行填价格与库存。
 *
 * 只有一层「维度 → 组合」的映射，不嵌套子规格；同款所有变体的规格名必须一致，
 * 由这里的组合展开天然保证，不需要额外提示用户对齐。
 */
const props = withDefaults(
  defineProps<{
    modelValue: SkuDraftRow[]
    disabled?: boolean
    /** 一款最多多少个变体。 */
    maxSkus?: number
    /** 一个规格最多几个值、最多几个维度，来自后端约束。 */
    maxAxes?: number
  }>(),
  { disabled: false, maxSkus: 20, maxAxes: 5 },
)

const emit = defineEmits<{ 'update:modelValue': [rows: SkuDraftRow[]] }>()

const axes = ref<SpecAxisInput[]>(axesFromRows(props.modelValue))
/** 每个维度各自的「待添加值」输入框，按维度下标存。 */
const draftValues = ref<string[]>(axes.value.map(() => ''))
const axisError = ref('')
/**
 * 卖家手动移除的组合（值指纹）。
 *
 * 笛卡尔积会算出「黑 + 800ml」这种实际不存在的组合，只能由卖家按真实库存删掉；
 * 删掉后即使再改维度或加值也不自动回来，否则每次重算都白删。
 */
const excluded = ref<Set<string>>(new Set())
/**
 * 被移除行的最后快照。
 *
 * 行一旦移除，父组件的 modelValue 里就没有它了，恢复时无处取价格库存，
 * 所以移除时先把整行存下来，恢复时按值指纹补回去。
 */
const stash = ref<Map<string, SkuDraftRow>>(new Map())

const rows = computed(() => props.modelValue)
const tooManySkus = computed(() => rows.value.length > props.maxSkus)
/**
 * 可恢复的被移除组合数。
 *
 * 按快照算而不是按当前矩阵算：某个规格值被清掉之后，它对应的组合已经不在
 * 笛卡尔积里了，按矩阵算会变成 0，恢复入口就跟着消失。
 */
const removedCount = computed(() => stash.value.size)

function update(index: number, patch: Partial<SkuDraftRow>): void {
  emit(
    'update:modelValue',
    props.modelValue.map((row, i) => (i === index ? { ...row, ...patch } : row)),
  )
}

/** 维度变化后重算组合；已填过的组合按值序列匹配，价格库存不丢。 */
function rebuild(previous: SkuDraftRow[] = props.modelValue): void {
  axisError.value = ''
  const combos = cartesianRows(axes.value)
  const kept = combos.filter((combo) => !excluded.value.has(valuesKey(combo)))
  if (kept.length > props.maxSkus) {
    axisError.value = `当前组合共 ${kept.length} 个，超过一款最多 ${props.maxSkus} 个变体`
  }
  emit('update:modelValue', mergeRows(previous, combos, excluded.value))
}

/** 移除一个变体：矩阵有缺口时用，删掉的组合不提交。 */
function removeRow(index: number): void {
  const row = rows.value[index]
  if (!row) return
  if (rows.value.length <= 1) {
    axisError.value = '至少需要一个变体'
    return
  }
  axisError.value = ''
  const key = valuesKey(row.specs)
  stash.value = new Map(stash.value).set(key, { ...row })
  const nextExcluded = new Set([...excluded.value, key])
  excluded.value = nextExcluded
  pruneUnusedValues(nextExcluded)
  rebuild()
}

/**
 * 清掉已经没有变体在用的规格值。
 *
 * 例如「黑/500ml」「白/500ml」都移除后，500ml 一个变体都不剩，
 * 再挂在维度上只会让卖家以为还有 500ml 可卖；加新颜色时还会凭空长出一行。
 */
function pruneUnusedValues(currentExcluded: ReadonlySet<string>): void {
  const kept = cartesianRows(axes.value).filter(
    (combo) => !currentExcluded.has(valuesKey(combo)),
  )
  axes.value = pruneAxes(axes.value, kept)
}

/** 恢复被移除的全部组合；已填过的价格库存按值指纹自动带回。 */
function restoreAll(): void {
  const kept = stash.value
  axisError.value = ''
  excluded.value = new Set()
  stash.value = new Map()
  // 被移出行所属的规格值可能已经清理掉了，先按快照补回维度，否则组合凑不出来。
  axes.value = axes.value.map((axis) => {
    const missing: string[] = []
    for (const row of kept.values()) {
      const spec = row.specs.find((item) => item.key === axis.key)
      if (spec && !axis.values.includes(spec.value) && !missing.includes(spec.value)) {
        missing.push(spec.value)
      }
    }
    return missing.length ? { ...axis, values: [...axis.values, ...missing] } : axis
  })
  draftValues.value = axes.value.map(() => '')
  const combos = cartesianRows(axes.value)
  emit('update:modelValue', applyStash(mergeRows(props.modelValue, combos), kept))
}

function addAxis(): void {
  if (axes.value.length >= props.maxAxes) {
    axisError.value = `最多只能设 ${props.maxAxes} 个规格`
    return
  }
  axes.value = [...axes.value, { key: '', values: [] }]
  draftValues.value = [...draftValues.value, '']
  rebuild()
}

function removeAxis(index: number): void {
  axes.value = axes.value.filter((_, i) => i !== index)
  draftValues.value = draftValues.value.filter((_, i) => i !== index)
  // 整个维度都删了，等于重新定义矩阵，之前的移除记录不再适用。
  excluded.value = new Set()
  stash.value = new Map()
  rebuild()
}

function addValue(index: number): void {
  const raw = (draftValues.value[index] ?? '').trim()
  if (!raw) return
  // 超长值后端整批拒绝（20029）且不说是哪一条，这里先挡住并说清上限。
  if (countChars(raw) > SPEC_VALUE_MAX_CHARS) {
    axisError.value = `规格值最长 ${SPEC_VALUE_MAX_CHARS} 字`
    return
  }
  const axis = axes.value[index]
  if (!axis) return
  if (axis.values.includes(raw)) {
    draftValues.value[index] = ''
    return
  }
  axes.value = axes.value.map((item, i) =>
    i === index ? { ...item, values: [...item.values, raw] } : item,
  )
  // 用户主动加这个值，说明想用它：之前因它被删的组合不再排除，否则加了也不长行。
  excluded.value = withoutValue(excluded.value, raw)
  draftValues.value[index] = ''
  rebuild()
}

function removeValue(index: number, value: string): void {
  if (isEditing(index, value)) cancelEdit()
  axes.value = axes.value.map((item, i) =>
    i === index ? { ...item, values: item.values.filter((v) => v !== value) } : item,
  )
  // 值都删了，含它的组合指纹不再有意义；不清掉的话，加回同名值会一行都长不出来。
  excluded.value = withoutValue(excluded.value, value)
  rebuild()
}

/** 规格名改名前的旧值，用于同步快照里的规格名。 */
const axisKeyBefore = ref('')

/**
 * 规格名改名后，快照里的规格名跟着改。
 *
 * 恢复时要按规格名把值放回对应维度，快照留着旧名就对不上了。
 */
function onAxisKeyChanged(index: number): void {
  const oldKey = axisKeyBefore.value
  const newKey = axes.value[index]?.key ?? ''
  if (oldKey && oldKey !== newKey) {
    stash.value = new Map(
      [...stash.value].map(([key, row]) => [
        key,
        {
          ...row,
          specs: row.specs.map((spec) => (spec.key === oldKey ? { ...spec, key: newKey } : spec)),
        },
      ]),
    )
  }
  rebuild()
}

/** 正在编辑的值：规格值标签点一下就地改名，不用删掉重加。 */
const editing = ref<{ axis: number; value: string } | null>(null)
const editingText = ref('')

function isEditing(axisIndex: number, value: string): boolean {
  return editing.value?.axis === axisIndex && editing.value.value === value
}

function startEdit(axisIndex: number, value: string): void {
  if (props.disabled) return
  editing.value = { axis: axisIndex, value }
  editingText.value = value
  // 等输入框渲染出来再聚焦全选：挂载瞬间值还没绑上，那时 select() 会作用在空串上。
  void nextTick(() => {
    editInput.value?.focus()
    editInput.value?.select()
  })
}

function cancelEdit(): void {
  editing.value = null
  editingText.value = ''
}

const editInput = ref<HTMLInputElement | null>(null)

/** 输入框出现即纳入引用，聚焦与全选在 nextTick 里做。 */
function focusEdit(el: unknown): void {
  editInput.value = el instanceof HTMLInputElement ? el : null
}

function commitEdit(): void {
  const target = editing.value
  if (!target) return
  const axis = axes.value[target.axis]
  const raw = editingText.value.trim()
  if (!axis || raw === '' || raw === target.value) {
    cancelEdit()
    return
  }
  if (countChars(raw) > SPEC_VALUE_MAX_CHARS) {
    axisError.value = `规格值最长 ${SPEC_VALUE_MAX_CHARS} 字`
    cancelEdit()
    return
  }
  if (axis.values.includes(raw)) {
    axisError.value = `规格值「${raw}」已经有了`
    cancelEdit()
    return
  }
  renameValue(target.axis, target.value, raw)
  cancelEdit()
}

/**
 * 重命名一个规格值，已填的价格库存跟着搬到新名字下。
 *
 * 单纯改 axes 会重算组合，指纹一变旧行就找不到了；所以要先把已有行里的旧值
 * 换成新值再重算，`mergeRows` 才能按新指纹把价格带过来。
 */
function renameValue(axisIndex: number, oldValue: string, newValue: string): void {
  axes.value = axes.value.map((item, i) =>
    i === axisIndex
      ? { ...item, values: item.values.map((v) => (v === oldValue ? newValue : v)) }
      : item,
  )
  // 排除记录与快照的键里含旧值，不同步改名的话，改名后被移除的组合会自己冒回来。
  excluded.value = new Set([...excluded.value].map((key) => renameInKey(key, oldValue, newValue)))
  stash.value = new Map(
    [...stash.value].map(([key, row]) => [
      renameInKey(key, oldValue, newValue),
      renameRows([row], oldValue, newValue)[0]!,
    ]),
  )
  rebuild(renameRows(props.modelValue, oldValue, newValue))
}
</script>

<template>
  <div class="flex flex-col gap-3">
    <div class="flex flex-wrap items-center justify-between gap-2">
      <p class="m-0 text-xs text-base-content/60">
        同一款的不同颜色、容量要拆成不同规格；规格名 ≤ 20 字、规格值 ≤ 30 字；规格值点一下可以改名；不填规格时这款只有一个变体。
      </p>
      <button
        type="button"
        class="btn btn-sm btn-outline"
        :disabled="disabled"
        data-testid="sku-add-axis"
        @click="addAxis"
      >
        添加规格
      </button>
    </div>

    <div
      v-for="(axis, index) in axes"
      :key="index"
      class="flex flex-wrap items-start gap-2 rounded-box bg-base-200 p-2"
      data-testid="sku-axis"
    >
      <label class="form-control">
        <span class="label-text text-xs">规格名</span>
        <input
          class="input input-sm w-28"
          :value="axis.key"
          placeholder="如 颜色"
          :maxlength="SPEC_KEY_MAX_CHARS"
          :disabled="disabled"
          data-testid="sku-axis-key"
          @focus="axisKeyBefore = axes[index]?.key ?? ''"
          @input="axes[index]!.key = ($event.target as HTMLInputElement).value"
          @change="onAxisKeyChanged(index)"
        />
      </label>

      <div class="flex min-w-[240px] flex-1 flex-wrap items-center gap-1">
        <span
          v-for="(value, valueIndex) in axis.values"
          :key="valueIndex"
          class="badge badge-lg gap-1"
          data-testid="sku-axis-value"
        >
          <input
            v-if="isEditing(index, value)"
            :ref="focusEdit"
            v-model="editingText"
            class="input input-xs w-24"
            :maxlength="SPEC_VALUE_MAX_CHARS"
            :disabled="disabled"
            data-testid="sku-axis-value-edit"
            @keydown.enter.prevent="commitEdit"
            @keydown.esc.prevent="cancelEdit"
            @blur="commitEdit"
          />
          <span
            v-else
            class="cursor-text rounded px-0.5 hover:bg-base-content/15"
            :title="`点击修改「${value}」`"
            data-testid="sku-axis-value-text"
            @click="startEdit(index, value)"
          >
            {{ value }}
          </span>
          <button
            type="button"
            class="text-base-content/60 hover:text-error"
            :disabled="disabled"
            :aria-label="`删除 ${value}`"
            @mousedown.prevent
            @click="removeValue(index, value)"
          >
            ×
          </button>
        </span>
        <div class="flex items-center gap-1">
          <input
            :value="draftValues[index]"
            class="input input-sm w-32"
            placeholder="如 黑"
            :maxlength="SPEC_VALUE_MAX_CHARS"
            :disabled="disabled"
            data-testid="sku-axis-value-input"
            @input="draftValues[index] = ($event.target as HTMLInputElement).value"
            @keydown.enter.prevent="addValue(index)"
          />
          <button
            type="button"
            class="btn btn-sm btn-outline"
            :disabled="disabled || !(draftValues[index] ?? '').trim()"
            data-testid="sku-axis-value-add"
            @click="addValue(index)"
          >
            添加
          </button>
        </div>
      </div>

      <button
        type="button"
        class="btn btn-sm btn-ghost text-error"
        :disabled="disabled"
        @click="removeAxis(index)"
      >
        删除规格
      </button>
    </div>

    <p v-if="axisError" class="m-0 text-xs text-error" data-testid="sku-axis-error">{{ axisError }}</p>

    <div class="overflow-x-auto">
      <table class="table table-sm">
        <thead>
          <tr>
            <th class="text-left">规格</th>
            <th class="text-left">价格（元）</th>
            <th class="text-left">初始库存</th>
            <th class="text-left">商家编码（可选）</th>
            <th class="text-right">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(row, index) in rows" :key="index" data-testid="sku-row">
            <td class="whitespace-nowrap text-sm">
              {{ row.specs.length ? specText(row.specs) : '默认规格' }}
            </td>
            <td>
              <input
                class="input input-sm w-28"
                inputmode="decimal"
                placeholder="0.00"
                :value="row.price"
                :disabled="disabled"
                data-testid="sku-row-price"
                @input="update(index, { price: ($event.target as HTMLInputElement).value })"
              />
            </td>
            <td>
              <input
                class="input input-sm w-20"
                type="number"
                min="1"
                step="1"
                :value="row.stock"
                :disabled="disabled"
                data-testid="sku-row-stock"
                @input="
                  update(index, {
                    stock: ($event.target as HTMLInputElement).value === ''
                      ? ''
                      : Number(($event.target as HTMLInputElement).value),
                  })
                "
              />
            </td>
            <td>
              <input
                class="input input-sm w-36"
                placeholder="可空"
                maxlength="64"
                :value="row.sku_code"
                :disabled="disabled"
                data-testid="sku-row-code"
                @input="update(index, { sku_code: ($event.target as HTMLInputElement).value })"
              />
            </td>
            <td class="text-right">
              <button
                type="button"
                class="btn btn-sm btn-ghost text-error"
                :disabled="disabled || rows.length <= 1"
                data-testid="sku-row-remove"
                @click="removeRow(index)"
              >
                移除
              </button>
            </td>
          </tr>
          <tr v-if="rows.length === 0">
            <td colspan="5" class="text-center text-sm text-error">
              已移除全部组合，至少需要一个变体
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <div v-if="removedCount > 0" class="flex items-center gap-2" data-testid="sku-removed-hint">
      <span class="text-xs text-base-content/60">已移除 {{ removedCount }} 个组合，不会生成变体</span>
      <button
        type="button"
        class="btn btn-xs btn-ghost"
        :disabled="disabled"
        data-testid="sku-restore-all"
        @click="restoreAll"
      >
        恢复全部
      </button>
    </div>

    <p class="m-0 text-xs text-base-content/60" data-testid="sku-count">
      共 {{ rows.length }} 个变体{{ tooManySkus ? `，超过上限 ${maxSkus}` : '' }}
    </p>
    <p v-if="tooManySkus" class="m-0 text-xs text-error">
      一款最多 {{ maxSkus }} 个变体，请减少规格值或删掉一个规格。
    </p>
  </div>
</template>
