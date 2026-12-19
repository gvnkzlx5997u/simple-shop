package com.simpleshop.common.api;

import org.springframework.http.HttpStatus;

/**
 * 业务错误码。编号按域划分：1xxxx 账号与会话，2xxxx 类别与商品，6xxxx 订单，
 * 7xxxx 购物车与收藏，5xxxx 通用。
 *
 * <p>业务拒绝默认返回 HTTP 200 + 业务码；只有会话失效、参数错误、资源不存在和服务端错误
 * 使用对应的 HTTP 状态。新增错误码必须落在所属域内。
 *
 * <p>3xxxx（意向与交易）与 4xxxx（历史与归档）已随机制下线整段停用，码位不得复用：
 * 旧前端或旧日志里出现过这些编号，复用会让它们被误读成新语义。
 *
 * <p>6xxxx 与 7xxxx 由 B 阶段两条并行线各自追加，只追加不重排：订单占 6xxxx，
 * 购物车与收藏占 7xxxx。
 */
public enum ErrorCode {

    OK(0, "ok", HttpStatus.OK),

    // 1xxxx 账号与会话
    LOGIN_FAILED(10001, "invalid username or password", HttpStatus.OK),
    SESSION_INVALID(10002, "session invalid or expired", HttpStatus.UNAUTHORIZED),
    OLD_PASSWORD_MISMATCH(10003, "old password incorrect", HttpStatus.OK),
    PASSWORD_INVALID(10004, "password does not meet the requirements", HttpStatus.OK),
    USERNAME_TAKEN(10005, "username already taken", HttpStatus.OK),
    USERNAME_INVALID(10006, "username is invalid", HttpStatus.OK),
    ACCOUNT_INVALID(10010, "account is invalid", HttpStatus.OK),
    PHONE_INVALID(10007, "phone number is invalid", HttpStatus.OK),
    /** 10008 原为「默认交易地点非法」，阶段四删除该字段后停用，码位不复用。 */
    ACCOUNT_NOT_FOUND(10009, "account not found", HttpStatus.NOT_FOUND),
    /** 手机号是账号唯一身份锚：注册与隐式建号都不允许重复。 */
    PHONE_TAKEN(10011, "phone number already taken", HttpStatus.OK),
    /** 验证码错误、过期、已使用或尝试次数过多统一按同一业务码拒绝，避免泄露细节。 */
    VERIFICATION_CODE_INVALID(10012, "verification code is invalid or expired", HttpStatus.OK),
    VERIFICATION_CODE_TOO_FREQUENT(10013, "verification code requested too frequently", HttpStatus.OK),
    VERIFICATION_CODE_PURPOSE_INVALID(10014, "verification code purpose is invalid", HttpStatus.OK),

    // 2xxxx 类别与商品
    CATEGORY_NOT_FOUND(20001, "category not found", HttpStatus.NOT_FOUND),
    CATEGORY_NOT_LEAF(20002, "category must be a second-level category", HttpStatus.OK),
    CATEGORY_NAME_INVALID(20003, "category name is invalid", HttpStatus.OK),
    CATEGORY_NAME_DUPLICATED(20004, "category name already exists under the same parent", HttpStatus.OK),
    CATEGORY_HAS_CHILDREN(20005, "category still has child categories", HttpStatus.OK),
    CATEGORY_IN_USE(20006, "category is still referenced by goods", HttpStatus.OK),
    GOODS_NOT_FOUND(20011, "goods not found", HttpStatus.NOT_FOUND),
    GOODS_NAME_INVALID(20012, "goods name is invalid", HttpStatus.OK),
    GOODS_DESCRIPTION_INVALID(20013, "goods description is invalid", HttpStatus.OK),
    PRICE_INVALID(20014, "price is invalid", HttpStatus.OK),
    STOCK_INVALID(20015, "stock is invalid", HttpStatus.OK),
    IMAGE_INVALID(20016, "image must be JPG or PNG and not larger than 5MB", HttpStatus.OK),
    IMAGE_LIMIT_EXCEEDED(20017, "too many images", HttpStatus.OK),
    MAIN_IMAGE_REQUIRED(20018, "a main image is required before adding gallery images", HttpStatus.OK),
    GOODS_NOT_ON_SALE(20019, "goods is not on sale", HttpStatus.OK),
    /** 20020 原为「有未完成订单禁止下架/改 0」，阶段四删除该规则后停用，码位不复用。 */
    GOODS_STATUS_MISMATCH(20023, "goods status does not allow this operation", HttpStatus.OK),
    /** 20024 空缺：视频/媒体类错误占用 20025–20027，新增商品码从 20028 起，不复用停用码位。 */
    GOODS_ATTRIBUTES_INVALID(20028, "goods attributes are invalid", HttpStatus.OK),
    GOODS_SKUS_INVALID(20029, "goods variants are invalid", HttpStatus.OK),
    GOODS_SKU_NOT_FOUND(20030, "goods variant not found", HttpStatus.NOT_FOUND),
    /** 定制描述 / 售后政策：超长、含控制字符或尖括号。 */
    GOODS_CUSTOM_TEXT_INVALID(20031, "goods customization description or aftersale policy is invalid", HttpStatus.OK),
    VIDEO_INVALID(20025, "video is invalid or too large", HttpStatus.OK),
    MEDIA_INVALID(20026, "media is invalid or too large", HttpStatus.OK),
    MEDIA_TYPE_NOT_ALLOWED(20027, "media type is not allowed for this purpose", HttpStatus.OK),

