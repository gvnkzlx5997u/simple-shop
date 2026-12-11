package com.simpleshop.agent.api;

import org.springframework.http.HttpStatus;

import com.simpleshop.common.protocol.AgentErrorCodes;
import com.simpleshop.common.protocol.ApiError;

/**
 * 智能体命名空间的业务异常：带协议三元组（type / code）与 HTTP 状态。
 *
 * <p>存量业务异常的翻译不在这里做——那是后续版本按映射表逐条落地的活；
 * 本类只承载「agent 侧主动拒绝」的场景，例如版本头不受支持、幂等键冲突。
 *
 * <p>为什么自带 HTTP 状态而不靠 advice 判断类型：协议里同一个 {@code invalid_request}
 * 会对应 400/404/409 三种状态，type 无法反推状态。
 */
public class AgentException extends RuntimeException {

    private final HttpStatus status;
    private final String type;
    private final String code;
    private final String param;

    private AgentException(HttpStatus status, String type, String code, String message, String param) {
        super(message);
        this.status = status;
        this.type = type;
        this.code = code;
        this.param = param;
    }

    public static AgentException invalidParams(String message, String param) {
        return new AgentException(HttpStatus.BAD_REQUEST, ApiError.INVALID_REQUEST,
                AgentErrorCodes.INVALID_PARAMS, message, param);
    }

    public static AgentException invalid(HttpStatus status, String code, String message, String param) {
        return new AgentException(status, ApiError.INVALID_REQUEST, code, message, param);
    }

    public static AgentException notIdempotent(String code, String message) {
        return new AgentException(HttpStatus.CONFLICT, ApiError.REQUEST_NOT_IDEMPOTENT, code, message, null);
    }

    /** 幂等冲突也可能指向具体参数（同 key 不同体的场景会指明 Idempotency-Key）。 */
    public static AgentException idempotentConflict(String code, String message, String param) {
        return new AgentException(HttpStatus.CONFLICT, ApiError.REQUEST_NOT_IDEMPOTENT, code, message, param);
    }

    public HttpStatus status() {
        return status;
    }

    public String type() {
        return type;
    }

    public String code() {
        return code;
    }

    public String param() {
        return param;
    }

    public ApiError toApiError() {
        return new ApiError(type, code, getMessage(), param);
    }
}
