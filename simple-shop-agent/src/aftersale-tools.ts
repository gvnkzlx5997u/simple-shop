import type { AgentTool } from "@earendil-works/pi-agent-core";
import { obj, oneOf, str } from "@earendil-works/pi-schema";

import type { ShopToolsClient } from "./shop-tools.client.js";
import { POLICY_TOPICS, STORE_POLICY, type PolicyTopic } from "./store-policy.js";

const orderNo = str({
  description:
    "订单号，形如 SO20261217000001；必须来自顾客问题或历史对话里明确出现的订单号，不能自行编造或猜测。",
  minLength: 4,
  maxLength: 32,
});

const orderParams = obj({ order_no: orderNo });
const aftersaleParams = obj({ order_no: orderNo });

const policyParams = obj({
  topic: oneOf(POLICY_TOPICS, {
    description:
      "政策主题：aftersale=售后/退换货/退款，shipping=发货与运费，invoice=发票，order=下单/支付/取消/超时。",
  }),
});

/**
 * 商家智能体的售后只读工具：订单状态与物流、售后单列表与退款进度、店铺政策。
 *
 * <p>chat 请求没有买家身份，这三件工具都只做只读查询：订单与售后只按顾客给出的订单号查，
 * 后端只放行平台智能体订单（source=AGENT）；政策来自本地成文配置，不查库、不编造。
 */
export function createAftersaleTools(shop: ShopToolsClient): AgentTool<object>[] {
  const orderTool: AgentTool<typeof orderParams> = {
    name: "get_order_info",
    label: "查询订单",
    description:
      "按订单号读取当前订单的状态、金额（分）、下单与支付时间、承运商、物流单号、物流备注及明细快照（每行带 feed 的 product_id，可据此读取该商品的专属售后政策）。顾客问题或历史对话没有明确订单号时不要调用，先请顾客提供订单号。",
    parameters: orderParams,
    execute: async (_toolCallId, params, signal) => {
      const data = await shop.getOrder(params.order_no, signal);
      return {
        content: [{ type: "text", text: JSON.stringify(data) }],
        details: { order_no: data.order_no },
      };
    },
  };

  const aftersaleTool: AgentTool<typeof aftersaleParams> = {
    name: "get_aftersale_info",
    label: "查询售后记录",
    description:
      "按订单号读取该订单的全部售后单（一单可多条，按订单项申请）：售后单号、状态、处理结果、退款金额（分）、退款时间、申请时间；每张单带 item_index（从 1 起，对应订单明细顺序）、product_id 与商品名/规格快照。没有售后时返回空列表。",
    parameters: aftersaleParams,
    execute: async (_toolCallId, params, signal) => {
      const data = await shop.getAftersale(params.order_no, signal);
      return {
        content: [{ type: "text", text: JSON.stringify(data) }],
        details: { order_no: data.order_no, count: data.aftersales.length },
      };
    },
  };

  const policyTool: AgentTool<typeof policyParams> = {
    name: "get_store_policy",
    label: "读取店铺政策",
    description:
      "读取本店成文政策：aftersale 售后/退换货/退款，shipping 发货与运费，invoice 发票，order 下单/支付/取消/超时。回答店铺通用退换货条件、运费、发票、取消规则前必须先调用；具体商品另有 aftersale_policy 时以商品说明为准，政策未写到的不要承诺。",
    parameters: policyParams,
    execute: async (_toolCallId, params) => {
      const topic = params.topic as PolicyTopic;
      return {
        content: [{ type: "text", text: STORE_POLICY[topic] }],
        details: { topic },
      };
    },
  };

  return [orderTool, aftersaleTool, policyTool];
}
