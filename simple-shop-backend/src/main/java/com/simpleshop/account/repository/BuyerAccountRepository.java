package com.simpleshop.account.repository;

import jakarta.persistence.LockModeType;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.simpleshop.account.entity.BuyerAccount;

public interface BuyerAccountRepository extends JpaRepository<BuyerAccount, String> {

    Optional<BuyerAccount> findByUsername(String username);

    boolean existsByUsername(String username);

    boolean existsByPhone(String phone);

    Optional<BuyerAccount> findByPhone(String phone);

    /**
     * 锁住手机号对应的账号行。隐式建号在事务晚些时候才完成时，普通快照读可能看不到
     * 另一事务刚提交的账号，用当前读才能保证同一手机号最终只落到一个账号。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from BuyerAccount b where b.phone = :phone")
    Optional<BuyerAccount> findByPhoneForUpdate(@Param("phone") String phone);

    /** 卖家客户列表；注册时间秒级精度，用 id 做 tie-breaker。 */
    Page<BuyerAccount> findAllByOrderByCreateAtDescIdDesc(Pageable pageable);
}
