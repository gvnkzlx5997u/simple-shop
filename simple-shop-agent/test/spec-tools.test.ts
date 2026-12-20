import type { AgentTool } from "@earendil-works/pi-agent-core";
import { describe, expect, it, vi } from "vitest";

import { ShopToolsClient, type SkuSpecs } from "../src/shop-tools.client.js";
import { createSpecTools } from "../src/spec-tools.js";

const DETAIL: SkuSpecs = {
  product_id: "SKU-1",
  sku: "CUP-1",
  name: "保温杯",
  category: "水具/保温杯",
  description: "316不锈钢",
  customization_description: "支持杯身刻字，最多 8 个字；需回 Web 端下单。",
  aftersale_policy: "7 天无理由退换，保修 1 年。",
  price_cents: 5990,
  stock: 3,
  purchasable: true,
  specs: { 容量: "500ml" },
  attributes: { 材质: "316不锈钢" },
  variants: [],
};

function fakeShop(): ShopToolsClient {
  return {
    search: vi.fn(async () => [
      {
        product_id: "SKU-1",
        sku: "CUP-1",
        name: "保温杯",
        category: "水具/保温杯",
        customization_description: "支持杯身刻字，最多 8 个字；需回 Web 端下单。",
        aftersale_policy: "7 天无理由退换，保修 1 年。",
        specs: { 容量: "500ml" },
        price_cents: 5990,
        stock: 3,
        purchasable: true,
      },
    ]),
    getSku: vi.fn(async () => DETAIL),
  } as unknown as ShopToolsClient;
}

describe("createSpecTools", () => {
  it("exposes only the two read-only tools and records returned feed ids", async () => {
    const observed = new Set<string>();
    const tools = createSpecTools(fakeShop(), observed) as AgentTool<any>[];
    expect(tools.map((tool) => tool.name)).toEqual(["search_product_specs", "get_sku_specs"]);

    const result = await tools[0]!.execute("call-1", { keyword: "保温杯", limit: 8 }, undefined);
    expect(result.isError).not.toBe(true);
    expect(result.content[0]).toMatchObject({ type: "text" });
    expect(observed).toEqual(new Set(["SKU-1"]));

    await tools[1]!.execute("call-2", { product_id: "SKU-1" }, undefined);
    expect(observed).toEqual(new Set(["SKU-1"]));
  });

  it("passes seller customization and aftersale policy text through the tool result", async () => {
    const tools = createSpecTools(fakeShop(), new Set<string>()) as AgentTool<any>[];
    const result = await tools[1]!.execute("call-1", { product_id: "SKU-1" }, undefined);
    const text = (result.content[0] as { text?: string }).text ?? "{}";
    const payload = JSON.parse(text);

    expect(payload.customization_description).toBe("支持杯身刻字，最多 8 个字；需回 Web 端下单。");
    expect(payload.aftersale_policy).toBe("7 天无理由退换，保修 1 年。");
  });
});
