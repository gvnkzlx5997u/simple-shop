import { createHash, timingSafeEqual } from "node:crypto";

import {
  CanActivate,
  ExecutionContext,
  Inject,
  Injectable,
  UnauthorizedException,
} from "@nestjs/common";

import { AGENT_CONFIG, type AgentConfig } from "./config.js";

/** 只给 Spring 网关调用：校验独立服务间 token，不使用平台的 AGENT API key。 */
@Injectable()
export class InternalTokenGuard implements CanActivate {
  private readonly expectedDigest: Buffer;

  constructor(@Inject(AGENT_CONFIG) config: AgentConfig) {
    this.expectedDigest = createHash("sha256").update(config.internalToken).digest();
  }

  canActivate(context: ExecutionContext): boolean {
    const request = context.switchToHttp().getRequest<{
      headers?: Record<string, string | string[] | undefined>;
    }>();
    const raw = request.headers?.["x-agent-internal-token"];
    const supplied = Array.isArray(raw) ? raw[0] : raw;
    if (typeof supplied !== "string" || supplied.length === 0) {
      throw new UnauthorizedException();
    }
    const actualDigest = createHash("sha256").update(supplied).digest();
    if (!timingSafeEqual(this.expectedDigest, actualDigest)) {
      throw new UnauthorizedException();
    }
    return true;
  }
}
