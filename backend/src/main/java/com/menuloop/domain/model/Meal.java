package com.menuloop.domain.model;

import com.menuloop.domain.enums.MealStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * 餐食（契约 {@code 01} §2.10，需求 F01/F08）。
 *
 * <p>状态机：{@code PENDING → COMPLETED}（扣库存 + 允许反馈）、
 * {@code PENDING → CANCELLED}（<b>不扣库存、不触发评价</b>）。
 *
 * <p>幂等（I10）：{@code COMPLETED} 是终态，重复 complete 直接返回首次结果，
 * 状态机保证只扣一次库存。
 */
@Entity
@Table(
        name = "meal",
        indexes = {
                @Index(name = "idx_meal_menu", columnList = "menu_id"),
                @Index(name = "idx_meal_recipe", columnList = "recipe_id"),
                @Index(name = "idx_meal_status", columnList = "status")
        }
)
public class Meal extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "menu_id", nullable = false)
    private Menu menu;

    @Column(name = "recipe_id", nullable = false, length = 40)
    private String recipeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private MealStatus status = MealStatus.PENDING;

    /** 预计用餐人数，影响食材用量（F01）。 */
    @Column(name = "expected_diners", nullable = false)
    private int expectedDiners = 1;

    /** 认领人（F10，P1）；未认领为 null，契约要求显式输出 null。 */
    @Column(name = "assignee_id", length = 40)
    private String assigneeId;

    /** 便于 F02/F09 免 join 取家庭过滤（familyId 隔离是横切铁律）。 */
    @Column(name = "family_id", nullable = false, length = 40)
    private String familyId;

    protected Meal() {
    }

    public Meal(Menu menu, String recipeId, int expectedDiners) {
        this.menu = menu;
        this.recipeId = recipeId;
        this.expectedDiners = expectedDiners;
        this.familyId = menu == null ? null : menu.getFamilyId();
        this.status = MealStatus.PENDING;
    }

    @Override
    protected String prefix() {
        return "m";
    }

    /** 只有 {@code PENDING} 可迁移；{@code COMPLETED}/{@code CANCELLED} 均为终态。 */
    public boolean isPending() {
        return this.status == MealStatus.PENDING;
    }

    /** 是否允许评价（需求 G01：仅 COMPLETED 可评价；CANCELLED → 40930）。 */
    public boolean allowsFeedback() {
        return this.status == MealStatus.COMPLETED;
    }

    public Menu getMenu() {
        return menu;
    }

    public void setMenu(Menu menu) {
        this.menu = menu;
        if (menu != null) {
            this.familyId = menu.getFamilyId();
        }
    }

    public String getRecipeId() {
        return recipeId;
    }

    public void setRecipeId(String recipeId) {
        this.recipeId = recipeId;
    }

    public MealStatus getStatus() {
        return status;
    }

    public void setStatus(MealStatus status) {
        this.status = status;
    }

    public int getExpectedDiners() {
        return expectedDiners;
    }

    public void setExpectedDiners(int expectedDiners) {
        this.expectedDiners = expectedDiners;
    }

    public String getAssigneeId() {
        return assigneeId;
    }

    public void setAssigneeId(String assigneeId) {
        this.assigneeId = assigneeId;
    }

    public String getFamilyId() {
        return familyId;
    }

    public void setFamilyId(String familyId) {
        this.familyId = familyId;
    }
}
