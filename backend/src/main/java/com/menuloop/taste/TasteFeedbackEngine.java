package com.menuloop.taste;

import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.MemoryType;
import com.menuloop.domain.enums.Rating;
import com.menuloop.domain.model.Feedback;
import com.menuloop.domain.model.TasteMemory;
import com.menuloop.feedback.dto.FeedbackViews;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 反馈 → 口味记忆的**纯计算**算子（契约 {@code 04} §19，需求 G04/G05/G10）。
 *
 * <h3>为什么必须是纯函数</h3>
 * <p>契约 15「反假绿」要求测试直接 import 生产类。本类把 §19.1 的派生判定、
 * §19.2 的家庭聚合、§19.3 的规则文本抽成静态纯函数，单测传入人造
 * {@code activeUntil} 就能证明「14 天后降权消失」（§16 #12），不必依赖时钟 mock 或 Thread.sleep。
 *
 * <p>写库/删库由 {@code feedback/FeedbackService} 负责；本类<b>不碰</b>任何 Repository。
 */
public final class TasteFeedbackEngine {

    /** 派生记忆的识别标记（04 §19.1 硬约束 2）：不加实体列，沿用 §3.3 #2 的先例。 */
    public static final String DERIVED_MARKER = FeedbackReason.TIRED_OF_IT.name();

    private TasteFeedbackEngine() {
    }

    // ==================================================================
    // §19.1 派生规则
    // ==================================================================

    /**
     * {@code 04 §19.1 derivedMemoryType}：只有 NEVER + TIRED_OF_IT 派生 TEMPORARY_DISLIKE。
     *
     * <p>普通差评（NEVER + TOO_SPICY/OTHER/...）返回 null —— G05「普通差评不自动成为永久限制」。
     */
    public static MemoryType derivedMemoryType(Rating rating, FeedbackReason reason) {
        if (rating == Rating.NEVER && reason == FeedbackReason.TIRED_OF_IT) {
            return MemoryType.TEMPORARY_DISLIKE;
        }
        return null;
    }

    /** 便捷重载：直接吃 Feedback 实体。 */
    public static MemoryType derivedMemoryType(Feedback feedback) {
        return feedback == null ? null : derivedMemoryType(feedback.getRating(), feedback.getReason());
    }

    /**
     * 既有 TEMPORARY_DISLIKE 是否由反馈派生（可安全刷新/删除）。
     *
     * <p>识别标记是 {@code reason == TIRED_OF_IT}；手动设置的同类型记忆（reason 为 null
     * 或其它值）绝不被反馈同步覆盖/删除（04 §19.1 硬约束 2）。
     */
    public static boolean isDerived(TasteMemory memory) {
        return memory != null
                && memory.getType() == MemoryType.TEMPORARY_DISLIKE
                && DERIVED_MARKER.equals(memory.getReason());
    }

    /**
     * 让 {@code existing} 记忆在 {@code today} 之后是否含有「期望的派生记忆」。
     *
     * <p><b>改哪一行会变红</b>：把 {@code isDerived(existing)} 判断删掉，#22「手动记忆不受影响」
     * 就会因为手动记忆被覆盖/删除而失败。
     */
    public static boolean shouldRefreshOrCreate(MemoryType desired, TasteMemory existing) {
        if (desired != MemoryType.TEMPORARY_DISLIKE) {
            return false;
        }
        if (existing == null) {
            return true;
        }
        return isDerived(existing);
    }

    /** 是否应删除既有派生记忆（评分/原因改成别的，或评价被解除）。 */
    public static boolean shouldRemoveDerived(MemoryType desired, TasteMemory existing) {
        return !isDerived(existing)
                ? false  // 手动记忆永远不删；null 也没东西可删
                : desired != MemoryType.TEMPORARY_DISLIKE;
    }

    // ==================================================================
    // §19.2 家庭偏好聚合
    // ==================================================================

