import { expect, test, type APIRequestContext, type Page } from '@playwright/test';

import {
  call,
  createL1,
  createL2,
  getSellerGoods,
  newApi,
  newBuyer,
  placeOrder,
  publishGoods,
  sellerLogin,
} from '../helpers/api';
import { buyerFixture, uniqueName } from '../helpers/data';
import { BUYER_URL, SELLER_URL } from '../helpers/config';
import {
  buyerAddToCart,
  buyerLoginUi,
  buyerOpenCart,
  buyerSearch,
  confirmDialog,
  editFirstSkuStock,
  openSellerGoods,
  sellerLoginUi,
  sellerSearchGoods,
} from '../helpers/ui';

/**
 * 14 商品 SKU：多规格的发布、浏览、加购下单、库存与检索。
 *
 * v1.8.0 起价格与库存挂在变体上，可下单单位是 SKU：
 *  - 款(SPU)只暴露价格区间与合计数，选中具体规格才有确定价格；
 *  - 某个变体库存 0 只影响该规格，全部为 0 时整款自动下架（库存耗尽），补货自动上架；
 *  - 款级检索列包含变体规格，搜规格值也能命中款。
 *
 * 详情页一律按 URL 直开：买家列表接口没有排序，库里有历史商品时新商品不保证落在第一页。
 */
