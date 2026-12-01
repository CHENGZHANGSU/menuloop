package com.menuloop.domain.model;

import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.Rating;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * 餐后评价（契约 {@code 01} §1.13/§1.14，需求 G01/G02/G08）。
 *
 * <p>同一成员同一餐食菜品只有一条评价（唯一键），修改走更新（G08 记忆修正）。
 * 仅 {@code COMPLETED} 的餐食可评价；{@code CANCELLED} → {@code 40930}。
 */
@Entity
@Table(
        name = "feedback",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_feedback_meal_member_recipe",
                columnNames = {"meal_id", "member_id", "recipe_id"}),
        indexes = {
                @Index(name = "idx_fb_family", columnList = "family_id"),
                @Index(name = "idx_fb_recipe", columnList = "recipe_id"),
                @Index(name = "idx_fb_member", columnList = "member_id")
        }
)
public class Feedback extends BaseEntity {

    @Column(name = "family_id", nullable = false, length = 40)
    private String familyId;

    @Column(name = "meal_id", nullable = false, length = 40)
    private String mealId;

    @Column(name = "recipe_id", nullable = false, length = 40)
    private String recipeId;

    @Column(name = "member_id", nullable = false, length = 40)
    private String memberId;

    @Enumerated(EnumType.STRING)
    @Column(name = "rating", nullable = false, length = 16)
    private Rating rating;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", length = 24)
    private FeedbackReason reason;

    /** 自定义补充文本（G02 允许枚举 + 自定义）。 */
    @Column(name = "note", length = 256)
    private String note;

    protected Feedback() {
    }

    public Feedback(String familyId, String mealId, String recipeId, String memberId,
                    Rating rating, FeedbackReason reason) {
        this.familyId = familyId;
        this.mealId = mealId;
        this.recipeId = recipeId;
        this.memberId = memberId;
        this.rating = rating;
        this.reason = reason;
    }

    @Override
    protected String prefix() {
        return "fb";
    }

    public String getFamilyId() {
        return familyId;
    }

    public void setFamilyId(String familyId) {
        this.familyId = familyId;
    }

    public String getMealId() {
        return mealId;
    }

    public void setMealId(String mealId) {
        this.mealId = mealId;
    }

    public String getRecipeId() {
        return recipeId;
    }

    public void setRecipeId(String recipeId) {
        this.recipeId = recipeId;
    }

    public String getMemberId() {
        return memberId;
    }

    public void setMemberId(String memberId) {
        this.memberId = memberId;
    }

    public Rating getRating() {
        return rating;
    }

    public void setRating(Rating rating) {
        this.rating = rating;
    }

    public FeedbackReason getReason() {
        return reason;
    }

    public void setReason(FeedbackReason reason) {
        this.reason = reason;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
