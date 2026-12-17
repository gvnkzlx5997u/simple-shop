package com.simpleshop.agent.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.agent.api.AgentException;
import com.simpleshop.common.protocol.AgentErrorCodes;
import com.simpleshop.common.time.DatabaseTimeProvider;

/**
 * 幂等记录的读写：认领 → 执行 → 写回快照。
 *
 * <p>并发正确性靠主键唯一：两个相同 key 同时到达时，只有一个能插入成功，另一个插入失败后
 * 重读记录，看到 IN_PROGRESS 就按冲突返回，不会两边都执行。
 *
 * <p>僵尸记录：进程在「已插入、未写回」之间崩溃，会留下永远处理中的记录。超过
 * {@link #STALE_AFTER} 的 IN_PROGRESS 视为失败，删掉后重新认领——否则调用方只能等记录到期清理。
 *
 * <p>失败不缓存：只有 2xx 才写回快照。4xx/5xx 时直接删记录，允许用同一个 key 重试。
 * 这不是协议要求，而是课程场景的取舍——错误大多可重试，缓存错误只会让人更困惑。
 */
@Service
public class IdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);

    /**
     * 记录保留期：结算会话不设过期，需要覆盖它从创建到下单之后的回放期，
     * 所以把原 7 天放宽到 30 天，覆盖课程场景里会话从创建到下单的间隔。
     */
    static final Duration RETENTION = Duration.ofDays(30);
    /** 超过这个时长仍处理中，视为上一次执行已经失败了。 */
    static final Duration STALE_AFTER = Duration.ofMinutes(5);

    private final IdempotencyRecordRepository records;

    public IdempotencyService(IdempotencyRecordRepository records) {
        this.records = records;
    }

    public enum Outcome {
        /** 首次请求，调用方要继续执行。 */
        CLAIMED,
        /** 重试命中已完成记录，直接回放。 */
        REPLAYED
    }

    public record Claim(Outcome outcome, int responseStatus, String responseBody) {
    }

    /**
     * 认领一个 key。命中已完成记录时返回回放快照；请求体与首次不一致时拒绝。
     *
     * @throws AgentException 409：指纹不一致，或同一请求仍在处理中
     */
    @Transactional
    public Claim claim(String key, String endpoint, String fingerprint) {
        LocalDateTime now = DatabaseTimeProvider.utcNow();
        String storageKey = scopedKey(key, endpoint);
        Optional<IdempotencyRecord> existing = records.findByKey(storageKey);
        if (existing.isPresent()) {
            return resolveExisting(existing.get(), endpoint, fingerprint, now);
        }
        try {
            records.saveAndFlush(IdempotencyRecord.start(
                    storageKey, endpoint, fingerprint, now, now.plus(RETENTION)));
            return new Claim(Outcome.CLAIMED, 0, null);
        } catch (DataIntegrityViolationException raced) {
            // 并发插入：另一个线程刚刚认领成功，按「已存在」重新判断。
            IdempotencyRecord winner = records.findByKey(storageKey).orElseThrow(() -> raced);
            return resolveExisting(winner, endpoint, fingerprint, now);
        }
    }

    private Claim resolveExisting(
            IdempotencyRecord record, String endpoint, String fingerprint, LocalDateTime now) {
        if (!record.getEndpoint().equals(endpoint) || !record.getFingerprint().equals(fingerprint)) {
            // key 只标识一次操作；同 key 不同请求体属于调用方错误，不执行、不覆盖。
            throw AgentException.idempotentConflict(AgentErrorCodes.INVALID_PARAMS,
                    "Idempotency-Key was already used for a different request", "Idempotency-Key");
        }
        if (record.getStatus() == IdempotencyStatus.COMPLETED) {
            return new Claim(Outcome.REPLAYED,
                    record.getResponseStatus() == null ? 200 : record.getResponseStatus(),
                    record.getResponseBody());
        }
        if (record.getCreateAt().isBefore(now.minus(STALE_AFTER))) {
            // 僵尸记录：删掉后接管。删完不重试插入，让调用方按正常竞争再走一次即可。
            log.warn("idempotency key {} stuck in progress since {}; reclaiming", record.getKey(),
                    record.getCreateAt());
            records.delete(record);
            records.flush();
            records.saveAndFlush(IdempotencyRecord.start(
                    record.getKey(), endpoint, fingerprint, now, now.plus(RETENTION)));
            return new Claim(Outcome.CLAIMED, 0, null);
        }
        throw AgentException.notIdempotent(AgentErrorCodes.ORDER_ALREADY_EXISTS,
                "an identical request is still in progress");
    }

    /** 执行成功：写回快照，之后的同 key 请求直接回放。 */
    @Transactional
    public void complete(String key, String endpoint, int status, String body) {
        records.findByKey(scopedKey(key, endpoint)).ifPresent(record -> {
            record.complete(status, body);
            records.saveAndFlush(record);
        });
    }

    /** 执行失败：删记录，允许调用方用同一个 key 重试。 */
    @Transactional
    public void release(String key, String endpoint) {
        records.findByKey(scopedKey(key, endpoint)).ifPresent(record -> {
            records.delete(record);
            records.flush();
        });
    }

    /** 落库键 = SHA-256(接口 + 换行 + 原始 key)；同 key 跨接口互不干扰。 */
    static String scopedKey(String key, String endpoint) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the JVM", impossible);
        }
        digest.update((endpoint + "\n" + key).getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest.digest());
    }

    @Transactional
    public int purgeExpired() {
        int deleted = (int) records.deleteByExpiresAtBefore(DatabaseTimeProvider.utcNow());
        if (deleted > 0) {
            log.info("purged {} expired idempotency record(s)", deleted);
        }
        return deleted;
    }
}
