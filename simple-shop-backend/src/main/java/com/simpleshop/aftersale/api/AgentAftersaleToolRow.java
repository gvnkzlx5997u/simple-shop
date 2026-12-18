package com.simpleshop.aftersale.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.simpleshop.aftersale.enums.AftersaleResult;
import com.simpleshop.aftersale.enums.AftersaleStatus;

/**
 * 智能体售后工具的售后单投影：不含申请文案、凭证图与买家/订单项 id。
 *
 * <p>回答「退到哪了 / 有没有退款 / 换货还是退款」只需要单号、状态、处理结果、退款金额分与
 * 时间；申请描述是买家自由文本，工具面不取，避免把不必要的外部输入送进模型上下文。
 */
public record AgentAftersaleToolRow(
        String aftersaleNo,
        AftersaleStatus status,
        AftersaleResult result,
        BigDecimal refundAmount,
        LocalDateTime refundedAt,
        LocalDateTime createAt) {
}
