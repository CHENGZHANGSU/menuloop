package com.menuloop.domain.enums;

/**
 * 共识分类（契约 {@code 01} §1.10，服务端计算）。
 *
 * <p>判定（{@code 04} §7，用 {@link BigDecimal} 比较，禁止 double）：
 * <ul>
 *   <li>{@code HIGH_CONSENSUS}：平均分 ≥ 1.5</li>
 *   <li>{@code DISPUTED}：0 &lt; 平均分 &lt; 1.5</li>
 *   <li>{@code NOT_RECOMMENDED}：平均分 ≤ 0（含无人投票）</li>
 *   <li>{@code EXCLUDED_HARD}：被硬性否决，不参与统计（avgScore 固定输出 0.00）</li>
 * </ul>
 */
public enum ConsensusLevel {
    HIGH_CONSENSUS,
    DISPUTED,
    NOT_RECOMMENDED,
    EXCLUDED_HARD
}
