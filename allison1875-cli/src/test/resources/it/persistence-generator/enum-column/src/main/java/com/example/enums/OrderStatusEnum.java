package com.example.enums;

/**
 * 订单状态
 *
 * @author test-author 2026-12-09
 */
public enum OrderStatusEnum {

    PENDING("PENDING", "待支付"),

    PAID("PAID", "已支付"),

    CANCELLED("CANCELLED", "已取消");

    private final String code;

    private final String title;

    OrderStatusEnum(String code, String title) {
        this.code = code;
        this.title = title;
    }

    public String getCode() {
        return code;
    }

    public String getTitle() {
        return title;
    }

}
