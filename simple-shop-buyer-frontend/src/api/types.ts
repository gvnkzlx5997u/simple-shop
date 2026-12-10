/**
 * 买家端使用的后端契约类型。
 *
 * v1.7.2 起唯一来源是 @simple-shop/api-contract；本文件只保留买家端的历史名字，
 * 让 400+ 处 import 与组件代码不用改名。禁止在这里重新定义 DTO。
 */
export { ApiCode } from '@simple-shop/api-contract'
export type * from '@simple-shop/api-contract'
export type {
  ApiCodeValue,
  PageResponse as PageData,
  CategoryRefData as CategoryRef,
  CategoryNodeData as CategoryNode,
  GoodsImageData as GoodsImage,
  DescriptionBlockData as DescriptionBlock,
  GoodsSummaryData as GoodsSummary,
  GoodsDetailData as GoodsDetail,
  BuyerRegisterRequest as RegisterRequest,
  BuyerLoginRequest as LoginRequest,
  AuthTokenData as LoginData,
  BuyerRefData as OrderBuyerRef,
} from '@simple-shop/api-contract'
