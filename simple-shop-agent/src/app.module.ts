import { Module } from "@nestjs/common";

import { AGENT_CONFIG, loadAgentConfig, type AgentConfig } from "./config.js";
import { ChatController } from "./chat.controller.js";
import { HealthController } from "./health.controller.js";
import { InternalTokenGuard } from "./internal-token.guard.js";
import { MerchantAgentService } from "./merchant-agent.service.js";
import { ShopToolsClient } from "./shop-tools.client.js";

@Module({
  controllers: [ChatController, HealthController],
  providers: [
    { provide: AGENT_CONFIG, useFactory: () => loadAgentConfig(process.env) },
    {
      provide: ShopToolsClient,
      useFactory: (config: AgentConfig) =>
        new ShopToolsClient(config.backendBaseUrl, config.internalToken, config.toolTimeoutMs),
      inject: [AGENT_CONFIG],
    },
    InternalTokenGuard,
    MerchantAgentService,
  ],
})
export class AppModule {}
