package com.simpleshop.common.audit;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.simpleshop.common.auth.AuthAttributes;
import com.simpleshop.common.auth.AuthSubject;
import com.simpleshop.common.tx.AfterCommit;
import com.simpleshop.common.web.RequestIdFilter;

/**
 * 关键操作日志。
 *
 * <p>通过独立 logger 输出到单独文件，不写入业务表，也不参与事务：日志失败不影响业务。
 * 在事务内调用时推迟到提交成功后写入，回滚不会留下与数据不一致的审计记录。
 * 记录操作类型、目标对象与操作者，不记录密码、令牌或用户输入的原文。
 *
 * <p><b>收什么</b>：有业务后果、需要事后追责或对账的动作——账号、商品与类别的变更，
 * 订单状态流转，支付与退款，售后的申请与裁决。
 * <b>不收什么</b>：高频且无后果的浏览类动作（加购、收藏）。这类动作量级大，
 * 写进来只会把真正要查的事件淹掉，也白占 90 天的保留空间。
 */
@Service
public class OperationLogService {

    private static final Logger AUDIT = LoggerFactory.getLogger("com.simpleshop.audit");

    public static final String PUBLISH_GOODS = "PUBLISH_GOODS";
    public static final String UPDATE_STOCK = "UPDATE_STOCK";
    public static final String OFF_SHELF_GOODS = "OFF_SHELF_GOODS";
    public static final String UPDATE_GOODS_CATEGORY = "UPDATE_GOODS_CATEGORY";
    public static final String UPDATE_GOODS = "UPDATE_GOODS";

    public static final String CREATE_CATEGORY = "CREATE_CATEGORY";
    public static final String RENAME_CATEGORY = "RENAME_CATEGORY";
    public static final String DELETE_CATEGORY = "DELETE_CATEGORY";

    public static final String CHANGE_PASSWORD = "CHANGE_PASSWORD";

    public static final String CREATE_ORDER = "CREATE_ORDER";
    public static final String ORDER_PAY = "ORDER_PAY";
    public static final String ORDER_CONFIRM = "ORDER_CONFIRM";
    public static final String ORDER_PREPARE = "ORDER_PREPARE";
    public static final String ORDER_SHIP = "ORDER_SHIP";
    /** 成交由买家确认收货推进；旧的「卖家完成」已下线，不要恢复 ORDER_COMPLETE。 */
    public static final String ORDER_CONFIRM_RECEIPT = "ORDER_CONFIRM_RECEIPT";
    public static final String ORDER_CANCEL = "ORDER_CANCEL";
    public static final String ORDER_TIMEOUT_CANCEL = "ORDER_TIMEOUT_CANCEL";
    /** 发货前买家补/改收货地址；改动的是履约对象，需要可追溯。 */
    public static final String ORDER_UPDATE_ADDRESS = "ORDER_UPDATE_ADDRESS";

    public static final String AFTERSALE_APPLY = "AFTERSALE_APPLY";
    public static final String AFTERSALE_COMPLETE = "AFTERSALE_COMPLETE";
    public static final String AFTERSALE_CANCEL = "AFTERSALE_CANCEL";
    public static final String TARGET_AFTERSALE = "AFTERSALE";

    public static final String TARGET_GOODS = "GOODS";
    public static final String TARGET_CATEGORY = "CATEGORY";
    public static final String TARGET_ACCOUNT = "ACCOUNT";
    public static final String TARGET_ORDER = "ORDER";

    public void log(String operation, String targetType, String targetId) {
        logDeferred(operation, targetType, targetId, null);
    }

    /** {@code detail} 只放裁决方式之类的枚举值，不得包含密码、令牌或用户输入原文。 */
    public void log(String operation, String targetType, String targetId, String detail) {
        logDeferred(operation, targetType, targetId, detail);
    }

    private void logDeferred(String operation, String targetType, String targetId, String detail) {
        try {
            // 操作者必须在请求线程内捕获；afterCommit 回调执行时请求上下文可能已经变化。
            String operator = currentOperator();
            // 请求 ID 同样在这里取：排障时靠它把一条审计与一次调用的其他日志串起来。
            String requestId = MDC.get(RequestIdFilter.MDC_KEY);
            AfterCommit.run(() -> write(operation, targetType, targetId, operator, detail, requestId));
        } catch (RuntimeException ignored) {
            // 审计失败不影响业务
        }
    }

    private static void write(
            String operation, String targetType, String targetId, String operator, String detail,
            String requestId) {
        try {
            String id = requestId == null || requestId.isBlank() ? "-" : requestId;
            if (detail == null) {
                AUDIT.info("operation={} targetType={} targetId={} operator={} requestId={}",
                        operation, targetType, targetId, operator, id);
            } else {
                AUDIT.info("operation={} targetType={} targetId={} operator={} detail={} requestId={}",
                        operation, targetType, targetId, operator, detail, id);
            }
        } catch (RuntimeException ignored) {
            // 审计失败不影响业务
        }
    }

    private String currentOperator() {
        try {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                HttpServletRequest request = attributes.getRequest();
                return AuthAttributes.get(request).map(AuthSubject::auditName).orElse("unknown");
            }
        } catch (RuntimeException ignored) {
            // 脱离请求上下文时降级，审计失败不应影响业务
        }
        return "unknown";
    }
}
