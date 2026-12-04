package com.menuloop.stats;

import com.menuloop.common.ScoreSerializer;
import com.menuloop.decision.ConsensusEngine;
import com.menuloop.decision.VoteResult;
import com.menuloop.domain.enums.ConsensusLevel;
import com.menuloop.domain.enums.CycleStatus;
import com.menuloop.domain.enums.IngredientCategory;
import com.menuloop.domain.enums.Rating;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Feedback;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.MealConsumption;
import com.menuloop.domain.model.MenuCycle;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.Vote;
import com.menuloop.stats.dto.StatsViews;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 统计模块的<b>纯计算</b>算子（契约 {@code 04} §20，需求 H01–H03）。
 *
 * <h3>为什么必须是纯函数</h3>
 * <p>契约 15「反假绿」要求测试直接 import 生产类。本类把 H01 利用率、H02 偏好聚合、
 * H03 完成统计抽成静态纯函数；单测传人造数据即可验证口径，不必依赖 Spring/时钟，
 * 也不复制一份逻辑。写库/查询由 {@code StatsService} 负责，本类<b>不碰</b> Repository。
 *
 * <p><b>无状态</b>：本类不持有任何可变字段，避免重蹈 {@code RecommendationEngine}
 * 早先用实例字段缓存导致的跨家庭数据泄漏（交接 §3.18）。
 */
public final class StatsCalcEngine {

    private StatsCalcEngine() {
    }

    // ==================================================================
    // §20.1 · H01 食材利用率
    // ==================================================================

    /**
     * 计算临期批次利用率（{@code 04 §20.1}）。
     *
     * <p>输入是「家庭内到期日落在窗口的批次」+「家庭内窗口内的消耗记录」+
     * 「食材主数据映射（category 来源）」。调用方已按 familyId 强制过滤（铁律 3）。
     *
     * <p><b>改哪一行会变红</b>：把 {@code consumedIds.contains(b.getId())} 改成
     * 恒 true/false，「已消耗计数」断言会红；把分类映射降级为常量，byCategory 断言会红。
     */
    public static StatsViews.IngredientUtilization ingredientUtilization(
            int periodDays,
            Collection<Batch> batches,
            Collection<MealConsumption> consumptions,
            Map<String, Ingredient> ingredients) {

        // 消耗批次 ID 集合：batchBreakdown 形如 "b_01:3;b_02:1"，只取批次 ID 部分。
        Set<String> consumedIds = new LinkedHashSet<>();
        if (consumptions != null) {
            for (MealConsumption mc : consumptions) {
                if (mc == null || mc.getBatchBreakdown() == null) {
                    continue;
                }
                for (String part : mc.getBatchBreakdown().split(";")) {
                    String id = part.strip();
                    if (id.isEmpty()) {
                        continue;
                    }
                    int colon = id.indexOf(':');
                    consumedIds.add(colon >= 0 ? id.substring(0, colon).strip() : id);
                }
            }
        }

        // 按 category 分组统计 total/consumed（批次顺序保持稳定）。
        Map<IngredientCategory, int[]> byCategory = new LinkedHashMap<>();
        int total = 0;
        int consumed = 0;
        for (Batch b : batches == null ? List.<Batch>of() : batches) {
            if (b == null) {
                continue;
            }
            Ingredient ing = ingredients == null ? null : ingredients.get(b.getIngredientId());
            IngredientCategory category = ing == null ? IngredientCategory.OTHER : ing.getCategory();
            int[] pair = byCategory.computeIfAbsent(category, k -> new int[2]);
            pair[0]++;
            total++;
            if (consumedIds.contains(b.getId())) {
                pair[1]++;
                consumed++;
            }
        }

        List<StatsViews.CategoryUtilization> rows = new ArrayList<>();
        byCategory.forEach((category, pair) -> rows.add(new StatsViews.CategoryUtilization(
                category, pair[0], pair[1], rate(pair[1], pair[0]))));
        rows.sort(Comparator.comparing(StatsViews.CategoryUtilization::category));

        return new StatsViews.IngredientUtilization(periodDays, total, consumed,
                rate(consumed, total), List.copyOf(rows));
    }

    // ==================================================================
    // §20.2 · H02 菜品偏好
    // ==================================================================

