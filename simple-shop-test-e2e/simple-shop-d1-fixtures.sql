-- 买家端手工联调夹具（v1.8.0 SKU 结构）
--
-- 用法（注意必须指定 utf8mb4，否则中文报 ERROR 1366）：
--   mysql -uroot -p --default-character-set=utf8mb4 <库名> < simple-shop-d1-fixtures.sql
--
-- 幂等：重复执行只会把数据恢复成初始状态，不会报主键冲突。
-- 覆盖的商品 ID：GD-D1-ON / GD-D1-ON2 / GD-D1-ON3 / GD-D1-OFF / GD-FAV-01..15
-- 每款只有一个默认规格（specs 为空对象、spec_text 为空串），等价于「无规格商品」；
-- 不含买家账号、订单、购物车、收藏——那些由测试脚本自己造并自己清。
--
-- 注意：这是手工联调用的夹具，不被任何测试脚本引用；自动化用例一律走接口造数。

SET time_zone = '+00:00';

-- ---------- 分类 ----------
INSERT INTO simpleshop_category_l1 (id, name, create_at, update_at)
VALUES ('CL1-D1', '数码', '2026-11-11 10:00:00', '2026-11-11 10:00:00')
ON DUPLICATE KEY UPDATE name = VALUES(name);

INSERT INTO simpleshop_category_l2 (id, fk_l1_id, name, create_at, update_at)
VALUES ('CL2-D1', 'CL1-D1', '耳机', '2026-11-11 10:00:00', '2026-11-11 10:00:00')
ON DUPLICATE KEY UPDATE name = VALUES(name);

-- ---------- 4 件固定商品（款） ----------
INSERT INTO simpleshop_goods_spu
  (id, name, fk_category_id, status, off_shelf_reason, off_shelf_at,
   description_text, attributes, search_text, create_at, update_at)
VALUES
  ('GD-D1-ON',  '测试耳机在售',   'CL2-D1', 'ON_SALE',   NULL,     NULL,
   '夹具商品：在售',   JSON_OBJECT(), '测试耳机在售',   '2026-11-11 10:00:00', '2026-11-11 10:00:00'),
  ('GD-D1-ON2', '测试充电线缺货', 'CL2-D1', 'ON_SALE',   NULL,     NULL,
   '夹具商品：在售但缺货', JSON_OBJECT(), '测试充电线缺货', '2026-11-11 10:00:00', '2026-11-11 10:00:00'),
  ('GD-D1-ON3', '测试数据线在售', 'CL2-D1', 'ON_SALE',   NULL,     NULL,
   '夹具商品：在售',   JSON_OBJECT(), '测试数据线在售', '2026-11-11 10:00:00', '2026-11-11 10:00:00'),
  ('GD-D1-OFF', '测试耳机已下架', 'CL2-D1', 'OFF_SHELF', 'MANUAL', '2026-11-11 10:00:00',
   '夹具商品：手动下架', JSON_OBJECT(), '测试耳机已下架', '2026-11-11 10:00:00', '2026-11-11 10:00:00')
ON DUPLICATE KEY UPDATE
  name = VALUES(name),
  status = VALUES(status),
  off_shelf_reason = VALUES(off_shelf_reason),
  off_shelf_at = VALUES(off_shelf_at),
  description_text = VALUES(description_text),
  search_text = VALUES(search_text);

-- ---------- 15 件收藏测试商品（用于收藏列表分页） ----------
INSERT INTO simpleshop_goods_spu
  (id, name, fk_category_id, status, off_shelf_reason, off_shelf_at,
   description_text, attributes, search_text, create_at, update_at)
SELECT CONCAT('GD-FAV-', LPAD(n, 2, '0')),
       CONCAT('收藏测试商品', n),
       'CL2-D1',
       'ON_SALE',
       NULL,
       NULL,
       '夹具商品：收藏分页',
       JSON_OBJECT(),
       CONCAT('收藏测试商品', n),
       '2026-11-11 10:00:00',
       '2026-11-11 10:00:00'
