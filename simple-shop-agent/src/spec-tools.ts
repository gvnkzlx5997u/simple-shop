import type { AgentTool } from "@earendil-works/pi-agent-core";
import { int, obj, opt, str } from "@earendil-works/pi-schema";

import type { ShopToolsClient } from "./shop-tools.client.js";

const searchParameters = obj({
  keyword: opt(
    str({
      description:
        "可选的商品关键词，例如“保温杯”“500ml”“316不锈钢”“冷萃玻璃杯”；省略时列出当前在售商品。",
      maxLength: 100,
    }),
  ),
  limit: opt(
    int({
      description: "最多返回多少个候选 SKU，默认 8，最大 20。",
      minimum: 1,
      maximum: 20,
    }),
  ),
});

const skuParameters = obj({
  product_id: str({
    description:
      "feed 中商品的 id（也是平台 context.product_id）；必须是精确的 SKU id，不能自己编造。",
    minLength: 1,
    maxLength: 50,
  }),
});

/**
 * 商家智能体唯一可用的两种工具，作用域固定为只读规格查询。
 *
 * <p>observed 是本次请求内的集合，用于把实际读取过的 feed id 汇总到响应 products；
 * 绝不读取模型自报的 id，也不跨请求缓存。
 */
export function createSpecTools(
  shop: ShopToolsClient,
  observed: Set<string>,
): AgentTool<object>[] {
  const searchTool: AgentTool<typeof searchParameters> = {
    name: "search_product_specs",
    label: "搜索商品规格",
    description:
      "按关键词搜索当前在售商品，返回候选 SKU、规格、价格（分）、库存、是否可购买，以及卖家配置的定制说明与商品售后政策。没有明确 product_id 或需要比较多个商品时先调用本工具；回答定制或专属售后政策前，仍要按候选的 product_id 调用 get_sku_specs 核实。",
    parameters: searchParameters,
    execute: async (_toolCallId, params, signal) => {
      const data = await shop.search(params.keyword, params.limit ?? 8, signal);
      for (const item of data) {
        if (typeof item.product_id === "string") {
          observed.add(item.product_id);
        }
      }
      return {
        content: [{ type: "text", text: JSON.stringify(data) }],
        details: { count: data.length },
      };
    },
  };

  const skuTool: AgentTool<typeof skuParameters> = {
    name: "get_sku_specs",
    label: "读取 SKU 规格",
    description:
      "按精确的 feed SKU id 读取当前商品详情：款名、类别、描述文本、卖家配置的定制说明（customization_description）与商品售后政策（aftersale_policy）、该变体规格、款级属性、当前价格（分）/库存/是否可购买，以及同款全部变体的规格列表。",
    parameters: skuParameters,
    execute: async (_toolCallId, params, signal) => {
      const data = await shop.getSku(params.product_id, signal);
      observed.add(data.product_id);
      return {
        content: [{ type: "text", text: JSON.stringify(data) }],
        details: { product_id: data.product_id },
      };
    },
  };

  return [searchTool, skuTool];
}
