package com.menuloop.repository;

import com.menuloop.domain.model.Recipe;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** 菜品仓储（D01/D08）。 */
public interface RecipeRepository extends JpaRepository<Recipe, String> {

    /**
     * 家庭菜品库 ∪ 预置库（{@code 04} §3 {@code kitchen}）。
     *
     * <p>{@code familyId IS NULL} 的是全局预置菜品。
     */
    @Query("""
            SELECT DISTINCT r FROM Recipe r
            WHERE r.familyId = :familyId OR r.familyId IS NULL
            """)
    List<Recipe> findKitchen(@Param("familyId") String familyId);

    @Query("""
            SELECT r FROM Recipe r
            WHERE r.familyId = :familyId OR r.familyId IS NULL
            """)
    Page<Recipe> findKitchenPaged(@Param("familyId") String familyId, Pageable pageable);

    @Query("""
            SELECT r FROM Recipe r
            WHERE (r.familyId = :familyId OR r.familyId IS NULL)
              AND LOWER(r.name) LIKE LOWER(CONCAT('%', :query, '%'))
            """)
    Page<Recipe> searchKitchen(@Param("familyId") String familyId,
                               @Param("query") String query,
                               Pageable pageable);

    /** 归属校验：本家庭自建 或 预置库（跨家庭 ID 一律视为无权 → 40301）。 */
    @Query("""
            SELECT COUNT(r) > 0 FROM Recipe r
            WHERE r.id = :id AND (r.familyId = :familyId OR r.familyId IS NULL)
            """)
    boolean isAccessible(@Param("id") String id, @Param("familyId") String familyId);

    List<Recipe> findByPresetTrue();
}
