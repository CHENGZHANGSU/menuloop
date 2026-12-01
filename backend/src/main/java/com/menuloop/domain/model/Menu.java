package com.menuloop.domain.model;

import com.menuloop.domain.enums.MealType;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 已确认的菜单（契约 {@code 02} §F，需求 F01）。
 *
 * <p>由 E09 管理员确认后生成；一个周期确认一个菜单，含若干 {@link Meal}。
 */
@Entity
@Table(
        name = "menu",
        indexes = {
                @Index(name = "idx_menu_family_date", columnList = "family_id,target_date"),
                @Index(name = "idx_menu_cycle", columnList = "cycle_id")
        }
)
public class Menu extends BaseEntity {

    @Column(name = "family_id", nullable = false, length = 40)
    private String familyId;

    /** 来源周期 ID。 */
    @Column(name = "cycle_id", length = 40)
    private String cycleId;

    @Column(name = "target_date", nullable = false)
    private LocalDate targetDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "meal_type", nullable = false, length = 16)
    private MealType mealType;

    @OneToMany(mappedBy = "menu", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("id ASC")
    private List<Meal> meals = new ArrayList<>();

    protected Menu() {
    }

    public Menu(String familyId, String cycleId, LocalDate targetDate, MealType mealType) {
        this.familyId = familyId;
        this.cycleId = cycleId;
        this.targetDate = targetDate;
        this.mealType = mealType;
    }

    @Override
    protected String prefix() {
        return "mn";
    }

    public void addMeal(Meal meal) {
        meal.setMenu(this);
        this.meals.add(meal);
    }

    public String getFamilyId() {
        return familyId;
    }

    public void setFamilyId(String familyId) {
        this.familyId = familyId;
    }

    public String getCycleId() {
        return cycleId;
    }

    public void setCycleId(String cycleId) {
        this.cycleId = cycleId;
    }

    public LocalDate getTargetDate() {
        return targetDate;
    }

    public void setTargetDate(LocalDate targetDate) {
        this.targetDate = targetDate;
    }

    public MealType getMealType() {
        return mealType;
    }

    public void setMealType(MealType mealType) {
        this.mealType = mealType;
    }

    public List<Meal> getMeals() {
        return meals;
    }

    public void setMeals(List<Meal> meals) {
        this.meals = meals == null ? new ArrayList<>() : meals;
    }
}
