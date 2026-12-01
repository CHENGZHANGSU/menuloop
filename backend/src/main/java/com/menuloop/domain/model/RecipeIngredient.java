package com.menuloop.domain.model;

import com.menuloop.domain.enums.Unit;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * 菜品配方项（契约 {@code 01} §2.5，需求 D01）。
 *
 * <p>菜品与食材通过关联表 {@code recipe_ingredient(recipeId, ingredientId, quantity, unit)} 建立。
 */
@Entity
@Table(
        name = "recipe_ingredient",
        indexes = @Index(name = "idx_recipe_ing_recipe", columnList = "recipe_id"),
        uniqueConstraints = @jakarta.persistence.UniqueConstraint(
                name = "uk_recipe_ing", columnNames = {"recipe_id", "ingredient_id", "unit"})
)
public class RecipeIngredient extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id", nullable = false)
    private Recipe recipe;

    @Column(name = "ingredient_id", nullable = false, length = 40)
    private String ingredientId;

    @Column(name = "quantity", nullable = false, precision = 18, scale = 3)
    private BigDecimal quantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "unit", nullable = false, length = 12)
    private Unit unit;

    protected RecipeIngredient() {
    }

    public RecipeIngredient(Recipe recipe, String ingredientId, BigDecimal quantity, Unit unit) {
        this.recipe = recipe;
        this.ingredientId = ingredientId;
        this.quantity = quantity;
        this.unit = unit;
    }

    @Override
    protected String prefix() {
        return "ri";
    }

    /** 换算到自身维度的基准单位后的数量（{@code 04} §10 {@code normalizedQuantity}）。 */
    public BigDecimal normalizedQuantity() {
        return quantity.multiply(unit.toBaseFactor());
    }

    public Recipe getRecipe() {
        return recipe;
    }

    public void setRecipe(Recipe recipe) {
        this.recipe = recipe;
    }

    public String getIngredientId() {
        return ingredientId;
    }

    public void setIngredientId(String ingredientId) {
        this.ingredientId = ingredientId;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
    }

    public Unit getUnit() {
        return unit;
    }

    public void setUnit(Unit unit) {
        this.unit = unit;
    }
}
