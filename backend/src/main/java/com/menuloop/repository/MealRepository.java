package com.menuloop.repository;

import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.model.Meal;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** 餐食仓储（F01/F08）。 */
public interface MealRepository extends JpaRepository<Meal, String> {

    List<Meal> findByMenuId(String menuId);

    /** 归属校验：餐食必须属于本家庭，否则视为无权（40301）。 */
    Optional<Meal> findByIdAndFamilyId(String id, String familyId);

    List<Meal> findByFamilyIdAndStatus(String familyId, MealStatus status);

    /** 近期已完成餐食（{@code 04} §5 重复惩罚：近 7 天同菜品完成次数）。 */
    List<Meal> findByFamilyIdAndRecipeIdAndStatus(String familyId, String recipeId, MealStatus status);

    void deleteByFamilyId(String familyId);
}
