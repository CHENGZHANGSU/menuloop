package com.menuloop.domain.enums;

/**
 * 库存状态（契约 {@code 01} §1.4）。
 *
 * <p><b>计算字段，不由用户直接写。</b>判定见 {@code 04} §1：
 * <pre>
 * daysLeft = dateOnly(expiryDate) - dateOnly(now)
 * daysLeft &lt;  0                  → EXPIRED
 * daysLeft &lt;= nearExpiryDays    → NEAR_EXPIRY
 * 否则                            → NORMAL
 * </pre>
 *
 * <p>铁律：{@code EXPIRED} 不得进入自动推荐（D 模块）与库存抵扣（F03）。
 */
public enum StorageStatus {
    NORMAL,
    NEAR_EXPIRY,
    EXPIRED
}
