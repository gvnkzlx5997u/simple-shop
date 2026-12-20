package com.simpleshop.aftersale.service;

import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.aftersale.api.AgentAftersaleToolPort;
import com.simpleshop.aftersale.api.AgentAftersaleToolRow;
import com.simpleshop.aftersale.repository.AftersaleRepository;

/** 商家智能体售后查询端口实现：只读按订单列售后单，不暴露实体。 */
@Component
public class AgentAftersaleToolAdapter implements AgentAftersaleToolPort {

    private final AftersaleRepository aftersales;

    public AgentAftersaleToolAdapter(AftersaleRepository aftersales) {
        this.aftersales = aftersales;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AgentAftersaleToolRow> findByOrderId(String orderId) {
        if (orderId == null || orderId.isBlank()) {
            return List.of();
        }
        return aftersales.findByOrderIdOrderByCreateAtDescIdDesc(orderId.trim()).stream()
                .map(aftersale -> new AgentAftersaleToolRow(
                        aftersale.getAftersaleNo(),
                        aftersale.getStatus(),
                        aftersale.getResult(),
                        aftersale.getRefundAmount(),
                        aftersale.getRefundedAt(),
                        aftersale.getCreateAt(),
                        aftersale.getOrderItemId()))
                .toList();
    }
}
