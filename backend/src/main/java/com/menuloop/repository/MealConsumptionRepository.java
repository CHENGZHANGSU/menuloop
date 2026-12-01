package com.menuloop.repository;

import com.menuloop.domain.model.MealConsumption;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** 餐食消耗记录仓储（F08 / H01）。 */
public interface MealConsumptionRepository extends JpaRepository<MealConsumption, String> {

    List<MealConsumption> findByMealId(String mealId);

    List<MealConsumption> findByFamilyId(String familyId);

    void deleteByFamilyId(String familyId);
}
