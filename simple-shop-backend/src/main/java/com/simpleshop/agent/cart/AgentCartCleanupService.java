package com.simpleshop.agent.cart;

import java.time.LocalDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 删除一辆已过期的购物车及其明细。
 *
 * <p>加锁后重读 expires_at：扫描与真正删除之间可能被 PUT / cancel 抢先，删错一辆还
 * 能继续用的车是不可接受的。过期车不分状态都删——取消后的车也只是等到过期再清理。
 */
@Service
public class AgentCartCleanupService {

    private final AgentCartRepository carts;
    private final AgentCartItemRepository items;

    public AgentCartCleanupService(
            AgentCartRepository carts, AgentCartItemRepository items) {
        this.carts = carts;
        this.items = items;
    }

    @Transactional
    public boolean deleteExpired(String cartId, LocalDateTime now) {
        AgentCart cart = carts.findByIdForUpdate(cartId).orElse(null);
        if (cart == null || !cart.isExpiredAt(now)) {
            return false;
        }
        items.deleteByCartId(cartId);
        carts.delete(cart);
        return true;
    }
}
