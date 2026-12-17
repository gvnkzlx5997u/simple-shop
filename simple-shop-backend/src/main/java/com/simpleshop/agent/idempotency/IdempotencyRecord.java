package com.simpleshop.agent.idempotency;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 智能体 POST 的幂等记录。主键就是调用方给的 key：命中即回放或冲突，不需要再查一次。
 *
 * <p>{@code response_body} 用 LONGVARCHAR 映射库里的 mediumtext：Checkout / Cart 的响应是
 * 完整权威状态，几百字节到几 KB，留足余量；记录保留 30 天后清理，不会膨胀。
 */
@Entity
@Table(name = "simpleshop_idempotency_record")
public class IdempotencyRecord {

    @Id
    @Column(name = "idempotency_key", length = 255)
    private String key;

    @Column(nullable = false, length = 100)
    private String endpoint;

    @Column(name = "request_fingerprint", nullable = false, length = 64, columnDefinition = "char(64)")
    @JdbcTypeCode(SqlTypes.CHAR)
    private String fingerprint;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IdempotencyStatus status;

    @Column(name = "response_status")
    @JdbcTypeCode(SqlTypes.SMALLINT)
    private Integer responseStatus;

    @Column(name = "response_body")
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    private String responseBody;

    @Column(name = "create_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime createAt;

    @Column(name = "expires_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime expiresAt;

    protected IdempotencyRecord() {
    }

    static IdempotencyRecord start(
            String key, String endpoint, String fingerprint, LocalDateTime now, LocalDateTime expiresAt) {
        IdempotencyRecord record = new IdempotencyRecord();
        record.key = key;
        record.endpoint = endpoint;
        record.fingerprint = fingerprint;
        record.status = IdempotencyStatus.IN_PROGRESS;
        record.createAt = now;
        record.expiresAt = expiresAt;
        return record;
    }

    void complete(int status, String body) {
        this.status = IdempotencyStatus.COMPLETED;
        this.responseStatus = status;
        this.responseBody = body;
    }

    public String getKey() {
        return key;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public IdempotencyStatus getStatus() {
        return status;
    }

    public Integer getResponseStatus() {
        return responseStatus;
    }

    public String getResponseBody() {
        return responseBody;
    }

    public LocalDateTime getCreateAt() {
        return createAt;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }
}
