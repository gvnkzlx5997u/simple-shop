import { request } from '@playwright/test';

import { API_URL } from './helpers/config';

/**
 * 跑之前先确认环境，错了立刻停。
 *
 * <p>为什么需要这道闸门：套件的造数助手固定用 {@code ALIPAY} 渠道付款
 * （`helpers/api.ts` 的 `shippedOrderViaApi`，默认后端是 Mock 恒成功）。
 * 如果后端带着支付宝沙箱配置启动，`ALIPAY` 会返回 PENDING、订单停在待支付，
 * 于是售后、联调、订单生命周期几个 spec 会同时红，报出来的却是 `60002 order ... is not paid`
 * ——看起来像业务回归，实际是环境问题。这类误判排查一次半小时，不如在这里拦下。
 *
 * <p>探测方式不依赖日志：`/api/payments/alipay/notify` 只在 `ALIPAY_ENABLED=true` 时注册，
 * 纯 Mock 模式下是 404，沙箱模式下是 200 + 纯文本 `failure`。
 */
export default async function globalSetup(): Promise<void> {
  const ctx = await request.newContext({ baseURL: API_URL, timeout: 5_000 });
  try {
    let health;
    try {
      health = await ctx.get('/api/public/health');
    } catch {
      throw new Error(
        `后端不可达：${API_URL}\n` +
          '先把后端起起来（连 E2E 独立库），再跑用例。见 README 第一节。',
      );
    }
    if (!health.ok()) {
      throw new Error(`后端健康检查失败：${API_URL}/api/public/health 返回 ${health.status()}`);
    }

    const probe = await ctx.post('/api/payments/alipay/notify', {
      form: { test: '1' },
      failOnStatusCode: false,
    });
    const body = (await probe.text()).trim();

    if (probe.status() === 200 && body === 'failure') {
      throw new Error(
        [
          '后端处于「支付宝沙箱」模式，E2E 必须在纯 Mock 模式下跑。',
          '',
          '判据：POST /api/payments/alipay/notify 返回 200 + 纯文本 failure（纯 Mock 下应为 404）。',
          '后果：造数助手用 ALIPAY 渠道付款会拿到 PENDING，订单停在待支付，',
          '      于是出现 60002 order ... is not paid、支付页等不到 ?paid 之类的假失败。',
          '',
          '处理（PowerShell）：',
          "  Get-ChildItem Env: | Where-Object Name -like 'ALIPAY_*' | Remove-Item",
          '  $env:ALIPAY_ENABLED = "false"     # 显式关掉更保险',
          '然后重启后端。启动日志应为：payment gateways in order: [MockPaymentGateway]',
          '',
          '提示：沙箱联调与 E2E 回归要用两个独立的后端进程，别在同一个窗口里来回切。',
        ].join('\n'),
      );
    }
  } finally {
    await ctx.dispose();
  }
}
