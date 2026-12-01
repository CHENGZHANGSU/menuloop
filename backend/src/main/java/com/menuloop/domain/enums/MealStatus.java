package com.menuloop.domain.enums;

/**
 * 餐食状态（契约 {@code 01} §1.12 / §3）。
 *
 * <pre>
 * PENDING ──complete──> COMPLETED   (扣库存 + 允许反馈)
 * PENDING ──cancel────> CANCELLED   (不扣库存 + 不允许反馈)
 * </pre>
 *
 * <p><b>禁止</b>：{@code CANCELLED} 的 Meal 触发扣减（规则「餐食取消」）。
 */
public enum MealStatus {
    PENDING,
    COMPLETED,
    CANCELLED
}
