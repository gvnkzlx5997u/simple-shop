package com.simpleshop.account.api;

/**
 * 买家账号身份端口：由 account 域实现，供智能体结算在 complete 时按手机号归属账号。
 *
 * <p>手机号是智能体下单顾客的身份锚：已注册就复用原账号，未注册就自动建号
 * （用户名默认 = 手机号，撞用户名时为新账号加后缀；初始密码随机且不返回，用户需通过
 * 手机验证码登录后设置密码）。账号创建规则留在 account 域，agent 包只拿账号 ID。
 */
public interface BuyerAccountPort {

    /**
     * 按手机号定位买家账号；不存在时自动注册并返回新账号 ID。
     *
     * @param phone 已由调用方校验过的手机号（7~20 位数字与 "-"）
     * @return 商城买家账号 ID
     */
    String resolveOrCreateByPhone(String phone);
}
