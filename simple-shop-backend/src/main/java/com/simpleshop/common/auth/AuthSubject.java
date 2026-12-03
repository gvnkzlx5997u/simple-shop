package com.simpleshop.common.auth;

/**
 * 已认证主体。人类账号与接入密钥都归到这里，供审计与日志统一取操作者。
 *
 * <p>只暴露「审计怎么记」一件事：调用方拿不到角色或账号，就不会顺手写出
 * 「智能体也有 subjectId」这类不成立的判断。业务侧要账号身份时用 {@link AuthPrincipal}。
 */
public interface AuthSubject {

    /**
     * 审计与日志中的操作者标识，形如 {@code SELLER:seller}、{@code AGENT:platform}。
     * 不得包含令牌、密钥或用户输入原文。
     */
    String auditName();
}
