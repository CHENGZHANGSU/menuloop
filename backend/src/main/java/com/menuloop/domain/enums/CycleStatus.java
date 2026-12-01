package com.menuloop.domain.enums;

/**
 * 菜单周期状态机（契约 {@code 01} §1.7 / §3）。
 *
 * <pre>
 * DRAFT ──publish──> VOTING ──settle──> SETTLED ──confirm──> CONFIRMED
 *                                       └──────> RESTARTED (异常)
 * </pre>
 *
 * <p>约束：
 * <ul>
 *   <li>同一家庭同时只能有一个非终态周期（DRAFT/VOTING/SETTLED）</li>
 *   <li><b>禁止</b>从 CONFIRMED 回退</li>
 * </ul>
 */
public enum CycleStatus {
    DRAFT,
    VOTING,
    SETTLED,
    CONFIRMED,
    RESTARTED;

    /** 终态：不再允许状态迁移。 */
    public boolean isTerminal() {
        return this == CONFIRMED || this == RESTARTED;
    }

    /** 非终态：同一家庭至多一个（规则「菜单周期」）。 */
    public boolean isActive() {
        return !isTerminal();
    }
}
