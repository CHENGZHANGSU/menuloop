package com.menuloop.domain.enums;

/**
 * 食材类别（契约 {@code 01} §1.3）。
 *
 * <p>用于库存筛选与采购清单分组（F04）。
 */
public enum IngredientCategory {
    VEGETABLE,
    MEAT,
    SEAFOOD,
    STAPLE,
    FRUIT,
    CONDIMENT,
    DAIRY,
    OTHER
}
