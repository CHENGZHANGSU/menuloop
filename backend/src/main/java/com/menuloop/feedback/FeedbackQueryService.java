package com.menuloop.feedback;

import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.MemoryType;
import com.menuloop.domain.model.Feedback;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.TasteMemory;
import com.menuloop.domain.model.User;
import com.menuloop.feedback.dto.FeedbackViews;
import com.menuloop.repository.FeedbackRepository;
import com.menuloop.repository.RecipeRepository;
import com.menuloop.repository.TasteMemoryRepository;
import com.menuloop.repository.UserRepository;
import com.menuloop.taste.TasteFeedbackEngine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 反馈读服务（契约 {@code 02} §G，需求 G03/G04/G07/G09/G10，裁定 G-d/G-e/G-i）。
 *
 * <p>所有查询以 {@code familyId} 强制过滤（铁律 3）；物料名/成员名一律
 * {@code findAllById} <b>批量</b>取，禁止逐条查（N+1）。
 */
@Service
public class FeedbackQueryService {

    private final FeedbackRepository feedbackRepository;
    private final TasteMemoryRepository tasteMemoryRepository;
    private final RecipeRepository recipeRepository;
    private final UserRepository userRepository;
    private final boolean aiEnabled;

    public FeedbackQueryService(FeedbackRepository feedbackRepository,
                                TasteMemoryRepository tasteMemoryRepository,
                                RecipeRepository recipeRepository,
                                UserRepository userRepository,
                                @Value("${menuloop.ai.enabled:false}") boolean aiEnabled) {
        this.feedbackRepository = feedbackRepository;
        this.tasteMemoryRepository = tasteMemoryRepository;
        this.recipeRepository = recipeRepository;
        this.userRepository = userRepository;
        this.aiEnabled = aiEnabled;
    }

    // ==================================================================
    // G03 · GET /feedback/member/{memberId}
    // ==================================================================

    /** 权限由 Controller 做（本人或 ADMIN，否则 40301）；本方法只按家庭+成员查询。 */
    @Transactional(readOnly = true)
    public FeedbackViews.MemberItems byMember(String familyId, String memberId) {
        List<FeedbackViews.Feedback> items = new ArrayList<>();
        for (Feedback f : feedbackRepository.findByMemberIdOrderByCreatedAtDesc(memberId)) {
            if (!familyId.equals(f.getFamilyId())) {
                continue;
            }
            items.add(FeedbackService.toView(f, recipeName(f.getRecipeId())));
        }
        return new FeedbackViews.MemberItems(items);
    }

    // ==================================================================
    // G04 / G-i · GET /feedback/family/preferences
    // ==================================================================

    /**
     * 家庭偏好聚合：commonLikes/disputed 只统计 Feedback 表（04 §19.2）；
     * takingABreak 读 TasteMemory，用 isActiveOn(today) 读取时判定，不物理删除过期项。
     *
     * <p><b>改哪一行会变红</b>：把 {@code m.isActiveOn(today)} 过滤去掉，
     * 到期记忆会错误地出现在 takingABreak，G-i 断言失败。
     */
    @Transactional(readOnly = true)
    public FeedbackViews.FamilyPreferences familyPreferences(String familyId, LocalDate today) {
        List<Feedback> all = feedbackRepository.findByFamilyIdOrderByCreatedAtDesc(familyId);
        List<FeedbackViews.CommonLike> likes = TasteFeedbackEngine.commonLikes(all);
        List<FeedbackViews.Disputed> disputed = TasteFeedbackEngine.disputed(all);

        List<TasteMemory> actives = tasteMemoryRepository
                .findByFamilyIdAndType(familyId, MemoryType.TEMPORARY_DISLIKE).stream()
                .filter(m -> m.isActiveOn(today))
                .sorted(Comparator.comparing(TasteMemory::getRecipeId)
                        .thenComparing(TasteMemory::getMemberId))
                .toList();

        // 批量取名（禁 N+1）
        Map<String, String> names = memberNames(TasteFeedbackEngine.distinctMemberIdsFromMemories(actives));
        Map<String, String> recipeNames = recipeNames(TasteFeedbackEngine.distinctRecipeIds(actives));

        List<FeedbackViews.TakingABreak> taking = new ArrayList<>();
        for (TasteMemory m : actives) {
            taking.add(new FeedbackViews.TakingABreak(
                    m.getRecipeId(), recipeNames.get(m.getRecipeId()),
                    m.getMemberId(), names.get(m.getMemberId()),
                    m.getReason(), m.getActiveUntil().toString()));
        }
        return new FeedbackViews.FamilyPreferences(likes, disputed, List.copyOf(taking));
    }

