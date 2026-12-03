package com.simpleshop.account.service.impl;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.simpleshop.account.dto.ChangePasswordRequest;
import com.simpleshop.account.entity.SellerAccount;
import com.simpleshop.account.repository.SellerAccountRepository;
import com.simpleshop.common.audit.OperationLogService;
import com.simpleshop.common.auth.AuthPrincipal;
import com.simpleshop.common.auth.AuthRole;
import com.simpleshop.common.auth.PasswordHasher;
import com.simpleshop.common.auth.SessionStore;
import com.simpleshop.common.security.RateLimiter;

/**
 * 改密后的会话撤销时机。
 *
 * <p>只验证「什么时候撤销」，不验证「撤销怎么写库」——后者归 {@code SessionStoreTest}。
 * 因此这里把会话存储换成 mock，断言调用时机，而不是用真实存储观察结果。
 */
class SellerAuthServiceImplTest {

    private final SellerAccountRepository sellers = mock(SellerAccountRepository.class);
    private final SessionStore sessions = mock(SessionStore.class);
    private final SellerAuthServiceImpl service = new SellerAuthServiceImpl(
            sellers, sessions, mock(RateLimiter.class), mock(OperationLogService.class));

    @AfterEach
    void cleanup() {
        reset();
    }

    @Test
    @DisplayName("提交前不撤销，提交后才撤销该卖家的全部会话")
    void revokesSessionsOnlyAfterCommit() {
        AuthPrincipal seller = principal();

        begin();
        service.changePassword(seller, new ChangePasswordRequest("Abcd@1234", "NewPass@1234"));

        verify(sessions, never()).removeAllFor(any(AuthRole.class), anyString());
        commit();
        verify(sessions).removeAllFor(AuthRole.SELLER, seller.subjectId());
    }

    @Test
    @DisplayName("事务回滚时保持会话，不把用户踢下线")
    void keepsSessionsWhenTransactionRollsBack() {
        AuthPrincipal seller = principal();

        begin();
        service.changePassword(seller, new ChangePasswordRequest("Abcd@1234", "NewPass@1234"));
        rollback();

        verify(sessions, never()).removeAllFor(any(AuthRole.class), anyString());
    }

    private AuthPrincipal principal() {
        SellerAccount seller = SellerAccount.create("seller", PasswordHasher.hash("Abcd@1234"));
        when(sellers.findById(seller.getId())).thenReturn(Optional.of(seller));
        when(sellers.saveAndFlush(seller)).thenReturn(seller);
        return new AuthPrincipal(AuthRole.SELLER, seller.getId(), "seller");
    }

    private static void begin() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    private static void commit() {
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit);
        reset();
    }

    private static void rollback() {
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        reset();
    }

    private static void reset() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }
}
