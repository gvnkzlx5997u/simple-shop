package com.simpleshop.agent.checkout;

/**
 * 已完成会话上再次 complete / 改清单：409 幂等冲突，并带回原订单引用。
 *
 * <p>与普通错误对象分开成类：这类响应在四键之外还必须附带原订单，
 * 其余错误保持严格四键。
 */
public class AgentOrderExistsException extends RuntimeException {

    private final AgentCheckoutOrder order;

    public AgentOrderExistsException(AgentCheckoutOrder order) {
        super("order already exists: " + order.id());
        this.order = order;
    }

    public AgentCheckoutOrder order() {
        return order;
    }
}