test.describe('14 商品 SKU', () => {
  let ctx: APIRequestContext;
  let sellerToken: string;
  let l2Id: string;
  /** 界面发布要靠类别名称选下拉，所以名字也留着。 */
  let l1Name: string;
  let l2Name: string;

  /** 两个规格的商品：黑 89/5、白 99/2。 */
  async function publishTwoSpecs(name: string) {
    return publishGoods(ctx, sellerToken, {
      name,
      category_id: l2Id,
      description: [{ type: 'TEXT', text: '两规格商品' }],
      skus: [
        { price: '89.00', stock: 5, specs: [{ key: '颜色', value: '黑' }] },
        { price: '99.00', stock: 2, specs: [{ key: '颜色', value: '白' }] },
      ],
    });
  }

  async function openBuyerDetail(page: Page, spuId: string, name: string) {
    await page.goto(`${BUYER_URL}/goods/${spuId}`);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(name);
  }

  test.beforeAll(async () => {
    ctx = await newApi();
    sellerToken = await sellerLogin(ctx);
    const tag = uniqueName('sku');
    l1Name = `SKU一级-${tag}`;
    l2Name = `SKU二级-${tag}`;
    const l1 = await createL1(ctx, sellerToken, l1Name);
    const l2 = await createL2(ctx, sellerToken, l1.id, l2Name);
    l2Id = l2.id;
  });

  test.afterAll(async () => {
    await ctx.dispose();
  });

  test('SKU-01 发布多规格：款给区间价，变体各带价格与库存', async () => {
    const name = uniqueName('两规格');
    const goods = await publishTwoSpecs(name);

    expect(goods.price_min).toBe(89);
    expect(goods.price_max).toBe(99);
    expect(goods.stock, '款库存是变体之和').toBe(7);
    expect(goods.sku_count).toBe(2);
    expect(goods.skuIds).toHaveLength(2);

    const detail = await getSellerGoods(ctx, sellerToken, goods.id);
    expect(detail.sku_count).toBe(2);
  });

  test('SKU-02 买家详情选规格：价格与库存跟着选中变体变', async ({ page }) => {
    const name = uniqueName('选规格');
    const goods = await publishTwoSpecs(name);
    await openBuyerDetail(page, goods.id, name);

    // 默认落在首个有货变体
    await expect(page.getByTestId('goods-price')).toContainText('¥89.00');
    await expect(page.getByTestId('goods-stock')).toContainText('库存 5');

    await page.getByTestId('sku-option-颜色-白').click();
    await expect(page.getByTestId('goods-price')).toContainText('¥99.00');
    await expect(page.getByTestId('goods-stock')).toContainText('库存 2');
  });

  test('SKU-03 缺货变体：切过去后加购按钮禁用，换回有货规格恢复', async ({ page }) => {
    const name = uniqueName('缺货规格');
    const goods = await publishTwoSpecs(name);
    await editSkuStockViaApi(goods.id, goods.skuIds[1]!, 0);

    await openBuyerDetail(page, goods.id, name);

    await page.getByTestId('sku-option-颜色-白').click();
    await expect(page.getByTestId('goods-stock')).toContainText('该规格缺货');
    await expect(page.getByTestId('add-to-cart')).toBeDisabled();

    await page.getByTestId('sku-option-颜色-黑').click();
    await expect(page.getByTestId('add-to-cart')).toBeEnabled();
  });

  test('SKU-04 同款两个规格加购：购物车分成两行并各自显示规格', async ({ page }) => {
    const name = uniqueName('两行购物车');
    const goods = await publishTwoSpecs(name);
    const buyer = buyerFixture('sku04');
    await newBuyer(ctx, buyer);

    await buyerLoginUi(page, buyer.username, buyer.password);
    await openBuyerDetail(page, goods.id, name);

    await buyerAddToCart(page);
    await page.getByTestId('sku-option-颜色-白').click();
    await buyerAddToCart(page);

    await buyerOpenCart(page);
    const rows = page.getByTestId('cart-row').filter({ hasText: name });
    await expect(rows, '同款不同规格是两行').toHaveCount(2);
    await expect(page.getByTestId('cart-row').filter({ hasText: '黑' })).toHaveCount(1);
    await expect(page.getByTestId('cart-row').filter({ hasText: '白' })).toHaveCount(1);
  });

  test('SKU-05 下单：订单项带规格快照', async () => {
    const name = uniqueName('下单规格');
    const goods = await publishTwoSpecs(name);
    const buyer = buyerFixture('sku05');
    const token = await newBuyer(ctx, buyer);

    const placed = await placeOrder(ctx, token, [{ sku_id: goods.skuIds[1]!, quantity: 1 }]);
    const items = await call(ctx, 'GET', `/api/buyer/orders/${placed.order_id}/items`, undefined, {
      token,
    });
    const rows = (items.body as {
      data: { items: Array<{ spec_text: string; unit_price: number }> };
    }).data.items;
    expect(rows).toHaveLength(1);
    expect(rows[0]!.spec_text).toBe('白');
    expect(rows[0]!.unit_price).toBe(99);
  });

  test('SKU-06 单个变体清零：该规格不可买，款仍在售', async () => {
    const goods = await publishTwoSpecs(uniqueName('清一个'));
    await editSkuStockViaApi(goods.id, goods.skuIds[1]!, 0);

    const detail = await getSellerGoods(ctx, sellerToken, goods.id);
    expect(detail.status).toBe('ON_SALE');
    expect(detail.stock, '只剩黑色的 5 件').toBe(5);

    const publicDetail = await call(ctx, 'GET', `/api/public/goods/${goods.id}`, undefined, {});
    const skus = (
      publicDetail.body as {
        data: { skus: Array<{ spec_text: string; stock: number; purchasable: boolean }> };
      }
    ).data.skus;
    const white = skus.find((sku) => sku.spec_text === '白')!;
    expect(white.stock).toBe(0);
    expect(white.purchasable).toBe(false);
  });

  test('SKU-07 全部变体清零：整款自动下架（库存耗尽），补货自动上架', async ({ page }) => {
    const name = uniqueName('全清零');
    const goods = await publishTwoSpecs(name);
    await editSkuStockViaApi(goods.id, goods.skuIds[0]!, 0);
    await editSkuStockViaApi(goods.id, goods.skuIds[1]!, 0);

    const off = await getSellerGoods(ctx, sellerToken, goods.id);
    expect(off.status).toBe('OFF_SHELF');
    expect(off.off_shelf_reason).toBe('STOCK_ZERO');

    // 补回一个变体即恢复在售；顺便走一遍卖家界面
    await sellerLoginUi(page);
    await sellerSearchGoods(page, name);
    await openSellerGoods(page, name);
    await editFirstSkuStock(page, '3');
    const back = await getSellerGoods(ctx, sellerToken, goods.id);
    expect(back.status).toBe('ON_SALE');
    expect(back.off_shelf_reason).toBeNull();
  });

  test('SKU-08 搜索命中规格值：名称里没有这个词，靠变体规格命中', async ({ page }) => {
    const word = uniqueName('规格词');
    const name = uniqueName('规格检索');
    await publishGoods(ctx, sellerToken, {
      name,
      category_id: l2Id,
      description: [{ type: 'TEXT', text: '检索用商品' }],
      skus: [{ price: '10.00', stock: 2, specs: [{ key: '颜色', value: word }] }],
    });

    await page.goto(`${BUYER_URL}/goods`);
    await buyerSearch(page, word);
    await expect(page.getByTestId('goods-card').filter({ hasText: name })).toHaveCount(1);
  });

  test('SKU-09 单变体商品不显示规格选择器', async ({ page }) => {
    const name = uniqueName('无规格');
    const goods = await publishGoods(ctx, sellerToken, {
      name,
      category_id: l2Id,
      description: [{ type: 'TEXT', text: '没有规格' }],
      skus: [{ price: '59.00', stock: 2 }],
    });

    await openBuyerDetail(page, goods.id, name);
    await expect(page.getByTestId('sku-selector')).toHaveCount(0);
    await expect(page.getByTestId('goods-price')).toContainText('¥59.00');
  });

  /**
   * SKU-10 发布页规格矩阵：删掉一个组合再「恢复全部」，价格不丢、发布变体数正确。
   *
   * 矩阵有缺口（同款没有某个组合）只能手动删；删掉的值若已没人用，会被一起清掉，
   * 恢复时再从快照补回。这三步任何一步错，卖家就会看到「删了还在」或「价格被清空」。
   */
  test('SKU-10 规格矩阵删组合再恢复：价格保留，发布变体数正确', async ({ page }) => {
    const name = uniqueName('矩阵恢复');
    await sellerLoginUi(page);
    await page.goto(`${SELLER_URL}/publish`);
    await page.locator('#goods-name').fill(name);
    await openSkuModal(page);
    await addAxis(page, '颜色', ['黑', '白']);
    await expect(page.getByTestId('sku-row')).toHaveCount(2);

    await page.getByTestId('sku-row-price').first().fill('88.00');
    await page.getByTestId('sku-row-stock').first().fill('3');

    await page.getByTestId('sku-row-remove').nth(1).click();
    await expect(page.getByTestId('sku-row')).toHaveCount(1);
    await expect(page.getByTestId('sku-removed-hint')).toBeVisible();

    await page.getByTestId('sku-restore-all').click();
    await expect(page.getByTestId('sku-row')).toHaveCount(2);
    await expect(page.getByTestId('sku-row-price').first(), '恢复后价格还在').toHaveValue('88.00');

    await page.getByTestId('sku-row-price').nth(1).fill('99.00');
    await page.getByTestId('sku-row-stock').nth(1).fill('2');
    await closeSkuModal(page);
    await submitPublish(page);

    const summary = await findSellerSummary(name);
    expect(summary.sku_count).toBe(2);
    expect(summary.price_min).toBe(88);
    expect(summary.price_max).toBe(99);
  });

  /**
   * SKU-11 规格值改名：已填价格跟着新名字走，发布后规格文本是新值。
   *
   * 组合按「值」记账，改名等于换了键；只改界面不迁移已有行，价格会被清空。
   */
  test('SKU-11 规格值改名：已填价格不丢，发布后用新名字', async ({ page }) => {
    const name = uniqueName('规格改名');
    await sellerLoginUi(page);
    await page.goto(`${SELLER_URL}/publish`);
    await page.locator('#goods-name').fill(name);
    await openSkuModal(page);
    await addAxis(page, '颜色', ['黑', '白']);

    await page.getByTestId('sku-row-price').first().fill('77.00');
    await page.getByTestId('sku-row-stock').first().fill('2');

    await page.getByTestId('sku-axis-value-text').first().click();
    const edit = page.getByTestId('sku-axis-value-edit');
    await edit.fill('黑色');
    await edit.press('Enter');
    await expect(page.getByTestId('sku-axis-value-text').first()).toHaveText('黑色');
    await expect(page.getByTestId('sku-row-price').first(), '改名不该清掉价格').toHaveValue('77.00');

    await page.getByTestId('sku-row-price').nth(1).fill('66.00');
    await page.getByTestId('sku-row-stock').nth(1).fill('1');
    await closeSkuModal(page);
    await submitPublish(page);

    const summary = await findSellerSummary(name);
    const detail = await call<{ skus: Array<{ spec_text: string; price: number }> }>(
      ctx,
      'GET',
      `/api/seller/goods/${summary.id}`,
      undefined,
      { token: sellerToken },
    );
    const skus = detail.body.data.skus;
    expect(new Set(skus.map((sku) => sku.spec_text))).toEqual(new Set(['黑色', '白']));
    expect(skus.find((sku) => sku.spec_text === '黑色')?.price, '改名后价格仍是 77').toBe(77);
  });

  /** SKU-12 款级属性：发布后买家详情能看到，且属性词能搜到款。 */
  test('SKU-12 款级属性：买家详情展示，属性词可检索', async ({ page }) => {
    const word = uniqueName('属性词');
    const name = uniqueName('带属性');
    const goods = await publishGoods(ctx, sellerToken, {
      name,
      category_id: l2Id,
      description: [{ type: 'TEXT', text: '属性用例' }],
      attributes: [
        { key: '材质', value: `${word} 不锈钢` },
        { key: '保温时长', value: '6 小时' },
      ],
      skus: [{ price: '10.00', stock: 2 }],
    });

    await page.goto(`${BUYER_URL}/goods/${goods.id}`);
    await expect(page.getByRole('heading', { name: '商品属性' })).toBeVisible();
    await expect(page.getByText('保温时长')).toBeVisible();
    await expect(page.getByText(`${word} 不锈钢`)).toBeVisible();

    await page.goto(`${BUYER_URL}/goods`);
    await buyerSearch(page, word);
    await expect(page.getByTestId('goods-card').filter({ hasText: name })).toHaveCount(1);
  });

  /**
   * SKU-13 新增的三个 SKU 业务码：规格/属性不合法与变体不属于该款。
   *
   * 这几个码前端不预检时就靠它提示，码值写错会让卖家看到「操作失败」而不是原因。
   */
  test('SKU-13 规格值 31 字 → 20029；属性重名 → 20028；别家的变体 → 20030', async () => {
    const longValue = await call<null>(
      ctx,
      'POST',
      '/api/seller/goods',
      {
        name: uniqueName('超长规格值'),
        category_id: l2Id,
        description: [{ type: 'TEXT', text: '边界用例' }],
        skus: [{ price: 10, stock: 1, specs: [{ key: '颜色', value: 'x'.repeat(31) }] }],
      },
      { token: sellerToken },
    );
    expect(longValue.body.code).toBe(20029);

    const dupAttr = await call<null>(
      ctx,
      'POST',
      '/api/seller/goods',
      {
        name: uniqueName('属性重名'),
        category_id: l2Id,
        description: [{ type: 'TEXT', text: '边界用例' }],
        attributes: [
          { key: '材质', value: '钢' },
          { key: '材质', value: '塑料' },
        ],
        skus: [{ price: 10, stock: 1 }],
      },
      { token: sellerToken },
    );
    expect(dupAttr.body.code).toBe(20028);

    const mine = await publishTwoSpecs(uniqueName('我的款'));
    const other = await publishTwoSpecs(uniqueName('别人款'));
    const foreign = await call<null>(
      ctx,
      'PUT',
      `/api/seller/goods/${mine.id}/skus/${other.skuIds[0]}/stock`,
      { stock: 1 },
      { token: sellerToken },
    );
    expect(foreign.status).toBe(404);
    expect(foreign.body.code).toBe(20030);
  });

  /** 打开发布页的规格与变体弹窗（规格矩阵在 Modal 里编辑）。 */
  async function openSkuModal(page: Page) {
    await page.getByTestId('sku-open-modal').click();
    await expect(page.getByTestId('sku-modal')).toBeVisible();
  }

  /** 点「完成」关闭规格弹窗，回到发布页主表单。 */
  async function closeSkuModal(page: Page) {
    await page.getByTestId('sku-modal-confirm').click();
    await expect(page.getByTestId('sku-modal')).toHaveCount(0);
  }

  /** 在发布页加一个规格维度；该维度自己的值输入框按顺序填。 */
  async function addAxis(page: Page, key: string, values: string[]) {
    await page.getByTestId('sku-add-axis').click();
    const index = (await page.getByTestId('sku-axis-key').count()) - 1;
    await page.getByTestId('sku-axis-key').nth(index).fill(key);
    for (const value of values) {
      await page.getByTestId('sku-axis-value-input').nth(index).fill(value);
      await page.getByTestId('sku-axis-value-add').nth(index).click();
    }
  }

  /** 填描述与类别，完成二次确认，停在商品列表（发布页的固定收尾）。 */
  async function submitPublish(page: Page) {
    await page.locator('.desc-editor__text').first().fill('SKU 矩阵用例');
    const l1Select = page.getByLabel('请选择一级类别');
    await expect(l1Select.locator('option', { hasText: l1Name })).toHaveCount(1);
    await l1Select.selectOption({ label: l1Name });
    await page.getByLabel('请选择二级类别').selectOption({ label: l2Name });
    await page.getByRole('button', { name: '发布商品' }).click();
    await confirmDialog(page, '确认发布');
    await expect(page.getByRole('heading', { name: '商品列表' })).toBeVisible();
  }

  /** 卖家列表没有排序，按关键字查回刚发布的款。 */
  async function findSellerSummary(keyword: string) {
    const result = await call<{
      items: Array<{ id: string; sku_count: number; price_min: number; price_max: number }>;
    }>(
      ctx,
      'GET',
      `/api/seller/goods?keyword=${encodeURIComponent(keyword)}`,
      undefined,
      { token: sellerToken },
    );
    const item = result.body.data.items.find((row) => row.sku_count >= 1);
    expect(item, `按「${keyword}」应能查回刚发布的商品`).toBeTruthy();
    return item!;
  }

  /** 按变体改库存；界面流程由 03/13 覆盖，这里只造状态。 */
  async function editSkuStockViaApi(spuId: string, skuId: string, stock: number) {
    const result = await call(
      ctx,
      'PUT',
      `/api/seller/goods/${spuId}/skus/${skuId}/stock`,
      { stock },
      { token: sellerToken },
    );
    expect((result.body as { code: number }).code).toBe(0);
  }
});
