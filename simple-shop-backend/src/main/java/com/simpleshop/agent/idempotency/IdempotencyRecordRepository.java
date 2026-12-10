package com.simpleshop.agent.idempotency;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, String> {

    Optional<IdempotencyRecord> findByKey(String key);

    /** 清理到期的记录；返回删除条数，供日志与测试断言。 */
    long deleteByExpiresAtBefore(LocalDateTime moment);
}
