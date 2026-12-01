package com.menuloop.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * 餐食消耗记录（需求 F08 / H01 食材利用统计）。
 *
 * <p>餐食完成时逐食材记录「计划消耗多少、从哪些批次扣了多少」，
 * 为 H01「临期批次消耗率」提供数据源。
 */
@Entity
@Table(
        name = "meal_consumption",
        indexes = {
                @Index(name = "idx_mc_meal", columnList = "meal_id"),
                @Index(name = "idx_mc_ingredient", columnList = "ingredient_id")
        }
)
public class MealConsumption extends BaseEntity {

    @Column(name = "meal_id", nullable = false, length = 40)
    private String mealId;

    @Column(name = "family_id", nullable = false, length = 40)
    private String familyId;

    @Column(name = "ingredient_id", nullable = false, length = 40)
    private String ingredientId;

    @Column(name = "quantity", nullable = false, precision = 18, scale = 3)
    private BigDecimal quantity;

    /** 批次扣减明细，形如 {@code "b_01:3;b_02:1"}，便于 H01 反查消耗来源。 */
    @Column(name = "batch_breakdown", length = 512)
    private String batchBreakdown;

    protected MealConsumption() {
    }

    public MealConsumption(String mealId, String familyId, String ingredientId,
                           BigDecimal quantity, String batchBreakdown) {
        this.mealId = mealId;
        this.familyId = familyId;
        this.ingredientId = ingredientId;
        this.quantity = quantity;
        this.batchBreakdown = batchBreakdown;
    }

    @Override
    protected String prefix() {
        return "mc";
    }

    public String getMealId() {
        return mealId;
    }

    public void setMealId(String mealId) {
        this.mealId = mealId;
    }

    public String getFamilyId() {
        return familyId;
    }

    public void setFamilyId(String familyId) {
        this.familyId = familyId;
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

    public String getBatchBreakdown() {
        return batchBreakdown;
    }

    public void setBatchBreakdown(String batchBreakdown) {
        this.batchBreakdown = batchBreakdown;
    }
}
