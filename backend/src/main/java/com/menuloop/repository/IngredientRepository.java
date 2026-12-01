package com.menuloop.repository;

import com.menuloop.domain.model.Ingredient;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** 食材主数据仓储（全局共享，{@code 02} §D）。 */
public interface IngredientRepository extends JpaRepository<Ingredient, String> {

    Optional<Ingredient> findByNormalizedName(String normalizedName);

    boolean existsByNormalizedName(String normalizedName);

    Page<Ingredient> findByNameContainingIgnoreCase(String query, Pageable pageable);
}
