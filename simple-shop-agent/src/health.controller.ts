import { Controller, Get } from "@nestjs/common";

/** 仅容器内部探活。 */
@Controller("internal")
export class HealthController {
  @Get("health")
  health(): { status: "ok" } {
    return { status: "ok" };
  }
}
