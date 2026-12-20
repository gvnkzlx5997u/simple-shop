import { request } from './http'
import type {
  GoodsDetailData,
  GoodsPublishRequest,
  GoodsUpdateRequest,
  GoodsStatus,
  GoodsSummaryData,
  OffShelfReason,
  PageResponse,
} from './types'

const GOODS_PATH = '/seller/goods'

export interface GoodsListQuery {
  status?: GoodsStatus
  /** 只能与 status=OFF_SHELF 组合；带原因却不筛已下架会被后端按参数错误（50002）拒绝。 */
  off_shelf_reason?: OffShelfReason
  category_id?: string
  keyword?: string
  page?: number
  page_size?: number
}

/** 商品列表；按创建时间倒序，支持状态/下架原因/类别/关键字筛选；page 从 1 起。 */
export function listGoods(query: GoodsListQuery = {}): Promise<PageResponse<GoodsSummaryData>> {
  return request<PageResponse<GoodsSummaryData>>({
    method: 'get',
    url: GOODS_PATH,
    params: query,
  })
}

/** 发布商品；返回发布后的商品详情。 */
export function publishGoods(payload: GoodsPublishRequest): Promise<GoodsDetailData> {
  return request<GoodsDetailData>({ method: 'post', url: GOODS_PATH, data: payload })
}

/** 发布后编辑款级字段（名称、类别、描述、属性与定制描述/售后政策）；SKU、价格与库存不变。 */
export function updateGoods(id: string, payload: GoodsUpdateRequest): Promise<GoodsDetailData> {
  return request<GoodsDetailData>({
    method: 'put',
    url: GOODS_PATH + '/' + encodeURIComponent(id),
    data: payload,
  })
}

/** 商品详情；商品不存在返回 20011 + HTTP 404。 */
export function getGoods(id: string): Promise<GoodsDetailData> {
  return request<GoodsDetailData>({ method: 'get', url: GOODS_PATH + '/' + encodeURIComponent(id) })
}

/**
 * 修改某个变体的库存。该变体是 0 时只影响它自己不可售；
 * 全部变体都为 0 才会「库存耗尽」下架整款；库存耗尽 / 已售下架的商品改大于 0 保存即自动上架；
 * 手动下架的商品库存只读（20023）。变体不属于该款返回 20030。
 */
export function updateSkuStock(id: string, skuId: string, stock: number): Promise<GoodsDetailData> {
  return request<GoodsDetailData>({
    method: 'put',
    url:
      GOODS_PATH +
      '/' +
      encodeURIComponent(id) +
      '/skus/' +
      encodeURIComponent(skuId) +
      '/stock',
    data: { stock },
  })
}

/** 改挂类别；所有状态都能改挂。目标必须是二级类别（20002）。 */
export function updateGoodsCategory(id: string, categoryId: string): Promise<GoodsDetailData> {
  return request<GoodsDetailData>({
    method: 'put',
    url: GOODS_PATH + '/' + encodeURIComponent(id) + '/category',
    data: { category_id: categoryId },
  })
}

/**
 * 手动下架。手动下架是终态：没有重新上架接口，库存变为只读、类别仍可改挂。
 * 非在售状态被拒 20019；阶段四起不再校验未完成订单（限制已随需求删减）。
 */
export function takeGoodsOffShelf(id: string): Promise<GoodsDetailData> {
  return request<GoodsDetailData>({
    method: 'post',
    url: GOODS_PATH + '/' + encodeURIComponent(id) + '/off-shelf',
  })
}
