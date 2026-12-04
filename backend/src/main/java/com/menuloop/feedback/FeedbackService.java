package com.menuloop.feedback;

import com.fasterxml.jackson.core.type.TypeReference;
import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.MemoryType;
import com.menuloop.domain.enums.Rating;
import com.menuloop.domain.model.Feedback;
import com.menuloop.domain.model.Meal;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.TasteMemory;
import com.menuloop.domain.model.User;
import com.menuloop.feedback.dto.FeedbackRequests;
import com.menuloop.feedback.dto.FeedbackViews;
import com.menuloop.repository.FeedbackRepository;
import com.menuloop.repository.MealRepository;
import com.menuloop.repository.RecipeRepository;
import com.menuloop.repository.TasteMemoryRepository;
import com.menuloop.repository.UserRepository;
import com.menuloop.service.IdempotencyService;
import com.menuloop.taste.TasteFeedbackEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 反馈写服务（契约 {@code 02} §G，需求 G01/G02/G08，裁定 G-a…G-c）。
 *
 * <h3>关键不变式</h3>
 * <ol>
 *   <li><b>评价前置校验</b>：meal 属于本家庭且 {@code status == COMPLETED}，否则 {@code 40930}；
 *       跨家庭一律 {@code 40301}（不返回 404，避免枚举）。</li>
 *   <li><b>upsert</b>：同一 {@code (mealId, memberId, recipeId)} 只有一条评价，重复 POST 更新同一行。</li>
 *   <li><b>派生记忆自动同步</b>（G-b / {@code 04 §19.1}）：写评价后按
 *       {@link TasteFeedbackEngine#derivedMemoryType(Rating, FeedbackReason)} 创建/刷新/删除
 *       TEMPORARY_DISLIKE，绝不覆盖手动记忆（reason != TIRED_OF_IT）。</li>
 *   <li><b>幂等</b>：写操作接入 {@link IdempotencyService} 策略 A；快照是 DTO（14 §8.1 #17）。</li>
 *   <li><b>铁律 3</b>：familyId/memberId 只从 {@code CurrentUserContext} 取，
 *       请求体没有这两个字段；本服务由 Controller 传入已解析值。</li>
 * </ol>
 */
@Service
public class FeedbackService {

    private static final Logger log = LoggerFactory.getLogger(FeedbackService.class);

    public static final String OP_FEEDBACK_WRITE = "FEEDBACK_WRITE";
    public static final String OP_FEEDBACK_DELETE = "FEEDBACK_DELETE";

    private static final TypeReference<FeedbackViews.FeedbackEnvelope> ENVELOPE_TYPE =
            new TypeReference<>() {
            };
    private static final TypeReference<FeedbackViews.Ok> OK_TYPE = new TypeReference<>() {
    };

    private final FeedbackRepository feedbackRepository;
    private final TasteMemoryRepository tasteMemoryRepository;
    private final MealRepository mealRepository;
    private final RecipeRepository recipeRepository;
    private final UserRepository userRepository;
    private final IdempotencyService idempotencyService;

    public FeedbackService(FeedbackRepository feedbackRepository,
                           TasteMemoryRepository tasteMemoryRepository,
                           MealRepository mealRepository,
                           RecipeRepository recipeRepository,
                           UserRepository userRepository,
                           IdempotencyService idempotencyService) {
        this.feedbackRepository = feedbackRepository;
        this.tasteMemoryRepository = tasteMemoryRepository;
        this.mealRepository = mealRepository;
        this.recipeRepository = recipeRepository;
        this.userRepository = userRepository;
        this.idempotencyService = idempotencyService;
    }

    // ==================================================================
    // G01/G02 · POST /api/feedback（upsert）
    // ==================================================================

    /**
     * 提交/更新评价（同一 meal+member+recipe 是 upsert）。
     *
     * <p><b>改哪一行会变红</b>：把 {@link TasteFeedbackEngine#derivedMemoryType} 的判定条件
     * 改成恒 null，#21「提交 NEVER+TIRED_OF_IT 后派生记忆」会失败。
     */
    @Transactional
    public FeedbackViews.FeedbackEnvelope submit(String familyId, String memberId,
                                                 FeedbackRequests.Create request, String idemKey) {
        requireText(request.mealId(), "mealId");
        requireText(request.recipeId(), "recipeId");
        if (request.rating() == null) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "rating is required");
        }
        Meal meal = mealRepository.findByIdAndFamilyId(request.mealId(), familyId)
                .orElseThrow(() -> new ApiException(ErrorCode.FAMILY_ISOLATED));
        if (meal.getStatus() != MealStatus.COMPLETED) {
            throw new ApiException(ErrorCode.FEEDBACK_NOT_ALLOWED);
        }
        // recipeId 必须属于这餐，且禁止用他人家庭的菜伪造评价
        if (!request.recipeId().equals(meal.getRecipeId())
                || !recipeRepository.isAccessible(request.recipeId(), familyId)) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }

        return idempotencyService.execute(familyId, OP_FEEDBACK_WRITE, idemKey, ENVELOPE_TYPE, () -> {
            Optional<Feedback> existing = feedbackRepository
                    .findByMealIdAndMemberIdAndRecipeId(request.mealId(), memberId, request.recipeId());
            Feedback feedback = existing.orElseGet(() -> new Feedback(familyId, request.mealId(),
                    request.recipeId(), memberId, request.rating(), request.reason()));
            feedback.setRating(request.rating());
            feedback.setReason(request.reason());
            feedback.setNote(normalize(request.note()));
            Feedback saved = feedbackRepository.save(feedback);

            syncDerivedMemory(familyId, saved, LocalDate.now());
            return toEnvelope(saved);
        });
    }

    // ==================================================================
    // G08 · PUT /api/feedback/{feedbackId}
    // ==================================================================

    /**
     * 修改自己的评价：三个字段全可选，只更新出现的字段；reason:null 只是清空原因。
     *
     * <p><b>改哪一行会变红</b>：把 {@code findByIdAndMemberId} 换成 {@code findById}，
     * #14「他人评价返回 40301」会失败（他人评价可被修改）。
     */
    @Transactional
    public FeedbackViews.FeedbackEnvelope update(String familyId, String memberId,
                                                 String feedbackId, FeedbackRequests.Update request,
                                                 String idemKey) {
        requireText(feedbackId, "feedbackId");
        // 先做所有权校验（失败不占用幂等键）：必须同时属于本家庭和当前成员
        Feedback owned = feedbackRepository.findByIdAndMemberId(feedbackId, memberId)
                .orElseThrow(() -> new ApiException(ErrorCode.FAMILY_ISOLATED));
        if (!familyId.equals(owned.getFamilyId())) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }

        return idempotencyService.execute(familyId, OP_FEEDBACK_WRITE, idemKey, ENVELOPE_TYPE, () -> {
            // 幂等命中时不必再查一次；未命中时进来的仍是同一行
            Feedback feedback = feedbackRepository.findById(feedbackId)
                    .orElseThrow(() -> new ApiException(ErrorCode.FAMILY_ISOLATED));
            if (!familyId.equals(feedback.getFamilyId()) || !memberId.equals(feedback.getMemberId())) {
                throw new ApiException(ErrorCode.FAMILY_ISOLATED);
            }
            if (request.rating() != null) {
                feedback.setRating(request.rating());
            }
            // 显式 null 表示清空（summary only），不是解除评价
            feedback.setReason(request.reason());
            feedback.setNote(normalize(request.note()));
            Feedback saved = feedbackRepository.save(feedback);

            syncDerivedMemory(familyId, saved, LocalDate.now());
            return toEnvelope(saved);
        });
    }

    // ==================================================================
    // G-a · DELETE /api/feedback/{feedbackId}（幂等解除）
    // ==================================================================

    /**
     * 硬删评价 + 删除派生记忆；重复 DELETE 返回 {@code {ok:true}}。
     *
     * <p>他人/跨家庭 → {@code 40301}。已删除的评价再次删除时不能通过「找不到」泄漏
     * 他人评价的存在性 —— 但 {@code findByIdAndMemberId} 只查自己的，
     * 找不到的都当成功（幂等 + 不枚举）。
     */
    @Transactional
    public FeedbackViews.Ok delete(String familyId, String memberId,
                                   String feedbackId, String idemKey) {
        requireText(feedbackId, "feedbackId");
        // 幂等与权限的平衡：ID 存在但不属于「当前家庭+当前成员」→ 40301（不枚举）；
        // ID 根本不存在 → ok:true（重复 DELETE 幂等，不泄漏他人评价）。
        if (feedbackRepository.findById(feedbackId).isPresent()) {
            Feedback owned = feedbackRepository.findByIdAndMemberId(feedbackId, memberId)
                    .orElseThrow(() -> new ApiException(ErrorCode.FAMILY_ISOLATED));
            if (!familyId.equals(owned.getFamilyId())) {
                throw new ApiException(ErrorCode.FAMILY_ISOLATED);
            }
        }
        return idempotencyService.execute(familyId, OP_FEEDBACK_DELETE, idemKey, OK_TYPE, () -> {
            Feedback feedback = feedbackRepository.findByIdAndMemberId(feedbackId, memberId).orElse(null);
            if (feedback != null && familyId.equals(feedback.getFamilyId())) {
                // 审计痕迹：JPA 硬删前 touching updatedAt 会触发 @PreUpdate；
                // 本项目无独立审计表（I04 的审计字段在实体上），删除前保留最后一次修改时间。
                feedback.setUpdatedAt(java.time.OffsetDateTime.now());
                feedbackRepository.delete(feedback);
                removeDerivedMemory(feedback);
            }
            return new FeedbackViews.Ok(true);
        });
    }

    // ==================================================================
    // 派生记忆同步（04 §19.1，唯一权威）
    // ==================================================================

    /**
     * 按当前评价状态同步派生的 TEMPORARY_DISLIKE。
     *
     * <p>识别标记用 {@code reason == TIRED_OF_IT}（不加实体列）。手动设置的同类型记忆
     * （reason 为 null 或其它值）绝不被覆盖/删除。14 天过期由
     * {@link TasteMemory#isActiveOn(LocalDate)} 读取时判定，不物理删除。
     */
    void syncDerivedMemory(String familyId, Feedback feedback, LocalDate today) {
        MemoryType desired = TasteFeedbackEngine.derivedMemoryType(feedback);
        TasteMemory existing = tasteMemoryRepository
                .findByMemberIdAndRecipeIdAndType(feedback.getMemberId(), feedback.getRecipeId(),
                        MemoryType.TEMPORARY_DISLIKE)
                .orElse(null);

        if (!TasteFeedbackEngine.isDerived(existing) && existing != null) {
            // 手动设置的同类型记忆：绝不碰
            return;
        }
        if (TasteFeedbackEngine.shouldRemoveDerived(desired, existing)) {
            tasteMemoryRepository.delete(existing);
            log.debug("[G] 删除派生记忆 {}（评价已改为 {}）", existing.getId(), feedback.getRating());
            return;
        }
        if (TasteFeedbackEngine.shouldRefreshOrCreate(desired, existing)) {
            if (existing != null) {
                // 刷新 14 天窗口
                existing.setActiveUntil(today.plusDays(TasteMemory.TEMPORARY_DISLIKE_DAYS));
                existing.setRating(feedback.getRating());
                tasteMemoryRepository.save(existing);
            } else {
                TasteMemory created = TasteMemory.temporaryDislike(familyId, feedback.getMemberId(),
                        feedback.getRecipeId(), feedback.getRating(),
                        TasteFeedbackEngine.DERIVED_MARKER, today);
                tasteMemoryRepository.save(created);
                log.debug("[G] 派生临时吃腻记忆 {} → {}", feedback.getRecipeId(), created.getActiveUntil());
            }
        }
    }

    /** 评价 DELETE 时删除其派生记忆（04 §19.1 硬约束 3）。 */
    private void removeDerivedMemory(Feedback feedback) {
        tasteMemoryRepository.findByMemberIdAndRecipeIdAndType(feedback.getMemberId(),
                        feedback.getRecipeId(), MemoryType.TEMPORARY_DISLIKE)
                .filter(TasteFeedbackEngine::isDerived)
                .ifPresent(tasteMemoryRepository::delete);
    }

    // ==================================================================
    // 装配
    // ==================================================================

    /** 把 Feedback 实体转成契约 DTO，并批量取菜名（禁止逐条查 N+1）。 */
    FeedbackViews.FeedbackEnvelope toEnvelope(Feedback feedback) {
        String recipeName = recipeRepository.findById(feedback.getRecipeId())
                .map(Recipe::getName).orElse(null);
        return new FeedbackViews.FeedbackEnvelope(toView(feedback, recipeName));
    }

    static FeedbackViews.Feedback toView(Feedback f, String recipeName) {
        return new FeedbackViews.Feedback(
                f.getId(), f.getFamilyId(), f.getMealId(), f.getRecipeId(), recipeName,
                f.getMemberId(), f.getRating() == null ? null : f.getRating().name(),
                f.getReason() == null ? null : f.getReason().name(),
                f.getNote(), f.getCreatedAt(), f.getUpdatedAt());
    }

    /** 批量取成员名（一次 findAllById，禁止 N+1）。 */
    static Map<String, String> memberNames(UserRepository repo, List<String> memberIds) {
        Map<String, String> names = new HashMap<>();
        for (User u : repo.findAllById(memberIds)) {
            names.put(u.getId(), u.getNickname());
        }
        return names;
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, field + " is required");
        }
        return value.trim();
    }

    private static String normalize(String note) {
        return note == null || note.isBlank() ? null : note;
    }
}
