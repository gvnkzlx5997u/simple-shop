package com.simpleshop.aftersale.api;

import java.util.List;

/**
 * 商家智能体的只读售后查询端口：按订单 id 返回该单的全部售后单。
 *
 * <p>售后按订单项申请，一单可多条；调用方先用订单域的只读端口确认「这是一笔可查的
 * 智能体订单」，再拿订单 id 来这里查。本端口不认识订单实体。
 */
public interface AgentAftersaleToolPort {

    /** 按申请时间倒序返回该订单的售后单投影；没有售后或订单 id 为空返回空列表。 */
    List<AgentAftersaleToolRow> findByOrderId(String orderId);
}
