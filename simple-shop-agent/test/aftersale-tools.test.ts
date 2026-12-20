import type { AgentTool } from "@earendil-works/pi-agent-core";
import { describe, expect, it, vi } from "vitest";

import { createAftersaleTools } from "../src/aftersale-tools.js";
import type { ShopToolsClient, AftersaleList, OrderInfo } from "../src/shop-tools.client.js";
import { POLICY_TOPICS, STORE_POLICY } from "../src/store-policy.js";

const ORDER: OrderInfo = {
  order_no: "SO20261217000001",
  status: "SHIPPED",
  status_label: "已发货",
  total_amount_cents: 8990,
  created_at: "2026-12-17T02:00:00",
  paid_at: "2026-12-17T02:00:00",
  carrier: "顺丰速运",
  tracking_no: "SF123456",
  logistics_remark: "加急",
  items: [
    {
      goods_name: "保温杯",
      sku_spec: "雾蓝 / 500ml",
      product_id: "SKU-1",
      quantity: 1,
      unit_price_cents: 6990,
      subtotal_cents: 6990,
    },
  ],
};

const AFTERSALES: AftersaleList = {
  order_no: "SO20261217000001",
  aftersales: [
    {
      aftersale_no: "AS-R-1",
      status: "COMPLETED",
      status_label: "已完成",
      result: "REFUND_ONLY",
      result_label: "仅退款",
      refund_amount_cents: 6990,
      refunded_at: "2026-12-17T04:00:00",
      created_at: "2026-12-17T03:00:00",
      item_index: 1,
      product_id: "SKU-1",
      goods_name: "保温杯",
      sku_spec: "雾蓝 / 500ml",
    },
    {
      aftersale_no: "AS-P-1",
      status: "PENDING",
      status_label: "待处理",
      result: null,
      result_label: null,
      refund_amount_cents: null,
      refunded_at: null,
      created_at: "2026-12-17T05:00:00",
      item_index: 1,
      product_id: "SKU-1",
      goods_name: "保温杯",
      sku_spec: "雾蓝 / 500ml",
    },
  ],
};

function fakeShop() {
  return {
    getOrder: vi.fn(async () => ORDER),
    getAftersale: vi.fn(async () => AFTERSALES),
  } as unknown as ShopToolsClient;
}

function textOf(result: { content: unknown[] }): string {
  const block = result.content[0] as { type: string; text?: string };
  return block.text ?? "";
}

describe("createAftersaleTools", () => {
  it("exposes only the three read-only aftersale tools", () => {
    const tools = createAftersaleTools(fakeShop()) as AgentTool<any>[];

    expect(tools.map((tool) => tool.name)).toEqual([
      "get_order_info",
      "get_aftersale_info",
      "get_store_policy",
    ]);
  });

  it("passes the order number from the question straight to the shop tools", async () => {
    const shop = fakeShop();
    const tools = createAftersaleTools(shop) as AgentTool<any>[];

    const order = (await tools[0]!.execute(
      "call-1",
      { order_no: "SO20261217000001" },
      undefined,
    )) as { content: unknown[] };
    expect(shop.getOrder).toHaveBeenCalledWith("SO20261217000001", undefined);
    expect(JSON.parse(textOf(order)).order_no).toBe("SO20261217000001");

    const aftersale = (await tools[1]!.execute(
      "call-2",
      { order_no: "SO20261217000001" },
      undefined,
    )) as { content: unknown[] };
    expect(shop.getAftersale).toHaveBeenCalledWith("SO20261217000001", undefined);
    expect(JSON.parse(textOf(aftersale)).aftersales).toHaveLength(2);
  });

  it("serves every policy topic from the local store policy without calling the backend", async () => {
    const shop = fakeShop();
    const tools = createAftersaleTools(shop) as AgentTool<any>[];

    for (const topic of POLICY_TOPICS) {
      const result = (await tools[2]!.execute("call-3", { topic }, undefined)) as {
        content: unknown[];
      };
      expect(textOf(result)).toBe(STORE_POLICY[topic]);
      expect(textOf(result).length).toBeGreaterThan(10);
    }
    expect(shop.getOrder).not.toHaveBeenCalled();
    expect(shop.getAftersale).not.toHaveBeenCalled();
  });
});
