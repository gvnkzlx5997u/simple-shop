package com.simpleshop.order.api;

/**
 * 智能体下单的收货快照值：由 agent 包完成校验后传入订单域。
 *
 * <p>没有有效收货地址时（complete 未带 shipping_address 且买家账号也没有默认地址），
 * 用 {@link #PENDING_ADDRESS} 作占位把订单落成待支付；卖家发货前检查订单是否仍为
 * 占位地址，是则拒绝发货，直到地址被补全。
 */
public record AgentReceiver(String name, String phone, String address) {

    /** 占位地址标记：不是真实地址，订单可以在待支付状态存在，但不可据此发货。 */
    public static final String PENDING_ADDRESS = "待补充收货地址";

    /** 从未传地址的智能体订单构造占位快照：收货人用平台 buyer.name，手机号用 buyer.phone。 */
    public static AgentReceiver pending(String buyerName, String phone) {
        String name = buyerName == null || buyerName.isBlank()
                ? "待填写"
                : truncate(buyerName.trim(), 50);
        return new AgentReceiver(name, phone, PENDING_ADDRESS);
    }

    private static String truncate(String value, int maxCodePoints) {
        int count = value.codePointCount(0, value.length());
        if (count <= maxCodePoints) {
            return value;
        }
        int end = value.offsetByCodePoints(0, maxCodePoints);
        return value.substring(0, end);
    }
}
