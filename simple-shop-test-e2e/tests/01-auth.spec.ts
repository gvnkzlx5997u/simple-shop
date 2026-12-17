import { expect, test } from '@playwright/test';

import { buyerLogin, call, newApi, newBuyer, sellerLogin } from '../helpers/api';
import { buyerFixture, uniqueName, uniquePhone } from '../helpers/data';
import { BUYER_URL, PHONE_CODE, SELLER_URL } from '../helpers/config';
import { buyerLoginUi, buyerRegisterUi, sellerLoginUi } from '../helpers/ui';

/**
 * 01 认证与令牌隔离
 *
 * 阶段三口径没变：买家账号体系 + 买卖家令牌不能互用。
 * 变化只有选择器（卖家端换 daisyUI，表单是 fieldset/legend，用 id 定位）与被调接口
 * （阶段二的 `/api/buyer/intentions` 已下线，换成 `/api/buyer/cart`）。
 */
test.describe('01 认证与令牌隔离', () => {
  test('T01-01 卖家未登录访问后台 → 跳登录页', async ({ page }) => {
    await page.goto(`${SELLER_URL}/`);
    await expect(page).toHaveURL(/\/login/);
    // 登录页没有 h1：品牌名与「卖家后台」是两个 <p>，用输入框 + 文案双重确认
    await expect(page.locator('#account')).toBeVisible();
    await expect(page.getByText('卖家后台')).toBeVisible();
  });

  test('T01-02 卖家登录成功 → 进入商品列表', async ({ page }) => {
    await sellerLoginUi(page);
    await expect(page.getByRole('heading', { name: '商品列表' })).toBeVisible();
    await expect(page.getByRole('link', { name: '发布商品' }).first()).toBeVisible();
  });

  test('T01-03 卖家密码错误 → 停留在登录页', async ({ page }) => {
    await page.goto(`${SELLER_URL}/login`);
    await page.locator('#account').fill('seller');
    await page.locator('#password').fill('definitely-wrong-password');
    await page.getByRole('button', { name: '登录', exact: true }).click();

    // 10001 回填到密码字段下方，而不是弹 toast
    await expect(page.getByText('账号或密码错误')).toBeVisible();
    await expect(page).toHaveURL(/\/login/);
    await expect(page.getByRole('heading', { name: '商品列表' })).toHaveCount(0);
  });

  test('T01-04 买家注册 → 自动登录并进入商品列表（不再收默认交易地点）', async ({ page }) => {
    const fixture = buyerFixture('reg');
    await page.goto(`${BUYER_URL}/register`);
    await expect(page.getByLabel('默认交易地点'), '注册表单已删掉该字段').toHaveCount(0);

    await buyerRegisterUi(page, {
      username: fixture.username,
      password: fixture.password,
      phone: fixture.phone,
    });
    await expect(page).toHaveURL(/\/goods/);
    await expect(page.getByPlaceholder('搜索商品名称或描述')).toBeVisible();

    // 新买家没有地址：地址页应是空态，而不是带着一条注册时填的地点
    await page.goto(`${BUYER_URL}/addresses`);
    await expect(page.getByText('还没有收货地址')).toBeVisible();

    // 接口层：再传已废弃字段不会被静默接受（校验器把它当未知参数拒掉）
    const ctx = await newApi();
    const extra = await call(ctx, 'POST', '/api/buyer/auth/register', {
      username: uniqueName('reg-extra'),
      password: 'Buyer@12345',
      phone: fixture.phone,
      default_location: '不该被接收',
    });
    expect(extra.status).toBe(400);
    expect(extra.body.code).toBe(50002);
    expect(extra.body.errors?.some((item) => item.field === 'default_location')).toBe(true);
    await ctx.dispose();
  });

  test('T01-05 买家登录成功 → 进入商品列表', async ({ page }) => {
    const ctx = await newApi();
    const fixture = buyerFixture('login');
    await newBuyer(ctx, fixture);
    await ctx.dispose();

    await buyerLoginUi(page, fixture.username, fixture.password);
    await expect(page).toHaveURL(/\/goods/);
  });

  test('T01-06 买家令牌调卖家接口 → 拒绝', async () => {
    const ctx = await newApi();
    const fixture = buyerFixture('cross');
    const buyerToken = await newBuyer(ctx, fixture);

    const result = await call(ctx, 'GET', '/api/seller/customers', undefined, { token: buyerToken });
    // 约定：401 + 10002（角色不匹配与未登录同码）
    expect(
      result.status === 401 || result.body.code === 10002,
      `买家令牌不应能访问卖家接口，实际 HTTP ${result.status} code ${result.body.code}`,
    ).toBeTruthy();

    await ctx.dispose();
  });

  test('T01-07 卖家令牌调买家接口 → 拒绝', async () => {
    const ctx = await newApi();
    const sellerToken = await sellerLogin(ctx);

    // 阶段二这里打的是 /api/buyer/intentions（已下线），换成仍然存在的加购接口
    const result = await call(ctx, 'POST', '/api/buyer/cart', { sku_id: 'NOT-EXIST' }, {
      token: sellerToken,
    });
    expect(
      result.status === 401 || result.body.code === 10002,
      `卖家令牌不应能调买家接口，实际 HTTP ${result.status} code ${result.body.code}`,
    ).toBeTruthy();

    await ctx.dispose();
  });

  test('T01-08 错误密码登录买家 → 失败', async () => {
    const ctx = await newApi();
    const fixture = buyerFixture('badpw');
    await newBuyer(ctx, fixture);

    let failed = false;
    try {
      await buyerLogin(ctx, fixture.username, 'wrong-password');
    } catch {
      failed = true;
    }
    expect(failed, '错误密码不应登录成功').toBeTruthy();
    await ctx.dispose();
  });

  test('T01-09 买家退出登录 → 需登录入口消失，可重新登录', async ({ page }) => {
    const ctx = await newApi();
    const fixture = buyerFixture('logout');
    await newBuyer(ctx, fixture);
    await ctx.dispose();

    await buyerLoginUi(page, fixture.username, fixture.password);
    await expect(page.getByRole('link', { name: '购物车', exact: true })).toBeVisible();

    await page.getByRole('button', { name: '退出', exact: true }).click();
    // 先等登出态出现（登录链接可见），再断言需登录入口消失，避免与异步退出竞态
    await expect(page.getByRole('link', { name: '登录', exact: true })).toBeVisible();
    await expect(page.getByRole('link', { name: '购物车', exact: true })).toHaveCount(0);
    await expect(page.getByRole('link', { name: '收藏', exact: true })).toHaveCount(0);
    await expect(page.getByRole('link', { name: '订单', exact: true })).toHaveCount(0);

    await buyerLoginUi(page, fixture.username, fixture.password);
    await expect(page.getByRole('link', { name: '购物车', exact: true })).toBeVisible();
  });

  test('T01-10 手机验证码登录自动建号 → 引导设置密码 → 新密码可登录', async ({ page }) => {
    const phone = uniquePhone();
    await page.goto(`${BUYER_URL}/login`);

    await page.getByRole('tab', { name: '手机验证码登录' }).click();
    await page.getByLabel('手机号').fill(phone);
    await page.getByRole('button', { name: '获取验证码' }).click();
    await expect(page.getByText('验证码已发送，')).toBeVisible();
    await page.getByLabel('验证码').fill(PHONE_CODE);
    await page.getByRole('button', { name: '登录', exact: true }).click();

    // 未注册手机号首次验证码登录会自动建号，并引导设置登录密码。
    await page.waitForURL(/\/reset-password/);
    await expect(page.getByRole('heading', { name: '设置 / 重置密码' })).toBeVisible();
    await expect(page.getByText('账号已创建。请用手机号获取验证码，设置登录密码。')).toBeVisible();
    await expect(page.getByLabel('手机号')).toHaveValue(phone);

    await page.getByRole('button', { name: '获取验证码' }).click();
    await expect(page.getByText('验证码已发送，')).toBeVisible();
    await page.getByLabel('验证码').fill(PHONE_CODE);
    await page.getByLabel('新密码', { exact: true }).fill('Phone@New123');
    await page.getByLabel('确认新密码', { exact: true }).fill('Phone@New123');
    await page.getByRole('button', { name: '设置新密码' }).click();
    await expect(page.getByText('密码已设置，请使用新密码登录。')).toBeVisible();

    await page.getByRole('link', { name: '去登录' }).click();
    await page.waitForURL(/\/login/);
    await expect(page.getByText('密码已设置，请使用新密码登录')).toBeVisible();
    await page.getByLabel('用户名').fill(phone);
    await page.getByLabel('密码').fill('Phone@New123');
    await page.getByRole('button', { name: '登录', exact: true }).click();
    await page.waitForURL(/\/goods/);
    await expect(page.getByRole('link', { name: '修改密码', exact: true })).toBeVisible();
  });

  test('T01-11 买家凭原密码改密 → 旧密码失效、新密码可登录', async ({ page }) => {
    const ctx = await newApi();
    const fixture = buyerFixture('changepw');
    await newBuyer(ctx, fixture);
    await ctx.dispose();

    await buyerLoginUi(page, fixture.username, fixture.password);
    await page.getByRole('link', { name: '修改密码', exact: true }).click();
    await expect(page.getByRole('heading', { name: '修改密码' })).toBeVisible();

    await page.getByLabel('原密码').fill(fixture.password);
    await page.getByLabel('新密码', { exact: true }).fill('Changed@12345');
    await page.getByLabel('确认新密码', { exact: true }).fill('Changed@12345');
    await page.getByRole('button', { name: '修改密码', exact: true }).click();
    await page.waitForURL(/\/login/);
    await expect(page.getByText('密码已修改，请使用新密码重新登录')).toBeVisible();

    await page.getByLabel('用户名').fill(fixture.username);
    await page.getByLabel('密码').fill(fixture.password);
    await page.getByRole('button', { name: '登录', exact: true }).click();
    await expect(page.getByText('用户名或密码不正确')).toBeVisible();

    await page.getByLabel('密码').fill('Changed@12345');
    await page.getByRole('button', { name: '登录', exact: true }).click();
    await page.waitForURL(/\/goods/);
  });

  test('T01-12 手机号唯一：已注册手机号不能再注册另一个账号', async ({ page }) => {
    const ctx = await newApi();
    const fixture = buyerFixture('phonedup');
    await newBuyer(ctx, fixture);
    await ctx.dispose();

    await page.goto(`${BUYER_URL}/register`);
    await page.getByLabel('用户名').fill(uniqueName('phonedup2'));
    await page.getByLabel('密码').fill('Buyer@12345');
    await page.getByLabel('电话').fill(fixture.phone);
    await page.getByRole('button', { name: '注册并登录' }).click();
    await expect(page.getByText('该手机号已注册，请直接登录或更换手机号')).toBeVisible();
    await expect(page).toHaveURL(/\/register/);
  });
});
