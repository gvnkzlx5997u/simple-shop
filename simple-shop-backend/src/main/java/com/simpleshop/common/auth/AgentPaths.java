package com.simpleshop.common.auth;


/**
 * 智能体接口的路径判定。
 *
 * <p>这些路径的响应体是接入协议的裸对象（{@code {type, code, message, param}}），
 * 与存量接口的 {@code {code, message, data}} 外壳不同。错误输出、版本头、幂等都要按路径
 * 选行为，所以判定收敛在这一处，不要在调用点各写一遍 startsWith。
 *
 * <p><b>为什么全部收在 {@code /api/agent} 下</b>：协议允许自定义资源路径，只要在发现文档
 * 与平台登记页写明。放在 /api 前缀内有两个好处：nginx 不需要为根路径另开规则（少一处
 * 「漏配就返回 HTML 200」的事故点），鉴权与版本头也只认一个前缀。代价是与协议示例的
 * {@code /carts} 不同名，靠发现文档消除歧义。
 */
public final class AgentPaths {

    private static final String PREFIX = "/api/agent";

    /** 控制器上要用注解值，只能是编译期常量；{@link #feed()} 与它同源，不要各写一份。 */
    public static final String FEED = PREFIX + "/feed";

    /** 智能体购物车；控制器路径注解要用编译期常量。 */
    public static final String CARTS = PREFIX + "/carts";

    /** 智能体结算会话；控制器路径注解要用编译期常量。 */
    public static final String CHECKOUT_SESSIONS = PREFIX + "/checkout_sessions";

    /** 商家智能体答疑；控制器路径注解要用编译期常量。 */
    public static final String CHAT = PREFIX + "/chat";

    /**
     * 商家智能体答疑不是交易类 POST：平台测试连接不带 Idempotency-Key，也不应回放旧答案。
     * 精确匹配 chat 自身，不影响同一前缀下的 Cart / Checkout 等交易接口。
     */
    public static boolean isChatPath(String uri) {
        return CHAT.equals(uri);
    }

    /** 商家智能体服务专用的只读商品工具接口；只认服务间 token，不对外叫 AGENT 协议端点。 */
    public static final String INTERNAL_AGENT_TOOLS = "/api/internal/agent-tools";

    private AgentPaths() {
    }

    public static boolean isAgentPath(String uri) {
        if (uri == null || uri.isEmpty()) {
            return false;
        }
        // 必须按段匹配：/api/agent 匹配自身与 /api/agent/xx，不匹配 /api/agentx
        return uri.equals(PREFIX) || uri.startsWith(PREFIX + "/");
    }

    /** 智能体资源的规范路径，供发现文档与测试共用，避免各处手拼。 */
    public static String carts() {
        return CARTS;
    }

    public static String checkoutSessions() {
        return CHECKOUT_SESSIONS;
    }

    public static String feed() {
        return FEED;
    }

    public static String chat() {
        return CHAT;
    }

    public static boolean isInternalAgentToolsPath(String uri) {
        if (uri == null || uri.isEmpty()) {
            return false;
        }
        return uri.equals(INTERNAL_AGENT_TOOLS) || uri.startsWith(INTERNAL_AGENT_TOOLS + "/");
    }
}
