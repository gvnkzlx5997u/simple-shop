import "reflect-metadata";

import { Logger } from "@nestjs/common";
import { NestFactory } from "@nestjs/core";

import { AppModule } from "./app.module.js";
import { loadAgentConfig } from "./config.js";

async function bootstrap(): Promise<void> {
  const config = loadAgentConfig(process.env);
  const app = await NestFactory.create(AppModule, {
    logger: ["error", "warn", "log"],
  });
  app.enableShutdownHooks();
  await app.listen(config.port, "0.0.0.0");
  Logger.log(
    `simple-shop merchant agent listening on :${config.port} (model=${config.modelId})`,
    "Bootstrap",
  );
}

bootstrap().catch((error: unknown) => {
  const message = error instanceof Error ? error.message : String(error);
  console.error(`[Bootstrap] failed: ${message}`);
  process.exitCode = 1;
});