    /**
     * 统计家庭菜品偏好（{@code 04 §20.2}）。调用方已按 familyId 过滤。
     *
     * <p>与 {@code TasteFeedbackEngine.commonLikes/disputed} 规则同源（loveCount>=2 /
     * LOVE+NEVER），但输出带数值计数的独立 DTO，不代理 G04 端点（H-c）。
     *
     * <p><b>改哪一行会变红</b>：把 {@code >= 2} 改成 {@code >= 1}，topLoved 断言会红；
     * 把 disputed 条件改为只判 LOVE，争议菜品断言会红。
     */
    public static StatsViews.RecipePreference recipePreference(
            Collection<Feedback> feedbacks, Map<String, String> recipeNames) {
        Map<String, long[]> counts = new LinkedHashMap<>(); // [LOVE, NEVER]
        if (feedbacks != null) {
            for (Feedback f : feedbacks) {
                if (f == null || f.getRecipeId() == null || f.getRating() == null) {
                    continue;
                }
                long[] pair = counts.computeIfAbsent(f.getRecipeId(), k -> new long[2]);
                if (f.getRating() == Rating.LOVE) {
                    pair[0]++;
                } else if (f.getRating() == Rating.NEVER) {
                    pair[1]++;
                }
            }
        }

        List<StatsViews.LovedRecipe> loved = new ArrayList<>();
        List<StatsViews.DisputedRecipe> disputed = new ArrayList<>();
        counts.forEach((recipeId, pair) -> {
            int love = (int) pair[0];
            int never = (int) pair[1];
            String name = recipeNames == null ? null : recipeNames.get(recipeId);
            if (love >= 2) {
                loved.add(new StatsViews.LovedRecipe(recipeId, name, love));
            }
            if (love > 0 && never > 0) {
                disputed.add(new StatsViews.DisputedRecipe(recipeId, name, love, never));
            }
        });
        loved.sort(Comparator.comparingInt(StatsViews.LovedRecipe::loveCount).reversed()
                .thenComparing(StatsViews.LovedRecipe::recipeId));
        disputed.sort(Comparator.comparing(StatsViews.DisputedRecipe::recipeId));

        return new StatsViews.RecipePreference(List.copyOf(loved), List.copyOf(disputed));
    }

    // ==================================================================
    // §20.3 · H03 决策完成
    // ==================================================================

    /**
     * 计算决策完成统计（{@code 04 §20.3}）。
     *
     * @param cycles        家庭全部周期（调用方已过滤 familyId）
     * @param votersByCycle 周期 ID → 该周期去重投票成员集合
     * @param resultsByCycle 周期 ID → 已计算好的共识结果（由 {@link ConsensusEngine} 产出）
     */
    public static StatsViews.DecisionCompletion decisionCompletion(
            Collection<MenuCycle> cycles,
            Map<String, Set<String>> votersByCycle,
            Map<String, VoteResult> resultsByCycle) {

        int total = 0;
        int confirmed = 0;
        int restarted = 0;
        long participationSum = 0;
        long invitedSum = 0;
        int reviewable = 0;
        int highConsensus = 0;

        if (cycles != null) {
            for (MenuCycle cycle : cycles) {
                if (cycle == null) {
                    continue;
                }
                total++;
                if (cycle.getStatus() == CycleStatus.CONFIRMED) {
                    confirmed++;
                } else if (cycle.getStatus() == CycleStatus.RESTARTED) {
                    restarted++;
                }

                int invited = cycle.getMemberIds() == null ? 0 : cycle.getMemberIds().size();
                Set<String> voters = votersByCycle == null
                        ? Set.of() : votersByCycle.getOrDefault(cycle.getId(), Set.of());
                participationSum += voters.size();
                invitedSum += invited;

                if (isReviewable(cycle.getStatus())) {
                    reviewable++;
                    VoteResult result = resultsByCycle == null
                            ? null : resultsByCycle.get(cycle.getId());
                    if (result != null && result.items().stream()
                            .anyMatch(item -> item.consensus() == ConsensusLevel.HIGH_CONSENSUS)) {
                        highConsensus++;
                    }
                }
            }
        }

        return new StatsViews.DecisionCompletion(
                total, confirmed, restarted,
                rate(participationSum, invitedSum),
                rate(highConsensus, reviewable));
    }

    /** 非进行中周期才计入高共识率分母（{@code 04 §20.3}）。 */
    private static boolean isReviewable(CycleStatus status) {
        return status == CycleStatus.SETTLED
                || status == CycleStatus.CONFIRMED
                || status == CycleStatus.RESTARTED;
    }

    /** 比率：分母为 0 → 0.00；否则 round(numerator/denominator, 2, HALF_UP)。 */
    private static BigDecimal rate(long numerator, long denominator) {
        if (denominator == 0) {
            return ScoreSerializer.round(BigDecimal.ZERO);
        }
        return ScoreSerializer.round(
                BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), 6,
                        java.math.RoundingMode.HALF_UP));
    }
}