    /**
     * commonLikes = loveCount ≥ 2 的菜品，按 loveCount 降序。
     *
     * <p>输入是家庭内全部 Feedback（调用方已按 familyId 强制过滤，铁律 3）。
     */
    public static List<FeedbackViews.CommonLike> commonLikes(Collection<Feedback> feedbacks) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Feedback f : feedbacks) {
            if (f != null && f.getRating() == Rating.LOVE) {
                counts.merge(f.getRecipeId(), 1L, Long::sum);
            }
        }
        List<FeedbackViews.CommonLike> result = new ArrayList<>();
        counts.forEach((recipeId, count) -> {
            if (count >= 2) {
                result.add(new FeedbackViews.CommonLike(recipeId, count));
            }
        });
        result.sort(Comparator.comparingLong(FeedbackViews.CommonLike::loveCount).reversed()
                .thenComparing(FeedbackViews.CommonLike::recipeId));
        return List.copyOf(result);
    }

    /**
     * disputed = 同时存在 LOVE 与 NEVER，detail 由服务端拼好（铁律 4）。
     *
     * <p><b>改哪一行会变红</b>：把 {@code > 0 && neverCount > 0} 改成 {@code >= 0}，
     * 没有 NEVER 的菜也会进 disputed；把 detail 模板改掉，文本断言会失败。
     */
    public static List<FeedbackViews.Disputed> disputed(Collection<Feedback> feedbacks) {
        Map<String, long[]> counts = new LinkedHashMap<>(); // [LOVE, NEVER]
        for (Feedback f : feedbacks) {
            if (f == null || (f.getRating() != Rating.LOVE && f.getRating() != Rating.NEVER)) {
                continue;
            }
            long[] pair = counts.computeIfAbsent(f.getRecipeId(), k -> new long[2]);
            if (f.getRating() == Rating.LOVE) {
                pair[0]++;
            } else {
                pair[1]++;
            }
        }
        List<FeedbackViews.Disputed> result = new ArrayList<>();
        counts.forEach((recipeId, pair) -> {
            if (pair[0] > 0 && pair[1] > 0) {
                result.add(new FeedbackViews.Disputed(recipeId,
                        pair[0] + " LOVE vs " + pair[1] + " NEVER"));
            }
        });
        result.sort(Comparator.comparing(FeedbackViews.Disputed::recipeId));
        return List.copyOf(result);
    }

    /**
     * 从某成员的全部评价中挑出有效评分，供 AI 规则文本使用。
     *
     * <p>「有数据」按评价总行数判定 —— 与 familyPreferences/data 是否为空同源。
     */
    public static boolean hasFeedback(Collection<Feedback> feedbacks) {
        return feedbacks != null && !feedbacks.isEmpty();
    }

    // ==================================================================
    // §19.3 AI 规则文本
    // ==================================================================

    /**
     * 无数据时的固定文案（不得编造偏好）。
     */
    public static final String NOT_ENOUGH = "Not enough feedback yet.";

    /** 规则统计文案模板：基于真实计数，不虚构「清淡/少辣」。 */
    public static String ruleBasedText(long lovesDishes, long disputedDishes) {
        return "Family loves " + lovesDishes + " dishes, "
                + disputedDishes + " dishes are disputed.";
    }

    // ==================================================================
    // 批量取名辅助（禁 N+1）
    // ==================================================================

    /** 从一批评价里收集去重的 memberId（保持首次出现顺序），供一次 findAllById 批量取名。 */
    public static Set<String> distinctMemberIds(Collection<Feedback> feedbacks) {
        Set<String> ids = new LinkedHashSet<>();
        for (Feedback f : feedbacks) {
            if (f != null && f.getMemberId() != null) {
                ids.add(f.getMemberId());
            }
        }
        return ids;
    }

    /** 从一批记忆里收集去重的 memberId（保持首次出现顺序），供一次 findAllById 批量取名。 */
    public static Set<String> distinctMemberIdsFromMemories(Collection<TasteMemory> memories) {
        Set<String> ids = new LinkedHashSet<>();
        for (TasteMemory m : memories) {
            if (m != null && m.getMemberId() != null) {
                ids.add(m.getMemberId());
            }
        }
        return ids;
    }

    /** 从一批记忆里收集去重的 recipeId（保持首次出现顺序），供一次 findAllById 批量取名。 */
    public static Set<String> distinctRecipeIds(Collection<TasteMemory> memories) {
        Set<String> ids = new LinkedHashSet<>();
        for (TasteMemory m : memories) {
            if (m != null && m.getRecipeId() != null) {
                ids.add(m.getRecipeId());
            }
        }
        return ids;
    }

    /** 把记忆列表按 memberId 分组（保序），供 takingABreak 批量装配。 */
    public static Map<String, List<TasteMemory>> groupByMember(Collection<TasteMemory> memories) {
        Map<String, List<TasteMemory>> grouped = new HashMap<>();
        for (TasteMemory m : memories) {
            grouped.computeIfAbsent(m.getMemberId(), k -> new ArrayList<>()).add(m);
        }
        return grouped;
    }
}
