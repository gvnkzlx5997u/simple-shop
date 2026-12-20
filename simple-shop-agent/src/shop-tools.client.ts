export interface SpecSearchItem {
  product_id: string;
  sku: string | null;
  name: string;
  category: string;
  customization_description: string | null;
  aftersale_policy: string | null;
  specs: Record<string, string>;
  price_cents: number;
  stock: number;
  purchasable: boolean;
}

export interface SpecVariant {
  product_id: string;
  sku: string | null;
  specs: Record<string, string>;
  price_cents: number;
  stock: number;
  purchasable: boolean;
}

export interface SkuSpecs {
  product_id: string;
  sku: string | null;
  name: string;
  category: string;
  description: string;
  customization_description: string | null;
  aftersale_policy: string | null;
  price_cents: number;
  stock: number;
  purchasable: boolean;
  specs: Record<string, string>;
  attributes: Record<string, string>;
  variants: SpecVariant[];
}

export interface OrderItemInfo {
  goods_name: string;
  sku_spec: string | null;
  product_id: string;
  quantity: number;
  unit_price_cents: number;
  subtotal_cents: number;
}

export interface OrderInfo {
  order_no: string;
  status: string;
  status_label: string;
  total_amount_cents: number;
  created_at: string;
  paid_at: string | null;
  carrier: string | null;
  tracking_no: string | null;
  logistics_remark: string | null;
  items: OrderItemInfo[];
}

export interface AftersaleInfo {
  aftersale_no: string;
  status: string;
  status_label: string;
  result: string | null;
  result_label: string | null;
  refund_amount_cents: number | null;
  refunded_at: string | null;
  created_at: string;
  item_index: number | null;
  product_id: string | null;
  goods_name: string | null;
  sku_spec: string | null;
}

export interface AftersaleList {
  order_no: string;
  aftersales: AftersaleInfo[];
}

type FetchLike = (input: URL, init?: RequestInit) => Promise<Response>;

/** Spring 只读工具接口的客户端；不直连 MySQL，也不复用浏览器前端 axios。 */
export class ShopToolsClient {
  private readonly baseUrl: string;
  private readonly internalToken: string;
  private readonly timeoutMs: number;
  private readonly fetchImpl: FetchLike;

  constructor(
    baseUrl: string,
    internalToken: string,
    timeoutMs: number,
    fetchImpl: FetchLike = (input, init) => globalThis.fetch(input, init),
  ) {
    this.baseUrl = baseUrl.replace(/\/+$/, "");
    this.internalToken = internalToken;
    this.timeoutMs = timeoutMs;
    this.fetchImpl = fetchImpl;
  }

  async search(keyword: string | undefined, limit: number, signal?: AbortSignal): Promise<SpecSearchItem[]> {
    const url = new URL(`${this.baseUrl}/api/internal/agent-tools/products/search`);
    if (keyword) {
      url.searchParams.set("keyword", keyword);
    }
    url.searchParams.set("limit", String(limit));
    const data = await this.getJson(
      url,
      signal,
      "product was not found or is no longer on sale",
    );
    if (!Array.isArray(data)) {
      throw new Error("shop tool returned an invalid search response");
    }
    return data as SpecSearchItem[];
  }

  async getSku(productId: string, signal?: AbortSignal): Promise<SkuSpecs> {
    const url = new URL(
      `${this.baseUrl}/api/internal/agent-tools/products/${encodeURIComponent(productId)}`,
    );
    const data = await this.getJson(
      url,
      signal,
      "product was not found or is no longer on sale",
    );
    if (!isRecord(data) || typeof data.product_id !== "string" || !Array.isArray(data.variants)) {
      throw new Error("shop tool returned an invalid product detail response");
    }
    return data as unknown as SkuSpecs;
  }

  async getOrder(orderNo: string, signal?: AbortSignal): Promise<OrderInfo> {
    const url = new URL(
      `${this.baseUrl}/api/internal/agent-tools/orders/${encodeURIComponent(orderNo)}`,
    );
    const data = await this.getJson(url, signal, "order was not found or is not accessible");
    if (!isRecord(data) || typeof data.order_no !== "string" || !Array.isArray(data.items)) {
      throw new Error("shop tool returned an invalid order response");
    }
    return data as unknown as OrderInfo;
  }

  async getAftersale(orderNo: string, signal?: AbortSignal): Promise<AftersaleList> {
    const url = new URL(
      `${this.baseUrl}/api/internal/agent-tools/orders/${encodeURIComponent(orderNo)}/aftersale`,
    );
    const data = await this.getJson(url, signal, "order was not found or is not accessible");
    if (
      !isRecord(data) ||
      typeof data.order_no !== "string" ||
      !Array.isArray(data.aftersales)
    ) {
      throw new Error("shop tool returned an invalid aftersale response");
    }
    return data as unknown as AftersaleList;
  }

  private async getJson(
    url: URL,
    signal: AbortSignal | undefined,
    notFoundMessage: string,
  ): Promise<unknown> {
    const timeout = AbortSignal.timeout(this.timeoutMs);
    const combined = signal ? AbortSignal.any([signal, timeout]) : timeout;
    let response: Response;
    try {
      response = await this.fetchImpl(url, {
        method: "GET",
        headers: {
          accept: "application/json",
          "x-agent-internal-token": this.internalToken,
        },
        signal: combined,
      });
    } catch {
      if (signal?.aborted) {
        throw signal.reason instanceof Error ? signal.reason : new Error("shop tool request aborted");
      }
      throw new Error("shop tool request timed out or the backend is unreachable");
    }
    if (!response.ok) {
      if (response.status === 404) {
        throw new Error(notFoundMessage);
      }
      throw new Error(`shop tool request failed with HTTP ${response.status}`);
    }
    try {
      return await response.json();
    } catch {
      throw new Error("shop tool returned invalid JSON");
    }
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null;
}
