/** 商家智能体服务的配置。所有可调值由环境变量提供，密钥不写进任何仓库文件。 */
export const AGENT_CONFIG = Symbol("AGENT_CONFIG");

export interface AgentConfig {
  port: number;
  internalToken: string;
  backendBaseUrl: string;
  deepseekApiKey: string;
  modelId: string;
  requestTimeoutMs: number;
  toolTimeoutMs: number;
  maxConcurrentChats: number;
}

/** 从环境变量读配置；缺少模型或服务间密钥时启动失败，不能静默退化。 */
export function loadAgentConfig(env: NodeJS.ProcessEnv): AgentConfig {
  const internalToken = required(env, "AGENT_INTERNAL_TOKEN");
  const deepseekApiKey = required(env, "DEEPSEEK_API_KEY");
  const modelId = optional(env, "AGENT_LLM_MODEL") ?? "deepseek-flash";
  const backendBaseUrl = trimTrailingSlash(
    optional(env, "SIMPLE_SHOP_BACKEND_URL") ?? "http://localhost:8080",
  );
  const port = positiveInteger(env, "PORT", 3000, 1, 65_535);
  const requestTimeoutMs = positiveInteger(env, "AGENT_CHAT_TIMEOUT_MS", 8_000, 500, 9_500);
  const toolTimeoutMs = positiveInteger(env, "AGENT_TOOL_TIMEOUT_MS", 2_000, 100, 9_000);
  const maxConcurrentChats = positiveInteger(env, "AGENT_MAX_CONCURRENT_CHATS", 4, 1, 64);
  return {
    port,
    internalToken,
    backendBaseUrl,
    deepseekApiKey,
    modelId,
    requestTimeoutMs,
    toolTimeoutMs,
    maxConcurrentChats,
  };
}

function required(env: NodeJS.ProcessEnv, name: string): string {
  const value = optional(env, name);
  if (value === undefined) {
    throw new Error(`${name} is required`);
  }
  return value;
}

function optional(env: NodeJS.ProcessEnv, name: string): string | undefined {
  const raw = env[name];
  if (raw === undefined) {
    return undefined;
  }
  const value = raw.trim();
  return value.length === 0 ? undefined : value;
}

function positiveInteger(
  env: NodeJS.ProcessEnv,
  name: string,
  fallback: number,
  min: number,
  max: number,
): number {
  const raw = optional(env, name);
  if (raw === undefined) {
    return fallback;
  }
  if (!/^\d+$/.test(raw)) {
    throw new Error(`${name} must be an integer`);
  }
  const value = Number(raw);
  if (!Number.isSafeInteger(value) || value < min || value > max) {
    throw new Error(`${name} must be between ${min} and ${max}`);
  }
  return value;
}

function trimTrailingSlash(url: string): string {
  return url.replace(/\/+$/, "");
}
