package com.menuloop.stats.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.menuloop.common.ScoreSerializer;
import com.menuloop.domain.enums.IngredientCategory;

import java.math.BigDecimal;
import java.util.List;

/**
 * 统计模块响应载体（契约 {@code 02} §H · v1.12.0，需求 H01–H03）。
 *
 * <p><b>所有 rate 字段必须是 JSON number（2 位小数）</b>：全局 {@code JacksonConfig}
 * 把 {@code BigDecimal} 序列化成十进制字符串，这里用字段级 {@link ScoreSerializer}
 * 覆盖，否则前端排序会退化成字符串比较（契约 03「JSON 数值类型契约」）。
 *
 * <p>数量字段（如利用率统计的批次数）是普通整数，不走 {@code BigDecimal}。
 */
public final class StatsViews {

    private StatsViews() {
    }

    /** H01 · GET /stats/ingredient-utilization。 */
    public record IngredientUtilization(
            int periodDays,
            int totalExpiringBatches,
            int consumedExpiringBatches,
            @JsonSerialize(using = ScoreSerializer.class) BigDecimal utilizationRate,
            List<CategoryUtilization> byCategory) {
    }

    /** H01 分类行；category 取 {@link IngredientCategory} 枚举名。 */
    public record CategoryUtilization(
            IngredientCategory category,
            int total,
            int consumed,
            @JsonSerialize(using = ScoreSerializer.class) BigDecimal rate) {
    }

    /** H02 · GET /stats/recipe-preference。 */
    public record RecipePreference(List<LovedRecipe> topLoved, List<DisputedRecipe> disputed) {
    }

    /** 最受欢迎菜品：loveCount >= 2。 */
    public record LovedRecipe(String recipeId, String name, int loveCount) {
    }

    /** 争议菜品：同时存在 LOVE 与 NEVER，计数为数值字段。 */
    public record DisputedRecipe(String recipeId, String name, int loveCount, int neverCount) {
    }

    /** H03 · GET /stats/decision-completion。 */
    public record DecisionCompletion(
            int totalCycles,
            int confirmedCycles,
            int restartedCycles,
            @JsonSerialize(using = ScoreSerializer.class) BigDecimal averageParticipationRate,
            @JsonSerialize(using = ScoreSerializer.class) BigDecimal highConsensusRate) {
    }
}