    // 6xxxx 订单
    /** 订单不存在；买家操作他人订单时同样按不存在处理，避免泄露订单是否存在。 */
    ORDER_NOT_FOUND(60001, "order not found", HttpStatus.NOT_FOUND),
    /** 状态不允许该操作：跳级推进、重复推进、在终态上推进。 */
    ORDER_STATUS_INVALID(60002, "order status does not allow this operation", HttpStatus.OK),
    /** 当前状态不可取消：买家在已发货后、双方在交易完成后。 */
    ORDER_NOT_CANCELABLE(60003, "order cannot be canceled in its current status", HttpStatus.OK),
    /** 交易完成时库存不足：整单拒绝，订单停在已发货，不扣任何一行。 */
    ORDER_STOCK_SHORTAGE(60004, "insufficient stock to complete the order", HttpStatus.OK),

    // 8xxxx 地址、售后、物流、支付退款（阶段四）
    /** 地址不存在；买家操作他人地址时同样按不存在处理。 */
    ADDRESS_NOT_FOUND(80001, "address not found", HttpStatus.NOT_FOUND),
    ADDRESS_LIMIT_EXCEEDED(80002, "too many addresses", HttpStatus.OK),
    ADDRESS_FIELD_INVALID(80003, "address field is invalid", HttpStatus.OK),
    /** 下单未选地址，或所选地址已删除/不属于当前买家。 */
    ADDRESS_REQUIRED(80004, "a valid shipping address is required", HttpStatus.OK),

    // 82xxx 物流
    /** 只有已发货（含交易完成）且未取消的订单能改物流；缺承运商/单号走参数校验。 */
    LOGISTICS_NOT_EDITABLE(82002, "logistics can only be updated after shipping", HttpStatus.OK),

    // 81xxx 售后
    AFTERSALE_NOT_FOUND(81001, "aftersale not found", HttpStatus.NOT_FOUND),
    /** 售后单不处于待处理：已完成的不能再处理或取消。 */
    AFTERSALE_STATUS_INVALID(81002, "aftersale status does not allow this operation", HttpStatus.OK),
    /** 订单项不可申请售后：不存在、不属于该买家、订单未交易完成。 */
    AFTERSALE_NOT_APPLICABLE(81003, "the order item is not eligible for aftersale", HttpStatus.OK),
    AFTERSALE_REFUND_DUPLICATED(81004, "this order item has already been refunded", HttpStatus.OK),
    AFTERSALE_RESULT_REQUIRED(81005, "aftersale result is required", HttpStatus.OK),
    AFTERSALE_CONTENT_INVALID(81006, "aftersale title or description is invalid", HttpStatus.OK),
    AFTERSALE_IMAGE_LIMIT_EXCEEDED(81007, "too many aftersale images", HttpStatus.OK),

    // 83xxx 支付与退款
    PAYMENT_CHANNEL_INVALID(83001, "payment channel is invalid", HttpStatus.OK),
    /** 订单不在待支付，或已超过支付时限。 */
    PAYMENT_NOT_ALLOWED(83002, "order is not payable in its current status", HttpStatus.OK),
    /** 渠道返回失败：订单仍停在待支付，可重试。 */
    PAYMENT_FAILED(83003, "payment failed, the order is still unpaid", HttpStatus.OK),
    REFUND_FAILED(83004, "refund failed", HttpStatus.OK),

    // 7xxxx 购物车与收藏
    CART_GOODS_NOT_SELECTABLE(70001, "goods cannot be added to cart", HttpStatus.OK),
    FAVORITE_GOODS_NOT_SELECTABLE(70002, "goods cannot be added to favorites", HttpStatus.OK),
    CART_TO_FAVORITE_REJECTED(70003, "cart contains goods that cannot be moved to favorites", HttpStatus.OK),

    // 5xxxx 通用
    INTERNAL_ERROR(50000, "internal server error", HttpStatus.INTERNAL_SERVER_ERROR),
    TOO_MANY_REQUESTS(50001, "too many requests", HttpStatus.OK),
    PARAM_INVALID(50002, "missing or malformed parameter", HttpStatus.BAD_REQUEST),
    RESOURCE_NOT_FOUND(50003, "resource not found", HttpStatus.NOT_FOUND),
    METHOD_NOT_ALLOWED(50004, "method not allowed", HttpStatus.METHOD_NOT_ALLOWED),
    UNSUPPORTED_MEDIA_TYPE(50005, "unsupported media type", HttpStatus.UNSUPPORTED_MEDIA_TYPE);

    private final int code;
    private final String message;
    private final HttpStatus httpStatus;

    ErrorCode(int code, String message, HttpStatus httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    public int code() {
        return code;
    }

    public String message() {
        return message;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }
}
