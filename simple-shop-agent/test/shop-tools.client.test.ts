import { describe, expect, it, vi } from "vitest";

import { ShopToolsClient } from "../src/shop-tools.client.js";

describe("ShopToolsClient", () => {
  it("calls the internal read-only endpoint with its service token", async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    const fetchImpl = vi.fn(async (url: URL, init?: RequestInit) => {
      calls.push({ url: url.toString(), init });
      return new Response(
        JSON.stringify([
          {
            product_id: "SKU-1",
            sku: "CUP-1",
            name: "保温杯",
            category: "水具/保温杯",
            specs: { 容量: "500ml" },
            price_cents: 5990,
            stock: 3,
            purchasable: true,
          },
        ]),
        { status: 200, headers: { "content-type": "application/json" } },
      );
    });
    const client = new ShopToolsClient("http://backend:8080/", "secret", 1000, fetchImpl);

    const result = await client.search("保温杯", 3);

    expect(result[0]?.product_id).toBe("SKU-1");
    expect(calls[0]?.url).toBe(
      "http://backend:8080/api/internal/agent-tools/products/search?keyword=%E4%BF%9D%E6%B8%A9%E6%9D%AF&limit=3",
    );
    expect(new Headers(calls[0]?.init?.headers).get("x-agent-internal-token")).toBe("secret");
  });

  it("encodes SKU ids and reports a missing product as a tool error", async () => {
    const fetchImpl = vi.fn(async (url: URL) => {
      expect(url.pathname).toBe("/api/internal/agent-tools/products/SKU%2F1");
      return new Response("", { status: 404 });
    });
    const client = new ShopToolsClient("http://backend:8080", "secret", 1000, fetchImpl);

    await expect(client.getSku("SKU/1")).rejects.toThrow("not found or is no longer on sale");
  });

  it("rejects malformed success payloads", async () => {
    const fetchImpl = vi.fn(async () => new Response(JSON.stringify({}), { status: 200 }));
    const client = new ShopToolsClient("http://backend:8080", "secret", 1000, fetchImpl);

    await expect(client.getSku("SKU-1")).rejects.toThrow("invalid product detail response");
  });
});
