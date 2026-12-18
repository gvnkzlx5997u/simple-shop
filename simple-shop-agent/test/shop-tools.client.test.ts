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

  it("calls the internal order and aftersale endpoints with the service token", async () => {
    const calls: Array<{ url: string; token: string | null }> = [];
    const fetchImpl = vi.fn(async (url: URL, init?: RequestInit) => {
      calls.push({
        url: url.toString(),
        token: new Headers(init?.headers).get("x-agent-internal-token"),
      });
      if (url.pathname.endsWith("/aftersale")) {
        return new Response(
          JSON.stringify({ order_no: "SO20261217000001", aftersales: [] }),
          { status: 200 },
        );
      }
      return new Response(
        JSON.stringify({
          order_no: "SO20261217000001",
          status: "SHIPPED",
          status_label: "已发货",
          total_amount_cents: 8990,
          created_at: "2026-12-17T02:00:00",
          paid_at: "2026-12-17T02:00:00",
          carrier: "顺丰速运",
          tracking_no: "SF123456",
          logistics_remark: null,
          items: [],
        }),
        { status: 200 },
      );
    });
    const client = new ShopToolsClient("http://backend:8080", "secret", 1000, fetchImpl);

    const order = await client.getOrder("SO20261217000001");
    expect(order.status).toBe("SHIPPED");
    expect(order.total_amount_cents).toBe(8990);
    expect(calls[0]?.url).toBe(
      "http://backend:8080/api/internal/agent-tools/orders/SO20261217000001",
    );
    expect(calls[0]?.token).toBe("secret");

    const aftersales = await client.getAftersale("SO20261217000001");
    expect(aftersales.aftersales).toEqual([]);
    expect(calls[1]?.url).toBe(
      "http://backend:8080/api/internal/agent-tools/orders/SO20261217000001/aftersale",
    );
  });

  it("reports inaccessible orders as not found and rejects malformed order payloads", async () => {
    const missing = new ShopToolsClient(
      "http://backend:8080",
      "secret",
      1000,
      async () => new Response("", { status: 404 }),
    );
    await expect(missing.getOrder("SO-1")).rejects.toThrow("not found or is not accessible");
    await expect(missing.getAftersale("SO-1")).rejects.toThrow("not found or is not accessible");

    const malformed = new ShopToolsClient(
      "http://backend:8080",
      "secret",
      1000,
      async () => new Response(JSON.stringify({ order_no: "SO-1" }), { status: 200 }),
    );
    await expect(malformed.getOrder("SO-1")).rejects.toThrow("invalid order response");
    await expect(malformed.getAftersale("SO-1")).rejects.toThrow("invalid aftersale response");
  });
});
