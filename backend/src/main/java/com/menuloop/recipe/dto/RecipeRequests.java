package com.menuloop.recipe.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 菜品写请求（契约 {@code 02} §D · v1.8.0 D-a，需求 D01）。
 *
 * <p>{@code imageUrl} / {@code cookingMinutes} 为可选字段：
 * 缺省时保留原值（PUT）或置 {@code null}（POST）。
 * {@code ingredients} 里的数量用十进制字符串传入，服务端自行解析为
 * {@link BigDecimal} 并校验（复用 {@code 40301/40004/40005} 既有错误码，不新增）。
 */
public final class RecipeRequests {

    private RecipeRequests() {
    }

    /** 单个配方项。 */
    public record IngredientLine(String ingredientId, String quantity, String unit) {
    }

    /** POST / PUT 共用请求体；PUT 时可只传需要修改的字段。 */
    public record Write(
            String name,
            String description,
            List<String> tags,
            String imageUrl,
            Integer cookingMinutes,
            List<IngredientLine> ingredients) {
    }
}
