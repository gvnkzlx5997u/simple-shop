#!/usr/bin/env node
/**
 * 把 ACP 联调库里发布出来的商品数据导出成**幂等 SQL 快照**（阶段五 v2.0.X）。
 *
 * 为什么只导这几张表：feed 与 Cart/Checkout 要用的商品数据全在「类别 → 款 → 变体 → 图/描述块/库存」
 * 这条链上；账号、会话、订单、幂等记录都是仓库或运行期自己会建的，带进快照只会让导入更难。
 *
 * 为什么导出而不是手写 SQL：快照要能还原真实发布逻辑产出的 `search_text`、`spec_text`、
 * `description_text` 与库存行；手写 SQL 很容易漏掉某个投影列，测试就变成「假数据下的假通过」。
 *
 * 用法（口令走 E2E_DB_PASSWORD 或 DB_PASSWORD，其余连库参数与 scripts/db.js 一致）：
 *   node scripts/dump-acp-fixtures.js --db=simple_shop_acp
 *   node scripts/dump-acp-fixtures.js --db=simple_shop_acp --out=simple-shop-acp-fixtures.sql
 *
 * 导出的语句用 `ON DUPLICATE KEY UPDATE`，重复导入只把数据恢复成初始状态，不会主键冲突。
 */
const fs = require('node:fs');
const path = require('node:path');

const db = require('./db');

/** 按外键顺序排列：先父表后子表，导入时不用关外键检查。 */
const TABLES = [
  'simpleshop_category_l1',
  'simpleshop_category_l2',
  'simpleshop_goods_spu',
  'simpleshop_goods_sku',
  'simpleshop_goods_image',
  'simpleshop_goods_content_block',
  'simpleshop_goods_stock',
];

function parseArgs(argv) {
  const options = {
    db: 'simple_shop_acp',
    out: path.join(__dirname, '..', 'simple-shop-acp-fixtures.sql'),
  };
  for (const arg of argv) {
    if (arg.startsWith('--db=')) options.db = arg.slice('--db='.length);
    else if (arg.startsWith('--out=')) options.out = arg.slice('--out='.length);
    else throw new Error(`未知参数：${arg}（支持 --db= 与 --out=）`);
  }
  return options;
}

/** SQL 字符串字面量：单引号、反斜杠与控制字符都必须转义，否则中文与换行会写坏快照。 */
function quote(text) {
  return `'${text
    .replace(/\\/g, '\\\\')
    .replace(/'/g, "\\'")
    .replace(/\0/g, '\\0')
    .replace(/\n/g, '\\n')
    .replace(/\r/g, '\\r')
    .replace(/\x1a/g, '\\Z')}'`;
}

function literal(value) {
  if (value === null || value === undefined) return 'NULL';
  if (typeof value === 'number' || typeof value === 'bigint') return String(value);
  if (Buffer.isBuffer(value)) return `X'${value.toString('hex')}'`;
  if (value instanceof Date) return quote(value.toISOString().slice(0, 23).replace('T', ' '));
  if (typeof value === 'object') return quote(JSON.stringify(value));
  return quote(String(value));
}

async function generatedColumns(table, overrides) {
  const rows = await db.rows(
    `select column_name as name from information_schema.columns
      where table_schema = database() and table_name = ? and extra like '%GENERATED%'`,
    [table],
    overrides,
  );
  return new Set(rows.map((row) => row.name));
}

async function dumpTable(table, overrides) {
  const rows = await db.rows(`select * from \`${table}\``, [], overrides);
  if (rows.length === 0) {
    return `-- ${table}：空\n`;
  }
  const generated = await generatedColumns(table, overrides);
  const columns = Object.keys(rows[0]).filter((column) => !generated.has(column));
  const primary = (await db.rows(
    `select column_name as name from information_schema.columns
      where table_schema = database() and table_name = ? and column_key = 'PRI'`,
    [table],
    overrides,
  )).map((row) => row.name);
  const updatable = columns.filter((column) => !primary.includes(column));

  const columnList = columns.map((column) => `\`${column}\``).join(', ');
  const values = rows
    .map((row) => `  (${columns.map((column) => literal(row[column])).join(', ')})`)
    .join(',\n');
  const update = updatable.length === 0
    ? primary.map((column) => `\`${column}\` = \`${column}\``).join(', ')
    : updatable.map((column) => `\`${column}\` = VALUES(\`${column}\`)`).join(', ');

  return (
    `-- ${table}：${rows.length} 行\n` +
    `INSERT INTO \`${table}\` (${columnList}) VALUES\n${values}\n` +
    `ON DUPLICATE KEY UPDATE ${update};\n`
  );
}

async function main() {
  const options = parseArgs(process.argv.slice(2));
  const overrides = { database: options.db };

  const probe = await db.probe(overrides);
  if (!probe.ok) {
    throw new Error(`连不上 ${probe.target}：${probe.reason}`);
  }

  const parts = [
    '-- ACP 接口测试库快照（阶段五 v2.0.X）',
    '--',
    `-- 来源库：${options.db}（由卖家接口发布商品后导出，非手写）`,
    '-- 覆盖：2 个一级 / 2 个二级类别、20 款商品（含三变体保温杯、两变体耳机、单变体帆布袋、',
    '--       已手动下架款、18 件三变体翻页商品）、变体图与描述图、按变体库存。',
    '-- 预期：在售变体 60 行；其中 1 个变体库存为 0，1 款已下架不在 feed 里。',
    '--',
    '-- 用法（必须先由后端 Flyway 建好表结构，或导入到已有的 v2.0.x 库）：',
    '--   mysqlsh --sql --uri root:****@localhost:3306/simple_shop_acp < simple-shop-acp-fixtures.sql',
    '--   图片需与 MEDIA_DIR 配套：把 simple-shop-test-e2e/acp-media 作为 MEDIA_DIR 启动后端。',
    '--',
    '-- 幂等：重复导入只把数据恢复成初始状态，不报主键冲突。',
    '-- 导入时 mysqlsh 会报若干 Warnings: N：那是 MySQL 8.0.20+ 对 ON DUPLICATE KEY UPDATE 里',
    '-- VALUES() 的弃用提示，不影响执行（沿用 VALUES() 是为了兼容 8.0.16+，别名语法要 8.0.19+）。',
    '',
    'SET NAMES utf8mb4;',
    "SET time_zone = '+00:00';",
    '',
  ];

  for (const table of TABLES) {
    parts.push(await dumpTable(table, overrides));
  }

  fs.writeFileSync(options.out, parts.join('\n'), 'utf8');
  const bytes = fs.statSync(options.out).size;
  process.stdout.write(
    `[acp] 已导出 ${TABLES.length} 张表 → ${options.out}（${(bytes / 1024).toFixed(1)} KB）\n`,
  );
}

main()
  .then(() => db.close())
  .catch(async (error) => {
    await db.close();
    process.stderr.write(`[acp] 导出失败：${error.message}\n`);
    process.exitCode = 1;
  });
