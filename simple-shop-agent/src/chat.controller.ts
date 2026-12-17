import { Body, Controller, HttpCode, Post, UseGuards } from "@nestjs/common";

import { parseChatRequest } from "./chat-request.js";
import { InternalTokenGuard } from "./internal-token.guard.js";
import { MerchantAgentService, type MerchantChatResponse } from "./merchant-agent.service.js";

/** Spring 网关专用的内部聊天入口；没有公网路由，也不转发浏览器请求。 */
@Controller("internal")
export class ChatController {
  constructor(private readonly agent: MerchantAgentService) {}

  @Post("chat")
  @HttpCode(200)
  @UseGuards(InternalTokenGuard)
  async chat(@Body() body: unknown): Promise<MerchantChatResponse> {
    return this.agent.chat(parseChatRequest(body));
  }
}
