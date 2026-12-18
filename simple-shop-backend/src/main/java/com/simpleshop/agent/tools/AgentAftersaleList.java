package com.simpleshop.agent.tools;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 售后工具的出参：该订单的售后单列表（一单可多条），没有售后时为空数组。 */
public record AgentAftersaleList(
        @JsonProperty("order_no") String orderNo,
        @JsonProperty("aftersales") List<AgentAftersaleItem> aftersales) {

    public AgentAftersaleList {
        aftersales = aftersales == null ? List.of() : List.copyOf(aftersales);
    }
}
