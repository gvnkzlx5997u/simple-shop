import { describe, expect, it } from "vitest";

import { loadAgentConfig } from "../src/config.js";

const BASE_ENV: NodeJS.ProcessEnv = {
  DEEPSEEK_API_KEY: "test-deepseek-key",
  AGENT_INTERNAL_TOKEN: "test-internal-token",
};

describe("loadAgentConfig", () => {
  it("loads defaults while keeping secrets only in the returned config", () => {
    const config = loadAgentConfig(BASE_ENV);

    expect(config.port).toBe(3000);
    expect(config.modelId).toBe("deepseek-flash");
    expect(config.backendBaseUrl).toBe("http://localhost:8080");
    expect(config.requestTimeoutMs).toBe(8000);
    expect(config.deepseekApiKey).toBe("test-deepseek-key");
  });

  it("rejects missing model key without printing its value", () => {
    expect(() => loadAgentConfig({ AGENT_INTERNAL_TOKEN: "test-internal-token" })).toThrow(
      "DEEPSEEK_API_KEY is required",
    );
  });

  it("rejects missing internal token", () => {
    expect(() => loadAgentConfig({ DEEPSEEK_API_KEY: "test-deepseek-key" })).toThrow(
      "AGENT_INTERNAL_TOKEN is required",
    );
  });

  it("validates numeric bounds", () => {
    expect(() =>
      loadAgentConfig({ ...BASE_ENV, AGENT_CHAT_TIMEOUT_MS: "9501" }),
    ).toThrow("AGENT_CHAT_TIMEOUT_MS must be between 500 and 9500");
    expect(() => loadAgentConfig({ ...BASE_ENV, PORT: "not-a-number" })).toThrow(
      "PORT must be an integer",
    );
  });
});
