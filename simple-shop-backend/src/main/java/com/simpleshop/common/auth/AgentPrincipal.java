package com.simpleshop.common.auth;

import java.util.Objects;
import java.util.Set;

/**
 * 接入密钥主体，代表平台智能体这类「非人类调用方」。
 *
 * <p>没有 subjectId：密钥不是账号，硬塞一个账号 ID 只会诱导业务代码把它当买家。
 * 平台侧的买家身份走请求体里的 {@code buyer} 字段，与调用凭据是两件事。
 *
 * @param keyId   密钥主键，用于日志定位
 * @param keyName 密钥名（如 platform），审计里显示
 * @param scopes  能力范围，当前只有 agent
 */
public record AgentPrincipal(String keyId, String keyName, Set<String> scopes) implements AuthSubject {

    public AgentPrincipal {
        Objects.requireNonNull(keyId, "keyId");
        Objects.requireNonNull(keyName, "keyName");
        scopes = scopes == null ? Set.of() : Set.copyOf(scopes);
    }

    @Override
    public String auditName() {
        return "AGENT:" + keyName;
    }
}
