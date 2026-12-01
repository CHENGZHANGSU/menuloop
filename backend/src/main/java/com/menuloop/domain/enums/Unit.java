package com.menuloop.domain.enums;

import java.math.BigDecimal;

/**
 * 计量单位白名单（契约 {@code 03} §「校验规则」/「单位换算白名单」）。
 *
 * <p><b>只允许同维度换算</b>（规则「单位换算」）：
 * <ul>
 *   <li>质量 {@link Dimension#MASS}：{@code g} ↔ {@code kg}（1 kg = 1000 g）</li>
 *   <li>体积 {@link Dimension#VOLUME}：{@code ml} ↔ {@code L}（1 L = 1000 ml）</li>
 *   <li>其余单位（{@code pc}/{@code pack}/{@code bunch}/{@code tbsp}/{@code tsp}）<b>不换算</b>，
 *       各自独立成维度，跨维度时置 {@code unitNeedsConfirm: true} 要求用户确认</li>
 * </ul>
 *
 * <p>换算方向恒为「本单位 → 该维度基准单位」，见 {@link #toBaseFactor()}。
 */
public enum Unit {

    G(Dimension.MASS, "1"),
    KG(Dimension.MASS, "1000"),

    ML(Dimension.VOLUME, "1"),
    L(Dimension.VOLUME, "1000"),

    PC(Dimension.COUNT_PC, "1"),
    PACK(Dimension.COUNT_PACK, "1"),
    BUNCH(Dimension.COUNT_BUNCH, "1"),
    TBSP(Dimension.COUNT_TBSP, "1"),
    TSP(Dimension.COUNT_TSP, "1");

    /**
     * 维度。同维度内才允许换算合并（{@code 04} §10 的分组键是 {@code (ingredientId, dimension)}）。
     *
     * <p>计数类单位刻意<b>各自独立成维度</b>：契约明确 {@code pc}/{@code pack}/{@code bunch}/
     * {@code tbsp}/{@code tsp} 互不换算，若归为同一维度会导致「1 pack = 1 pc」的错误合并。
     */
    public enum Dimension {
        MASS,
        VOLUME,
        COUNT_PC,
        COUNT_PACK,
        COUNT_BUNCH,
        COUNT_TBSP,
        COUNT_TSP;

        /**
         * 该维度的基准单位（{@code 04} §10 的 {@code baseUnitOf(dimension)}）。
         *
         * <p>质量 → {@code g}，体积 → {@code ml}，计数类 → 自身。
         */
        public Unit baseUnit() {
            return switch (this) {
                case MASS -> G;
                case VOLUME -> ML;
                case COUNT_PC -> PC;
                case COUNT_PACK -> PACK;
                case COUNT_BUNCH -> BUNCH;
                case COUNT_TBSP -> TBSP;
                case COUNT_TSP -> TSP;
            };
        }
    }

    private final Dimension dimension;
    private final BigDecimal toBaseFactor;

    Unit(Dimension dimension, String factor) {
        this.dimension = dimension;
        this.toBaseFactor = new BigDecimal(factor);
    }

    public Dimension dimension() {
        return dimension;
    }

    /** 换算到该维度基准单位的乘数：{@code kg → 1000}，{@code g → 1}。 */
    public BigDecimal toBaseFactor() {
        return toBaseFactor;
    }

    /** 宽松解析，非法值返回 {@code null}（调用方负责抛 {@code 40005 Invalid unit}）。 */
    public static Unit parseOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /** 契约要求的对外字符串（大小写敏感：{@code g},{@code kg},{@code ml},{@code L},...）。 */
    public String wire() {
        return switch (this) {
            case G -> "g";
            case KG -> "kg";
            case ML -> "ml";
            case L -> "L";
            case PC -> "pc";
            case PACK -> "pack";
            case BUNCH -> "bunch";
            case TBSP -> "tbsp";
            case TSP -> "tsp";
        };
    }
}
