package com.simpleshop.common.protocol;

/**
 * 协议错误码（字符串），与存量的五位数字业务码是两套东西。
 *
 * <p>为什么不在 agent 包里定义：准入过滤器与异常翻译都要用这些常量，而过滤器归属 common；
 * 常量放在被依赖的一侧，方向才不会反过来。
 *
 * <p>码表来源是接入协议 §7，外加 {@code SESSION_NOT_CANCELABLE}——协议 §4.5 有 405 行为但 §7
 * 漏了对应码，教师已确认按自定处理。停用码位不复用，只增不改。
 */
public final class AgentErrorCodes {

    public static final String UNAUTHORIZED = "UNAUTHORIZED";
    public static final String INVALID_PARAMS = "INVALID_PARAMS";
    public static final String PRODUCT_NOT_FOUND = "PRODUCT_NOT_FOUND";
    /** 内部工具面的订单查询：不存在或非智能体订单统一按不存在；不是平台协议错误码表的新增项。 */
    public static final String ORDER_NOT_FOUND = "ORDER_NOT_FOUND";
    public static final String STOCK_NOT_ENOUGH = "STOCK_NOT_ENOUGH";
    public static final String CART_NOT_FOUND = "CART_NOT_FOUND";
    public static final String SESSION_NOT_FOUND = "SESSION_NOT_FOUND";
    public static final String ORDER_ALREADY_EXISTS = "ORDER_ALREADY_EXISTS";
    public static final String SESSION_NOT_CANCELABLE = "SESSION_NOT_CANCELABLE";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    private AgentErrorCodes() {
    }
}
