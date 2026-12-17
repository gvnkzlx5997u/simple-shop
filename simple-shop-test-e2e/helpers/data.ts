/**
 * 测试数据工厂。
 *
 * 三条规矩：
 *   1. 所有名字带 RUN_ID 后缀 —— 同一台库上反复跑不会撞名；
 *   2. 不用「清库」做隔离 —— 靠唯一后缀 + 每次跑前重建库（见 scripts/reset-e2e-db.bat）；
 *   3. 时间/金额都用字符串，避免 JS 浮点把价格变成 0.30000000000000004。
 */
import { RUN_ID } from './config';

let seq = 0;
let phoneSeq = 0;

/** 生成本次运行内唯一的名字：prefix-<运行号>-<序号> */
export function uniqueName(prefix: string): string {
  seq += 1;
  return `${prefix}-${RUN_ID}-${seq}`;
}

/**
 * 手机号是买家账号唯一身份锚，不能像早期那样所有夹具共用 13800000000。
 * 由 RUN_ID 做种、再叠加本次运行内的序号，同一次运行内绝不重复。
 */
export function uniquePhone(): string {
  let hash = 2166136261;
  for (const ch of RUN_ID) {
    hash ^= ch.charCodeAt(0);
    hash = Math.imul(hash, 16777619);
  }
  phoneSeq += 1;
  return '166' + String(((hash >>> 0) + phoneSeq) % 100_000_000).padStart(8, '0');
}

/** 一个买家账号（电话 11 位数字，满足"至少 7 位数字"）；注册不再收默认交易地点 */
export function buyerFixture(prefix = 'buyer') {
  const name = uniqueName(prefix);
  return {
    username: name,
    password: 'Buyer@12345',
    phone: uniquePhone(),
  };
}

/** 一条收货地址；名称与地址带序号，便于区分「最新创建的那条」 */
export function addressFixture(index: number) {
  return {
    receiver_name: `收货人${index}`,
    receiver_phone: `1390000000${index % 10}`,
    detail_address: `E2E 省 E2E 市 E2E 路 ${index} 号`,
  };
}

/** 一条售后申请的内容；描述带换行，用于断言「原样保留换行」 */
export function aftersaleFixture(index: number) {
  return {
    title: `E2E 售后标题 ${index}`,
    description: `第一行说明 ${index}\n第二行说明 ${index}`,
  };
}

/** 一个商品（价格用字符串，两位小数） */
export function goodsFixture(name: string, categoryId: string, overrides: Record<string, unknown> = {}) {
  return {
    name,
    price: '99.90',
    stock: 3,
    category_id: categoryId,
    description: [{ type: 'TEXT' as const, text: 'E2E 自动创建的商品描述' }],
    ...overrides,
  };
}
