package com.simpleshop.order.service;

import com.simpleshop.order.dto.OrderAddressData;
import com.simpleshop.order.dto.OrderPaymentData;
import com.simpleshop.order.dto.OrderPlacedData;
import com.simpleshop.order.dto.OrderStatusData;
import com.simpleshop.order.dto.PayOrderRequest;
import com.simpleshop.order.dto.PlaceOrderRequest;
import com.simpleshop.order.dto.UpdateOrderAddressRequest;

/**
 * 买家下单、支付、确认收货与取消。
 */
public interface BuyerOrderService {

    /**
     * 提交订单：整单成功或整单拒绝，不做部分受理。
     *
     * <p>必须选一个已有收货地址，订单只存快照；下单只校验商品状态与库存，
     * 不锁库存行、不预占库存，库存以买家确认收货时为准。
     */
    OrderPlacedData place(String buyerId, PlaceOrderRequest request);

    /**
     * 支付自己的订单：待支付且未超时才受理，成功后进入已支付。
     *
     * <p>支付失败不改变订单：仍停在待支付，买家可以重试，直到超时取消。
     * 渠道结果由支付包给出，订单只负责落状态与记审计。
     */
    OrderPaymentData pay(String buyerId, String orderId, PayOrderRequest request);

    /**
     * 确认收货：成交，订单进入交易完成，这是唯一的完成入口。
     *
     * <p>成交时在售商品按明细数量扣减，已下架商品不扣（唯一例外）；任一在售商品不足则整单拒绝，
     * 订单停在已发货，卖家补货后可重试。
     */
    OrderStatusData confirmReceipt(String buyerId, String orderId);

    /**
     * 买家取消自己的订单：进入已发货之前可取消，整单取消、不影响库存。
     *
     * <p>订单不属于该买家时按「订单不存在」处理，不泄露他人订单是否存在。
     * 已取消的订单重复取消按成功返回，只为防抖，不是可依赖的业务规则。
     */
    OrderStatusData cancel(String buyerId, String orderId);

    /**
     * 买家给未发货订单补/改收货地址：只接受自己地址簿里的条目，写入新快照。
     *
     * <p>只有发货前（待支付、已支付、已确认、备货完成）可以改；已发货及终态拒绝。
     * 不改订单状态、金额与明细；别人的订单按「订单不存在」处理，别人的地址按「地址无效」处理。
     */
    OrderAddressData updateAddress(String buyerId, String orderId, UpdateOrderAddressRequest request);
}
