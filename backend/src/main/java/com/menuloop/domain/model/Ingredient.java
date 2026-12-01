package com.menuloop.domain.model;

import com.menuloop.domain.enums.IngredientCategory;
import com.menuloop.domain.enums.Unit;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * 食材主数据（契约 {@code 02} §D {@code GET /api/ingredients}，新增 v1.1）。
 *
 * <p><b>全局共享，非家庭私有</b>（{@code familyId} 为空）：
 * {@code UserPreferences.allergies}、{@code RecipeIngredient.ingredientId}、
 * 库存批次与采购项都引用它的 ID。
 *
 * <p>用户录入新食材时自动扩充主数据（见 InventoryService）：
 * 按 {@code normalizedName} 去重，避免 "Egg" / "egg " 产生两条主数据。
 */
@Entity
@Table(
        name = "ingredient",
        uniqueConstraints = @UniqueConstraint(name = "uk_ingredient_norm_name", columnNames = "normalized_name"),
        indexes = @Index(name = "idx_ingredient_category", columnList = "category")
)
public class Ingredient extends BaseEntity {

    /** 展示名，如 "Egg"。 */
    @Column(name = "name", nullable = false, length = 64)
    private String name;

    /** 归一化名（小写、去首尾空白、折叠内部空白），唯一约束建在此列上。 */
    @Column(name = "normalized_name", nullable = false, length = 64)
    private String normalizedName;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 24)
    private IngredientCategory category;

    /** 默认单位，用于录入表单预填与采购分组展示。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "default_unit", nullable = false, length = 12)
    private Unit defaultUnit;

    protected Ingredient() {
    }

    public Ingredient(String name, IngredientCategory category, Unit defaultUnit) {
        this.name = name;
        this.normalizedName = normalize(name);
        this.category = category;
        this.defaultUnit = defaultUnit;
    }

    /** 归一化：小写 + 去首尾空白 + 内部连续空白折叠为单空格。 */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().replaceAll("\\s+", " ").toLowerCase();
    }

    @Override
    protected String prefix() {
        return "i";
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
        this.normalizedName = normalize(name);
    }

    public String getNormalizedName() {
        return normalizedName;
    }

    public IngredientCategory getCategory() {
        return category;
    }

    public void setCategory(IngredientCategory category) {
        this.category = category;
    }

    public Unit getDefaultUnit() {
        return defaultUnit;
    }

    public void setDefaultUnit(Unit defaultUnit) {
        this.defaultUnit = defaultUnit;
    }
}