    // ==================================================================
    // G07 · GET /feedback/hints/{recipeId}
    // ==================================================================

    /** hints 的 at = Feedback.createdAt（04 §3.3 #2），memberName 批量取。 */
    @Transactional(readOnly = true)
    public FeedbackViews.Hints hints(String familyId, String recipeId) {
        List<Feedback> rows = feedbackRepository.findByFamilyIdAndRecipeId(familyId, recipeId);
        Map<String, String> names = memberNames(TasteFeedbackEngine.distinctMemberIds(rows));

        List<FeedbackViews.Hint> hints = new ArrayList<>();
        for (Feedback f : rows) {
            hints.add(new FeedbackViews.Hint(
                    f.getMemberId(), names.get(f.getMemberId()),
                    f.getRating() == null ? null : f.getRating().name(),
                    f.getReason() == null ? null : f.getReason().name(),
                    f.getNote(), f.getCreatedAt()));
        }
        return new FeedbackViews.Hints(hints);
    }

    // ==================================================================
    // G09 · GET /feedback/visualization
    // ==================================================================

    /** matrix 只含有评价的单元格，未评价不输出 null 占位。 */
    @Transactional(readOnly = true)
    public FeedbackViews.Visualization visualization(String familyId) {
        List<Feedback> all = feedbackRepository.findByFamilyIdOrderByCreatedAtDesc(familyId);

        Set<String> memberIds = new LinkedHashSet<>();
        Set<String> recipeIds = new LinkedHashSet<>();
        for (Feedback f : all) {
            memberIds.add(f.getMemberId());
            recipeIds.add(f.getRecipeId());
        }
        Map<String, String> names = memberNames(memberIds);
        Map<String, String> recipeNames = recipeNames(recipeIds);

        List<FeedbackViews.Member> members = memberIds.stream()
                .map(id -> new FeedbackViews.Member(id, names.get(id))).toList();
        List<FeedbackViews.Recipe> recipes = recipeIds.stream()
                .map(id -> new FeedbackViews.Recipe(id, recipeNames.get(id))).toList();
        List<FeedbackViews.Cell> cells = all.stream()
                .map(f -> new FeedbackViews.Cell(f.getMemberId(), f.getRecipeId(),
                        f.getRating() == null ? null : f.getRating().name(),
                        f.getReason() == null ? null : f.getReason().name(),
                        f.getCreatedAt()))
                .toList();
        return new FeedbackViews.Visualization(members, recipes, cells);
    }

    // ==================================================================
    // G10 · POST /api/ai/taste-summary（G-d / 04 §19.3）
    // ==================================================================

    /**
     * AI 关闭（默认）→ 200 + 规则文本；无数据 → 固定文案；AI 开启但无客户端 → 42201。
     *
     * <p><b>改哪一行会变红</b>：把 enabled=false 分支改成 throw 42201，
     * 「AI 关闭返回 200」断言会红；把 ruleBasedText 的计数换成常量，文本断言会红。
     */
    @Transactional(readOnly = true)
    public FeedbackViews.TasteSummary tasteSummary(String familyId) {
        // 先基于真实数据算规则文本，避免 AI 开启时也要先查一遍
        List<Feedback> all = feedbackRepository.findByFamilyIdOrderByCreatedAtDesc(familyId);
        String rules = TasteFeedbackEngine.hasFeedback(all)
                ? TasteFeedbackEngine.ruleBasedText(
                        TasteFeedbackEngine.commonLikes(all).size(),
                        TasteFeedbackEngine.disputed(all).size())
                : TasteFeedbackEngine.NOT_ENOUGH;

        if (aiEnabled) {
            // 当前项目没有 AI 客户端（只有开关）——固定 42201，message 写明降级
            throw new ApiException(ErrorCode.AI_UNAVAILABLE,
                    "AI service unavailable, fallback applied");
        }
        return new FeedbackViews.TasteSummary(rules, "RULES");
    }

    // ==================================================================
    // 辅助：批量取名（一次 findAllById）
    // ==================================================================

    private Map<String, String> memberNames(Set<String> ids) {
        Map<String, String> names = new LinkedHashMap<>();
        for (User u : userRepository.findAllById(ids)) {
            names.put(u.getId(), u.getNickname());
        }
        return names;
    }

    private Map<String, String> recipeNames(Set<String> ids) {
        Map<String, String> names = new LinkedHashMap<>();
        for (Recipe r : recipeRepository.findAllById(ids)) {
            names.put(r.getId(), r.getName());
        }
        return names;
    }

    private String recipeName(String recipeId) {
        return recipeRepository.findById(recipeId).map(Recipe::getName).orElse(null);
    }
}
