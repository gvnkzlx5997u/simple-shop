import { ref } from 'vue'

import type { PageResponse } from '../api/types'
import { errorMessage } from '../utils/error'
import { useRequestSequence } from './useRequestSequence'

export interface PagedListOptions {
  /** 初始页码（通常从 URL 恢复）；非法值收敛为 1。 */
  initialPage?: number
}

/**
 * 分页列表的公共状态与加载：items/total/page/loading/error + 请求竞态守卫。
 * 筛选条件与 URL 同步由调用方负责：fetcher 闭包引用调用方的筛选状态，只接收页码。
 * 翻页失败时保留上一页的数据；换筛选/搜索先清空旧行，避免把上一筛选的结果当成当前结果。
 */
export function usePagedList<T>(
  fetcher: (page: number) => Promise<PageResponse<T>>,
  options: PagedListOptions = {},
) {
  const items = ref<T[]>([])
  const total = ref(0)
  const page = ref(normalizePage(options.initialPage))
  const loading = ref(false)
  const error = ref<string | null>(null)
  const seq = useRequestSequence()

  async function load(): Promise<void> {
    const token = seq.begin()
    loading.value = true
    error.value = null
    try {
      const data = await fetcher(page.value)
      if (!seq.isCurrent(token)) {
        return
      }
      items.value = data.items
      total.value = data.total
    } catch (caught) {
      if (!seq.isCurrent(token)) {
        return
      }
      error.value = errorMessage(caught)
    } finally {
      if (seq.isCurrent(token)) {
        loading.value = false
      }
    }
  }

  /**
   * 换筛选/重新搜索：回到第 1 页，并先清空旧行。
   *
   * 不清空的话，请求返回前表格里仍是上一筛选的行：用户会点到不属于当前条件的记录，
   * 自动化断言也会把旧行当成新结果。加载中的「加载中…」行是这里唯一的中间态。
   */
  function reloadFromFirstPage(): void {
    page.value = 1
    items.value = []
    void load()
  }

  return { items, total, page, loading, error, load, reloadFromFirstPage }
}

function normalizePage(raw: number | undefined): number {
  const value = Math.trunc(Number(raw))
  return Number.isFinite(value) && value >= 1 ? value : 1
}