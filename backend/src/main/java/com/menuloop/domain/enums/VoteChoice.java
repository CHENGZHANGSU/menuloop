package com.menuloop.domain.enums;

import java.math.BigDecimal;

/**
 * 投票选择与计分（契约 {@code 01} §1.8 / {@code 04} §7）。
 *
 * <p>计分：{@code WANT=+2}、{@code OKAY=+1}、{@code NO=-1}（规则「普通投票」）。
 * 分数固定为整数，用 {@link BigDecimal} 承载以配合平均分的 HALF_UP 舍入。
 */
public enum VoteChoice {
    WANT(2),
    OKAY(1),
    NO(-1);

    private final int score;

    VoteChoice(int score) {
        this.score = score;
    }

    public int score() {
        return score;
    }

    public BigDecimal scoreDecimal() {
        return BigDecimal.valueOf(score);
    }
}
