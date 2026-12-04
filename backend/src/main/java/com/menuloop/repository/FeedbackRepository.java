package com.menuloop.repository;

import com.menuloop.domain.enums.Rating;
import com.menuloop.domain.model.Feedback;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** 餐后评价仓储（G01–G08）。 */
public interface FeedbackRepository extends JpaRepository<Feedback, String> {

    List<Feedback> findByMealId(String mealId);

    List<Feedback> findByMealIdAndMemberId(String mealId, String memberId);

    /** 唯一键定位，用于 upsert（同一成员同一餐食菜品只一条，G01/G08）。 */
    Optional<Feedback> findByMealIdAndMemberIdAndRecipeId(String mealId, String memberId, String recipeId);

    Optional<Feedback> findByIdAndFamilyId(String id, String familyId);

    /** G08 所有权校验：评价必须同时属于本家庭与当前成员（他人 → 40301，不泄漏存在性）。 */
    Optional<Feedback> findByIdAndMemberId(String id, String memberId);

    List<Feedback> findByMemberIdOrderByCreatedAtDesc(String memberId);

    List<Feedback> findByFamilyIdOrderByCreatedAtDesc(String familyId);

    List<Feedback> findByFamilyIdAndRecipeId(String familyId, String recipeId);

    /** 家庭偏好聚合（G04）：按评分统计。 */
    long countByFamilyIdAndRecipeIdAndRating(String familyId, String recipeId, Rating rating);

    void deleteByFamilyId(String familyId);
}
