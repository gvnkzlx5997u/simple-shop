export interface SpecSearchItem {
  product_id: string;
  sku: string | null;
  name: string;
  category: string;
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
  price_cents: number;
  stock: number;
  purchasable: boolean;
  specs: Record<string, string>;
  attributes: Record<string, string>;
  variants: SpecVariant[];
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
    const data = await this.getJson(url, signal);
    if (!Array.isArray(data)) {
      throw new Error("shop tool returned an invalid search response");
    }
    return data as SpecSearchItem[];
  }

  async getSku(productId: string, signal?: AbortSignal): Promise<SkuSpecs> {
    const url = new URL(
      `${this.baseUrl}/api/internal/agent-tools/products/${encodeURIComponent(productId)}`,
    );
    const data = await this.getJson(url, signal);
    if (!isRecord(data) || typeof data.product_id !== "string" || !Array.isArray(data.variants)) {
      throw new Error("shop tool returned an invalid product detail response");
    }
    return data as unknown as SkuSpecs;
  }

  private async getJson(url: URL, signal?: AbortSignal): Promise<unknown> {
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
        throw new Error("product was not found or is no longer on sale");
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
