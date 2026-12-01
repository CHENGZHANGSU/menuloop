package com.menuloop.domain.enums;

/**
 * 批次状态（契约 {@code 01} §1.5）。
 *
 * <p>状态机：{@code ACTIVE --耗尽--> CONSUMED}，{@code ACTIVE --丢弃--> DISCARDED}。
 * 只有 {@code ACTIVE} 批次可进入可用库存池（{@code 04} §2）。
 */
public enum BatchState {
    ACTIVE,
    CONSUMED,
    DISCARDED
}
