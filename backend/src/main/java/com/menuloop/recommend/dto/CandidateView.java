package com.menuloop.recommend.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.menuloop.common.ScoreSerializer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 候选菜品视图（契约 {@code 01} §2.6，需求 D02–D07）。
 *
 * <p><b>{@code matchScore} 必须是 JSON number（2 位小数）</b>：
 * 字段级 {@link JsonSerialize} 覆盖全局「BigDecimal → 字符串」规则。
 * 若漏掉此注解，前端 {@code typeof matchScore === 'number'} 判定失败，
 * 且排序退化为字符串比较（契约 03「JSON 数值类型契约」）。
 */
public record CandidateView(
        String recipeId,
        String name,
        String imageUrl,
        @JsonSerialize(using = ScoreSerializer.class) BigDecimal matchScore,
        List<String> reasons,
        List<UsableIngredient> usableIngredients,
        List<MissingIngredient> missingIngredients,
        List<MemoryHint> memoryHints) {

    /** 已覆盖的食材行。 */
    public record UsableIngredient(
            String ingredientId,
            String ingredientName,
            String coveredQuantity,
            String unit) {
    }

    /** 缺口食材行。 */
    public record MissingIngredient(
            String ingredientId,
            String ingredientName,
            String missingQuantity,
            String unit) {
    }

    /** 影响推荐的历史评价。 */
    public record MemoryHint(
            String memberId,
            String rating,
            String reason,
            OffsetDateTime at) {
    }
}