FROM (SELECT 1 n UNION SELECT 2 UNION SELECT 3 UNION SELECT 4 UNION SELECT 5
      UNION SELECT 6 UNION SELECT 7 UNION SELECT 8 UNION SELECT 9 UNION SELECT 10
      UNION SELECT 11 UNION SELECT 12 UNION SELECT 13 UNION SELECT 14 UNION SELECT 15) t
ON DUPLICATE KEY UPDATE
  name = VALUES(name),
  status = VALUES(status),
  search_text = VALUES(search_text);

-- ---------- 每款一个默认变体 ----------
-- 价格挂在变体上；款级价格区间由变体算出，不落库。
INSERT INTO simpleshop_goods_sku
  (id, fk_spu_id, sku_code, price, specs, spec_text, image_url, sort_no, create_at, update_at)
SELECT CONCAT('SKU', g.id),
       g.id,
       NULL,
       g.price,
       JSON_OBJECT(),
       '',
       NULL,
       1,
       '2026-11-11 10:00:00',
       '2026-11-11 10:00:00'
FROM (
  SELECT 'GD-D1-ON' AS id, 199.00 AS price
  UNION ALL SELECT 'GD-D1-ON2', 39.90
  UNION ALL SELECT 'GD-D1-ON3', 15.50
  UNION ALL SELECT 'GD-D1-OFF', 299.00
) g
ON DUPLICATE KEY UPDATE price = VALUES(price);

INSERT INTO simpleshop_goods_sku
  (id, fk_spu_id, sku_code, price, specs, spec_text, image_url, sort_no, create_at, update_at)
SELECT CONCAT('SKU', p.id), p.id, NULL, 10.00 + n, JSON_OBJECT(), '', NULL, 1,
       '2026-11-11 10:00:00', '2026-11-11 10:00:00'
FROM simpleshop_goods_spu p
JOIN (SELECT 1 n UNION SELECT 2 UNION SELECT 3 UNION SELECT 4 UNION SELECT 5
      UNION SELECT 6 UNION SELECT 7 UNION SELECT 8 UNION SELECT 9 UNION SELECT 10
      UNION SELECT 11 UNION SELECT 12 UNION SELECT 13 UNION SELECT 14 UNION SELECT 15) t
  ON p.id = CONCAT('GD-FAV-', LPAD(n, 2, '0'))
ON DUPLICATE KEY UPDATE price = VALUES(price);

-- ---------- 库存 ----------
-- GD-D1-ON2 库存必须为 0：它是「在售但缺货」的唯一用例。
INSERT INTO simpleshop_goods_stock (fk_sku_id, available, update_at)
VALUES
  ('SKUGD-D1-ON',  5, '2026-11-11 10:00:00'),
  ('SKUGD-D1-ON2', 0, '2026-11-11 10:00:00'),
  ('SKUGD-D1-ON3', 3, '2026-11-11 10:00:00'),
  ('SKUGD-D1-OFF', 3, '2026-11-11 10:00:00')
ON DUPLICATE KEY UPDATE available = VALUES(available);

INSERT INTO simpleshop_goods_stock (fk_sku_id, available, update_at)
SELECT s.id, 5, '2026-11-11 10:00:00'
FROM simpleshop_goods_sku s
WHERE s.fk_spu_id LIKE 'GD-FAV-%'
ON DUPLICATE KEY UPDATE available = VALUES(available);

-- ---------- 核对 ----------
SELECT p.id, p.name, s.price, st.available, p.status
FROM simpleshop_goods_spu p
JOIN simpleshop_goods_sku s ON s.fk_spu_id = p.id
JOIN simpleshop_goods_stock st ON st.fk_sku_id = s.id
WHERE p.id LIKE 'GD-%'
ORDER BY p.id;
