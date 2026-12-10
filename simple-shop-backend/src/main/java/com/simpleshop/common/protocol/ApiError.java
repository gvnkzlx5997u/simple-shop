package com.simpleshop.common.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 协议错误对象：{@code {type, code, message, param}}。
 *
 * <p>只有四个键——不能复用存量的 {@code {code, message, data}} 外壳。平台智能体按这个形状解析，
 * 多一个 {@code data} 或少一个 {@code type} 都会让它把「业务拒绝」当成「服务器异常」。
 *
 * <p>{@code param} 为空时不输出该键（协议示例里它只在参数类错误上出现）；这不违反「只有四个键」，
 * 因为要求是不得混入外壳字段，而不是四个键必须全部出现。
 *
 * <p>放在 {@code common.protocol} 而不是 {@code agent.api}：准入过滤器（归属 common）也要用它
 * 写 400 响应，若它留在 agent 包，common 会反向依赖 agent，包依赖门禁会报环。
 * 错误外壳是协议基础设施，不是某个功能包的私有类型。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(
        String type,
        String code,
        String message,
        String param) {

    public static final String INVALID_REQUEST = "invalid_request";
    public static final String REQUEST_NOT_IDEMPOTENT = "request_not_idempotent";
    public static final String PROCESSING_ERROR = "processing_error";
}
