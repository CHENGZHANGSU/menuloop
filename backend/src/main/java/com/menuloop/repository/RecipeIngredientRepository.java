package com.menuloop.repository;

import com.menuloop.domain.model.RecipeIngredient;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * 菜品配方项仓储（D01 / H03）。
 *
 * <p>H03 复用 {@code ConsensusEngine.computeResults} 时需要菜品用到的食材 ID
 * 来判定硬性否决，故按 recipeId 批量取配方，避免逐条 N+1。
 */
public interface RecipeIngredientRepository extends JpaRepository<RecipeIngredient, String> {

    List<RecipeIngredient> findByRecipeId(String recipeId);

    List<RecipeIngredient> findByRecipeIdIn(List<String> recipeIds);
}
