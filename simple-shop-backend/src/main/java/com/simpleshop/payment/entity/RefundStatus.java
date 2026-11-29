package com.simpleshop.payment.entity;

/**
 * 退款流水的状态。
 *
 * <p>订单侧没有「退款中」这个状态：用户看到的是「已取消 + 已退款」，
 * 钱的实际到账由这里的 {@link #PENDING} → {@link #SUCCEEDED} 体现。
 * 这是有意的落差，见《支付包设计》§11.4。
 *
 * <p>没有 {@code FAILED}：退款失败会让整笔取消回滚（订单仍是已支付、可重试），
 * 流水行随事务一起消失，失败只留在 ERROR 日志里。要把它落成状态，
 * 得先把退款拆成「先提交流水、再调渠道」两段事务——本期不做，见 D2 清单 T7。
 */
public enum RefundStatus {

    /** 已受理、正在调渠道；进程在此时挂掉会留下这个状态，用于人工对账。 */
    PENDING,

    /** 渠道确认退款成功。 */
    SUCCEEDED
}
