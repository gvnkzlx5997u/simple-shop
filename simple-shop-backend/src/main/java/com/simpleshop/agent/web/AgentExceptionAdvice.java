package com.simpleshop.agent.web;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.simpleshop.agent.api.AgentException;
import com.simpleshop.agent.checkout.AgentOrderExistsException;
import com.simpleshop.agent.checkout.AgentOrderExistsResponse;
import com.simpleshop.agent.idempotency.IdempotencyFilter;
import com.simpleshop.common.protocol.AgentErrorCodes;
import com.simpleshop.common.protocol.ApiError;
import com.simpleshop.common.web.RequestIdFilter;

/**
 * 智能体命名空间的异常翻译：只对 {@code com.simpleshop.agent} 下的控制器生效。
 *
 * <p>{@code basePackages} 是这套设计的关键。存量的 {@code GlobalExceptionHandler} 是
 * {@code @RestControllerAdvice} 无选择器、对全部路径生效，如果直接复用，agent 端点会吐出
 * 带 {@code data} 的外壳，平台解析失败。这里把作用域钉死，存量接口一个字都不用改。
 *
 * <p>未预期异常一律 500 + {@code INTERNAL_ERROR}，不把堆栈或 SQL 细节放进 {@code message}；
 * 排查靠日志里的 request id 串起来。
 *
 * <p>{@code @Order(HIGHEST_PRECEDENCE)} 不是装饰：存量的 {@code GlobalExceptionHandler}
 * 没有 {@code basePackages} 也没有顺序声明，对 agent 控制器同样「适用」。两个 advice 都
 * 可选时，Spring 按 {@code @Order} 再按 Bean 注册顺序取第一个——不声明就等于把「agent
 * 报错会不会变成 {code,message,data} 外壳」交给扫描顺序，换机器可能就变。显式排到最前，
 * 让 agent 命名空间的错误形状只由本类决定。
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "com.simpleshop.agent")
public class AgentExceptionAdvice {

    private static final Logger log = LoggerFactory.getLogger(AgentExceptionAdvice.class);

    @ExceptionHandler(AgentException.class)
    public ResponseEntity<ApiError> handleAgent(AgentException ex) {
        return ResponseEntity.status(ex.status()).body(ex.toApiError());
    }

    /**
     * 已完成会话上再次 complete / 改清单属于幂等冲突：四键错误对象之外附带原订单引用，
     * 并带 Idempotent-Replayed 响应头。
     */
    @ExceptionHandler(AgentOrderExistsException.class)
    public ResponseEntity<AgentOrderExistsResponse> handleOrderExists(AgentOrderExistsException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .header(IdempotencyFilter.REPLAYED_HEADER, "true")
                .body(new AgentOrderExistsResponse(
                        ApiError.REQUEST_NOT_IDEMPOTENT,
                        AgentErrorCodes.ORDER_ALREADY_EXISTS,
                        ex.getMessage(),
                        null,
                        ex.order()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex) {
        String param = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(FieldError::getField)
                .map(field -> "body." + field)
                .orElse("body");
        String message = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(FieldError::getDefaultMessage)
                .orElse("invalid request body");
        return ResponseEntity.badRequest()
                .body(new ApiError(ApiError.INVALID_REQUEST, AgentErrorCodes.INVALID_PARAMS, message, param));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException ex) {
        // 只回固定文案：Jackson 的原始消息会带类名与字段路径，对调用方没有意义，还会泄露实现。
        return ResponseEntity.badRequest()
                .body(new ApiError(ApiError.INVALID_REQUEST, AgentErrorCodes.INVALID_PARAMS,
                        "request body is malformed or contains unknown fields", "body"));
    }

    /** 查询参数类型不对（例如 {@code ?page=abc}）：给 400 与参数名，而不是落到 500。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity.badRequest()
                .body(new ApiError(ApiError.INVALID_REQUEST, AgentErrorCodes.INVALID_PARAMS,
                        "parameter has an invalid value", ex.getName()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(HttpServletRequest request, Exception ex) {
        log.error("agent request failed: {} {} requestId={}", request.getMethod(), request.getRequestURI(),
                MDC.get(RequestIdFilter.MDC_KEY), ex);
        return ResponseEntity.internalServerError()
                .body(new ApiError(ApiError.PROCESSING_ERROR, AgentErrorCodes.INTERNAL_ERROR,
                        "internal error", null));
    }
}
