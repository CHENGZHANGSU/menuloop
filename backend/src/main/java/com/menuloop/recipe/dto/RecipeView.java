package com.menuloop.recipe.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 菜品视图（契约 {@code 01} §2.5 / {@code 02} §D，需求 D01/D08）。
 *
 * <p>数量字段按铁律 6 输出<b>十进制字符串</b>：
 * {@code BigDecimal.stripTrailingZeros().toPlainString()}，与
 * {@code config/JacksonConfig.QuantitySerializer} 完全同口径。
 * Record 组件直接声明为 {@code String}，避免依赖全局序列化器的注册时机。
 */
public record RecipeView(
        String id,
        String name,
        String imageUrl,
        String description,
        Integer cookingMinutes,
        List<String> tags,
        List<IngredientLine> ingredients) {

    /** 配方行；{@code ingredientName} 由食材主数据批量查出（禁止逐条 N+1）。 */
    public record IngredientLine(
            String ingredientId,
            String ingredientName,
            String quantity,
            String unit) {
    }

    /**
     * 数量转契约字符串。{@code stripTrailingZeros()} 对 0 会留下 scale，
     * 因此显式归一成 "0"；其余用 {@code toPlainString()} 避免 "1E+3"。
     */
    public static String wire(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal normalized = value.stripTrailingZeros();
        if (normalized.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return normalized.toPlainString();
    }
}
