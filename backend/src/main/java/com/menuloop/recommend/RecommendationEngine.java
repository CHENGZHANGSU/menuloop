package com.menuloop.recommend;

import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.common.ScoreSerializer;
import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.MemoryType;
import com.menuloop.domain.enums.Rating;
import com.menuloop.domain.enums.Scene;
import com.menuloop.domain.enums.StorageStatus;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.Meal;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.RecipeIngredient;
import com.menuloop.domain.model.TasteMemory;
import com.menuloop.domain.model.User;
import com.menuloop.domain.model.UserPreferences;
import com.menuloop.inventory.ExpiryCalculator;
import com.menuloop.recipe.RecipeService;
import com.menuloop.recipe.dto.RecipeView;
import com.menuloop.recommend.dto.CandidateView;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.MealRepository;
import com.menuloop.repository.RecipeRepository;
import com.menuloop.repository.TasteMemoryRepository;
import com.menuloop.repository.UserPreferencesRepository;
import com.menuloop.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 候选菜单规则引擎（契约 {@code 04} §3 / §3.1 / §3.2 / §3.3，需求 D02–D07）。
 *
 * <h3>五条不可妥协的约束</h3>
 * <ol>
 *   <li><b>顺序：先硬过滤，后打分</b>。硬过滤 = 成员过敏 ∪ 长期忌口（D05）+ 食材安全
 *       （池无法覆盖、只能靠 EXPIRED/DISCARDED 满足的食材）。</li>
 *   <li><b>临期判定只走 {@link ExpiryCalculator#statusOf(LocalDate, LocalDate)}</b>，
 *       本类不出现任何 {@code ChronoUnit.DAYS.between}（契约 14 §2）。</li>
 *   <li><b>全程 BigDecimal，禁止 double 中间运算</b>；{@code matchScore = clamp(score,0,1)*100}
 *       经 {@link ScoreSerializer#round} 输出 2 位小数。</li>
 *   <li><b>{@code familyId} 由调用方从 {@code CurrentUserContext.requireFamilyId()} 取</b>，
 *       成员跨家庭一律 {@code 40301}（契约 03 不区分「不存在」与「别人的」）。</li>
 *   <li><b>D07 无状态重算</b>：客户端回传 recipeIds，服务端完整重跑 systemHard + 食材安全，
 *       被剔除的进 {@code excluded}，最终为空抛 {@code 40904}（契约 02 v1.8.0 D-b）。</li>
 * </ol>
 *
 * <p><b>可测性</b>：所有接受 {@code LocalDate today} 的公开方法都是纯输入，
 * 单测直接传入第 14/15 天即可证明「吃腻惩罚消失」，不依赖 {@code Thread.sleep} 或时钟 mock。
 */
@Service
public class RecommendationEngine {

    private static final Logger log = LoggerFactory.getLogger(RecommendationEngine.class);

    // 04 §3 权重
    private static final BigDecimal W_EXPIRING = new BigDecimal("0.35");
    private static final BigDecimal W_COVERAGE = new BigDecimal("0.30");
    private static final BigDecimal W_TASTE = new BigDecimal("0.25");
    private static final BigDecimal W_REPEAT = new BigDecimal("0.15");
    private static final BigDecimal W_FATIGUE = new BigDecimal("0.20");
    private static final BigDecimal W_CLEARANCE = new BigDecimal("0.20");
    private static final BigDecimal QUICK_FULL = new BigDecimal("0.20");
    private static final BigDecimal QUICK_MIN_MINUTES = new BigDecimal("10");
    private static final BigDecimal QUICK_MAX_MINUTES = new BigDecimal("30");

    private static final int MIN_CANDIDATES = 3;
    private static final int MAX_CANDIDATES = 8;

    private final RecipeRepository recipeRepository;
    private final BatchRepository batchRepository;
    private final UserRepository userRepository;
    private final UserPreferencesRepository preferencesRepository;
    private final TasteMemoryRepository tasteMemoryRepository;
    private final MealRepository mealRepository;
    private final IngredientRepository ingredientRepository;
    private final ExpiryCalculator expiryCalculator;
    private final RecipeService recipeService;

    public RecommendationEngine(RecipeRepository recipeRepository,
                                BatchRepository batchRepository,
                                UserRepository userRepository,
                                UserPreferencesRepository preferencesRepository,
                                TasteMemoryRepository tasteMemoryRepository,
                                MealRepository mealRepository,
                                IngredientRepository ingredientRepository,
                                ExpiryCalculator expiryCalculator,
                                RecipeService recipeService) {
        this.recipeRepository = recipeRepository;
        this.batchRepository = batchRepository;
        this.userRepository = userRepository;
        this.preferencesRepository = preferencesRepository;
        this.tasteMemoryRepository = tasteMemoryRepository;
        this.mealRepository = mealRepository;
        this.ingredientRepository = ingredientRepository;
        this.expiryCalculator = expiryCalculator;
        this.recipeService = recipeService;
    }

    // ==================================================================
    // 对外结果类型
    // ==================================================================

    /** 被硬过滤剔除的菜品及原因。 */
    public record Excluded(String recipeId, String reason) {
    }

    /** POST /api/recommendations/generate 结果。 */
    public record GenerationResult(List<CandidateView> candidates,
                                   OffsetDateTime generatedAt,
                                   boolean usedAi,
                                   boolean shortfall,
                                   List<Excluded> excluded) {
    }

    /** PUT /api/recommendations/candidates 结果。 */
    public record AdjustmentResult(List<CandidateView> candidates, List<Excluded> excluded) {
    }

    /** 单菜评分明细（供单测直接断言，避免测试复制公式）。 */
    public record Scored(Recipe recipe,
                         BigDecimal score,
                         BigDecimal matchScore,
                         BigDecimal normalizedExpiringUsed,
                         BigDecimal coverage,
                         BigDecimal tasteScore,
                         BigDecimal repeatPenalty,
                         BigDecimal fatiguePenalty,
                         List<String> reasons,
                         List<CandidateView.UsableIngredient> usable,
                         List<CandidateView.MissingIngredient> missing,
                         List<CandidateView.MemoryHint> memoryHints,
                         CandidateView view) {
    }

    // ==================================================================
    // D02–D06 · 生成
    // ==================================================================

    /**
     * 生成候选集。
     *
     * @param today 服务器当前日期；由 Controller 取 {@code LocalDate.now()}，测试显式传入
     */
    @Transactional(readOnly = true)
    public GenerationResult generate(String familyId, LocalDate targetDate,
                                     String mealTypeRaw, List<String> memberIds,
                                     String sceneRaw, LocalDate today) {
        if (memberIds == null || memberIds.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS);
        }
        Scene scene = resolveScene(sceneRaw);

        List<User> members = loadMembers(familyId, memberIds);
        Context ctx = buildContext(familyId, members, today);

        List<Recipe> kitchen = recipeRepository.findKitchen(familyId);
        List<Scored> scored = new ArrayList<>();
        List<Excluded> excluded = new ArrayList<>();
        for (Recipe recipe : kitchen) {
            String hardReason = hardFilterReason(recipe, ctx);
            if (hardReason != null) {
                excluded.add(new Excluded(recipe.getId(), hardReason));
                log.debug("[Recommend] 菜品 {} 被硬过滤：{}", recipe.getId(), hardReason);
                continue;
            }
            scored.add(evaluate(recipe, ctx, scene, today));
        }

        scored.sort(SCORE_ORDER);
        // v1.8.0 D-e：n = clamp(memberIds.size, 3, 8)
        int n = Math.max(MIN_CANDIDATES, Math.min(MAX_CANDIDATES, memberIds.size()));
        List<Scored> selected = scored.size() <= n ? scored : scored.subList(0, n);
        List<CandidateView> candidates = selected.stream().map(Scored::view).toList();

        return new GenerationResult(candidates, OffsetDateTime.now(), false,
                candidates.size() < MIN_CANDIDATES, List.copyOf(excluded));
    }

    // ==================================================================
    // D07 · 手工调整（无状态重算）
    // ==================================================================

    /**
     * PUT /api/recommendations/candidates。
     *
     * <p>请求没有 memberIds，因此硬过滤采用<b>家庭全体成员</b>的饮食限制
     * ——这是最保守也最安全的口径：手工加入的菜不能绕过任何人的过敏/忌口。
     *
     * <p>跨家庭或不存在（含预置库之外的他人菜）的 recipeId 直接 {@code 40301}，
     * 不返回 404 也不静默丢弃（契约 03 / 04 §16 #14）。
     */
    @Transactional(readOnly = true)
    public AdjustmentResult adjust(String familyId, List<String> recipeIds, LocalDate today) {
        if (recipeIds == null || recipeIds.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS);
        }
        List<User> members = userRepository.findByFamilyIdOrderByCreatedAtAsc(familyId);
        if (members.isEmpty()) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        Context ctx = buildContext(familyId, members, today);

        List<Scored> scored = new ArrayList<>();
        List<Excluded> excluded = new ArrayList<>();
        // 去重，保留客户端顺序
        Set<String> seen = new LinkedHashSet<>();
        for (String recipeId : recipeIds) {
            if (recipeId == null || !seen.add(recipeId)) {
                continue;
            }
            Recipe recipe = recipeRepository.findById(recipeId).orElse(null);
            if (recipe == null) {
                throw new ApiException(ErrorCode.FAMILY_ISOLATED);
            }
            // 跨家庭：祖先校验（预置菜 familyId=null 对所有家庭可访问）
            if (recipe.getFamilyId() != null && !familyId.equals(recipe.getFamilyId())) {
                throw new ApiException(ErrorCode.FAMILY_ISOLATED);
            }
            String hardReason = hardFilterReason(recipe, ctx);
            if (hardReason != null) {
                excluded.add(new Excluded(recipe.getId(), hardReason));
                log.info("[Recommend] D07 手工加入的菜品 {} 被第二道防线剔除：{}", recipe.getId(), hardReason);
                continue;
            }
            scored.add(evaluate(recipe, ctx, Scene.NORMAL, today));
        }

        if (scored.isEmpty()) {
            throw new ApiException(ErrorCode.NO_VALID_CANDIDATES);
        }
        scored.sort(SCORE_ORDER);
        return new AdjustmentResult(
                scored.stream().map(Scored::view).toList(), List.copyOf(excluded));
    }

    // ==================================================================
    // 公开的可测算子（04 §3 公式的直接实现，测试不必复制）
    // ==================================================================

    /** {@code 04 §3.1 quicknessBonus}。 */
    public static BigDecimal quicknessBonus(Integer cookingMinutes) {
        if (cookingMinutes == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal minutes = BigDecimal.valueOf(cookingMinutes);
        if (minutes.compareTo(QUICK_MIN_MINUTES) <= 0) {
            return QUICK_FULL;
        }
        if (minutes.compareTo(QUICK_MAX_MINUTES) >= 0) {
            return BigDecimal.ZERO;
        }
        return QUICK_FULL.multiply(QUICK_MAX_MINUTES.subtract(minutes))
                .divide(QUICK_MAX_MINUTES.subtract(QUICK_MIN_MINUTES), 6, RoundingMode.HALF_UP);
    }

    /** {@code clamp(x, 0, 1)}，全程 BigDecimal。 */
    public static BigDecimal clamp01(BigDecimal value) {
        if (value == null || value.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return BigDecimal.ONE;
        }
        return value;
    }

    /** {@code matchScore = clamp(score,0,1) * 100}，2 位小数。 */
    public static BigDecimal toMatchScore(BigDecimal score) {
        return ScoreSerializer.round(clamp01(score).multiply(BigDecimal.valueOf(100)));
    }

    /**
     * {@code 04 §3.2 tasteScoreOf}：type 优先，rating 仅在无 dislike 类型时计入。
     *
     * <p>§4 的旧版「type 与 rating 并列 push」已作废（v1.8.0 D-c）。
     */
    public static BigDecimal tasteScoreOf(Collection<TasteMemory> memories, LocalDate today) {
        List<BigDecimal> scores = new ArrayList<>();
        for (TasteMemory m : memories) {
            if (m == null || !m.isActiveOn(today)) {
                continue; // TEMPORARY_DISLIKE 过期后不再计入（04 §16 #12）
            }
            if (m.getType() == MemoryType.PERMANENT_RESTRICTION) {
                return BigDecimal.ZERO;
            }
            if (m.getType() == MemoryType.LONG_TERM_DISLIKE) {
                scores.add(new BigDecimal("0.1"));
                continue;
            }
            if (m.getType() == MemoryType.TEMPORARY_DISLIKE) {
                scores.add(new BigDecimal("0.3"));
                continue;
            }
            if (m.getRating() == Rating.LOVE) {
                scores.add(BigDecimal.ONE);
            } else if (m.getRating() == Rating.OKAY) {
                scores.add(new BigDecimal("0.6"));
            }
        }
        if (scores.isEmpty()) {
            return new BigDecimal("0.5");
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal s : scores) {
            sum = sum.add(s);
        }
        return sum.divide(BigDecimal.valueOf(scores.size()), 6, RoundingMode.HALF_UP);
    }

    /** {@code 04 §6 fatiguePenaltyOf}：active TEMPORARY_DISLIKE 成员数 / 成员数。 */
    public static BigDecimal fatiguePenaltyOf(Collection<TasteMemory> memories,
                                              int memberCount, LocalDate today) {
        if (memberCount <= 0) {
            return BigDecimal.ZERO;
        }
        long hits = 0;
        for (TasteMemory m : memories) {
            if (m != null && m.getType() == MemoryType.TEMPORARY_DISLIKE && m.isActiveOn(today)) {
                hits++;
            }
        }
        return clamp01(BigDecimal.valueOf(hits)
                .divide(BigDecimal.valueOf(memberCount), 6, RoundingMode.HALF_UP));
    }

    /** {@code 04 §5 repeatPenaltyOf}：近 7 天 COMPLETED 同菜品数 / 3。 */
    public static BigDecimal repeatPenaltyOf(long recentCompletedCount) {
        return clamp01(BigDecimal.valueOf(recentCompletedCount)
                .divide(BigDecimal.valueOf(3), 6, RoundingMode.HALF_UP));
    }

    /** 场景解析：未知值降级 NORMAL + warn，不抛 400（契约 01 §1.17）。 */
    public static Scene resolveScene(String raw) {
        Scene scene = Scene.fromNullable(raw);
        if (Scene.isUnknown(raw)) {
            log.warn("[Recommend] 未知 scene='{}'，按契约降级为 NORMAL", raw);
        }
        if (scene == Scene.GATHERING) {
            // v1.8.0 D-d：契约未给公式，无加权，仅记 warn
            log.warn("[Recommend] scene=GATHERING 契约未定义加权公式，按无加权处理");
        }
        return scene;
    }

    // ==================================================================
    // 单菜评分
    // ==================================================================

    /** 对一道通过硬过滤的菜评分（契约 04 §3 ③）。 */
    public Scored evaluate(Recipe recipe, Context ctx, Scene scene, LocalDate today) {
        ExpiringUsage expiring = normalizeExpiringUsed(recipe, ctx.pool, today);
        BigDecimal normalizedExpiring = expiring.ratio();
        Coverage coverage = computeCoverage(recipe, ctx.pool, ctx.ingredientNames);

        List<TasteMemory> memories = ctx.memoriesByRecipe.getOrDefault(recipe.getId(), List.of());
        BigDecimal taste = tasteScoreOf(memories, today);
        BigDecimal fatigue = fatiguePenaltyOf(memories, ctx.memberCount, today);
        BigDecimal repeat = repeatPenaltyOf(countRecentCompletions(recipe.getId(), ctx.familyId, today));

        BigDecimal score = W_EXPIRING.multiply(normalizedExpiring)
                .add(W_COVERAGE.multiply(coverage.ratio()))
                .add(W_TASTE.multiply(taste))
                .subtract(W_REPEAT.multiply(repeat))
                .subtract(W_FATIGUE.multiply(fatigue));

        List<String> reasons = new ArrayList<>();
        if (normalizedExpiring.compareTo(BigDecimal.ZERO) > 0) {
            reasons.add("Uses " + expiring.hitCount() + " expiring ingredient(s)");
        }
        if (coverage.ratio().compareTo(new BigDecimal("0.5")) >= 0) {
            reasons.add("Covers " + Math.round(coverage.ratio().multiply(BigDecimal.valueOf(100)).doubleValue())
                    + "% of ingredients from stock");
        }
        if (taste.compareTo(new BigDecimal("0.6")) >= 0) {
            reasons.add("Liked by family");
        }
        if (repeat.compareTo(BigDecimal.ZERO) > 0) {
            reasons.add("Recently cooked, lower priority");
        }
        if (fatigue.compareTo(BigDecimal.ZERO) > 0) {
            reasons.add("Some members are tired of it");
        }
        if (reasons.isEmpty()) {
            reasons.add("Good all-round option");
        }

        if (scene == Scene.CLEARANCE) {
            score = score.add(W_CLEARANCE.multiply(normalizedExpiring));
            reasons.add("Clearance priority: reduces expiring stock");
        } else if (scene == Scene.QUICK) {
            BigDecimal bonus = quicknessBonus(recipe.getCookingMinutes());
            score = score.add(bonus);
            if (bonus.compareTo(BigDecimal.ZERO) > 0) {
                reasons.add("Quick to prepare");
            }
        }
        // GATHERING / NORMAL / 未知（已降级 NORMAL）：无加权

        BigDecimal matchScore = toMatchScore(score);
        List<CandidateView.MemoryHint> hints = buildMemoryHints(memories);
        CandidateView view = new CandidateView(
                recipe.getId(), recipe.getName(), recipe.getImageUrl(), matchScore,
                List.copyOf(reasons), List.copyOf(coverage.usable()),
                List.copyOf(coverage.missing()), List.copyOf(hints));

        return new Scored(recipe, score, matchScore, normalizedExpiring, coverage.ratio(),
                taste, repeat, fatigue, List.copyOf(reasons), coverage.usable(),
                coverage.missing(), hints, view);
    }

    // ==================================================================
    // 硬过滤（D05 + 食材安全）
    // ==================================================================

    /**
     * 返回剔除原因；{@code null} 表示通过。
     *
     * <p>顺序：先过敏/忌口（systemHard），再食材安全。
     */
    private String hardFilterReason(Recipe recipe, Context ctx) {
        Set<String> ingredientIds = recipe.ingredientIds();
        for (String id : ingredientIds) {
            if (ctx.allergyIds.contains(id)) {
                return "Allergy: " + ctx.ingredientNames.getOrDefault(id, id);
            }
            if (ctx.avoidIds.contains(id)) {
                return "Avoided ingredient: " + ctx.ingredientNames.getOrDefault(id, id);
            }
        }
        // 食材安全：某食材有批次记录，但可用池里一条都没有 → 只能靠 EXPIRED/DISCARDED 满足
        for (String id : ingredientIds) {
            List<Batch> all = ctx.allBatchesByIngredient.get(id);
            if (all == null || all.isEmpty()) {
                continue; // 完全没库存 = 缺少食材（可采购），不剔除
            }
            boolean anyUsable = all.stream().anyMatch(b -> ctx.poolBatchIds.contains(b.getId()));
            if (!anyUsable) {
                return "Unsafe ingredient (only expired/discarded): "
                        + ctx.ingredientNames.getOrDefault(id, id);
            }
        }
        return null;
    }

    // ==================================================================
    // 评分细节
    // ==================================================================

    /**
     * 04 §3.1：DISTINCT 命中 NEAR_EXPIRY 的食材数 / ingredients.size。
     *
     * <p><b>纯返回值</b>：命中数随结果一起返回，不再写实例字段。
     * 本类是单例 {@code @Service}，任何可变实例字段都会在并发请求间互相污染
     * （A 家庭调用刚写入命中数，B 家庭调用就覆盖它，导致推荐理由里的
     * 「Uses N expiring ingredients」出现他人数据）。
     */
    private ExpiringUsage normalizeExpiringUsed(Recipe recipe, List<Batch> pool, LocalDate today) {
        Set<String> recipeIngredientIds = recipe.ingredientIds();
        Set<String> hitIds = new LinkedHashSet<>();
        for (Batch batch : pool) {
            String ingredientId = batch.getIngredientId();
            if (ingredientId == null || !recipeIngredientIds.contains(ingredientId)) {
                continue;
            }
            StorageStatus status = expiryCalculator.statusOf(batch.getExpiryDate(), today);
            if (status == StorageStatus.NEAR_EXPIRY) {
                hitIds.add(ingredientId);
            }
        }
        int total = recipeIngredientIds.size();
        if (total == 0) {
            return new ExpiringUsage(BigDecimal.ZERO, hitIds.size());
        }
        return new ExpiringUsage(
                BigDecimal.valueOf(hitIds.size())
                        .divide(BigDecimal.valueOf(total), 6, RoundingMode.HALF_UP),
                hitIds.size());
    }

    /** 临期命中结果：比率 + 命中食材数（后者仅用于 reasons 文案）。 */
    private record ExpiringUsage(BigDecimal ratio, int hitCount) {
    }

    private Coverage computeCoverage(Recipe recipe, List<Batch> pool,
                                    Map<String, String> ingredientNames) {
        // key = ingredientId|dimension
        Map<String, BigDecimal> available = new LinkedHashMap<>();
        for (Batch batch : pool) {
            if (batch.getIngredientId() == null || batch.getUnit() == null
                    || batch.getQuantity() == null) {
                continue;
            }
            String key = dimensionKey(batch.getIngredientId(), batch.getUnit());
            BigDecimal base = batch.getQuantity().multiply(batch.getUnit().toBaseFactor());
            available.merge(key, base, BigDecimal::add);
        }

        BigDecimal totalRequired = BigDecimal.ZERO;
        BigDecimal totalCovered = BigDecimal.ZERO;
        List<CandidateView.UsableIngredient> usable = new ArrayList<>();
        List<CandidateView.MissingIngredient> missing = new ArrayList<>();

        for (RecipeIngredient ri : recipe.getIngredients()) {
            if (ri.getIngredientId() == null || ri.getUnit() == null || ri.getQuantity() == null) {
                continue;
            }
            String key = dimensionKey(ri.getIngredientId(), ri.getUnit());
            BigDecimal requiredBase = ri.normalizedQuantity();
            BigDecimal availableBase = available.getOrDefault(key, BigDecimal.ZERO);
            BigDecimal coveredBase = requiredBase.min(availableBase);
            available.put(key, availableBase.subtract(coveredBase)); // 防重复抵扣
            totalRequired = totalRequired.add(requiredBase);
            totalCovered = totalCovered.add(coveredBase);

            BigDecimal factor = ri.getUnit().toBaseFactor();
            String name = ingredientNames.get(ri.getIngredientId());
            if (coveredBase.compareTo(BigDecimal.ZERO) > 0) {
                usable.add(new CandidateView.UsableIngredient(
                        ri.getIngredientId(), name,
                        RecipeView.wire(coveredBase.divide(factor, 3, RoundingMode.HALF_UP)),
                        ri.getUnit().wire()));
            }
            BigDecimal missingBase = requiredBase.subtract(coveredBase);
            if (missingBase.compareTo(BigDecimal.ZERO) > 0) {
                missing.add(new CandidateView.MissingIngredient(
                        ri.getIngredientId(), name,
                        RecipeView.wire(missingBase.divide(factor, 3, RoundingMode.HALF_UP)),
                        ri.getUnit().wire()));
            }
        }
        BigDecimal ratio = totalRequired.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO
                : totalCovered.divide(totalRequired, 6, RoundingMode.HALF_UP);
        return new Coverage(clamp01(ratio), usable, missing);
    }

    private record Coverage(BigDecimal ratio,
                            List<CandidateView.UsableIngredient> usable,
                            List<CandidateView.MissingIngredient> missing) {
    }

    private String dimensionKey(String ingredientId, Unit unit) {
        return ingredientId + '|' + unit.dimension().name();
    }

    private long countRecentCompletions(String recipeId, String familyId, LocalDate today) {
        List<Meal> meals = mealRepository.findByFamilyIdAndRecipeIdAndStatus(
                familyId, recipeId, MealStatus.COMPLETED);
        LocalDate lower = today.minusDays(7);
        long count = 0;
        for (Meal meal : meals) {
            // Meal.menu 是 EAGER；即便将来改 LAZY，@Transactional(readOnly=true) 也能加载
            if (meal.getMenu() == null || meal.getMenu().getTargetDate() == null) {
                continue;
            }
            LocalDate d = meal.getMenu().getTargetDate();
            if (!d.isBefore(lower) && !d.isAfter(today)) {
                count++;
            }
        }
        return count;
    }

    private List<CandidateView.MemoryHint> buildMemoryHints(List<TasteMemory> memories) {
        List<CandidateView.MemoryHint> hints = new ArrayList<>();
        for (TasteMemory m : memories) {
            if (m == null) {
                continue;
            }
            hints.add(new CandidateView.MemoryHint(
                    m.getMemberId(),
                    m.getRating() == null ? null : m.getRating().name(),
                    m.getReason(),
                    m.getCreatedAt())); // 04 §3.3 #2：用 BaseEntity.createdAt
        }
        return hints;
    }

    // ==================================================================
    // 上下文装载
    // ==================================================================

    /** 单次生成/重算的只读上下文，避免逐菜查库（N+1）。 */
    public static final class Context {
        final String familyId;
        final int memberCount;
        final Set<String> allergyIds;
        final Set<String> avoidIds;
        final List<Batch> pool;
        final Set<String> poolBatchIds;
        final Map<String, List<Batch>> allBatchesByIngredient;
        final Map<String, List<TasteMemory>> memoriesByRecipe;
        final Map<String, String> ingredientNames;

        Context(String familyId, int memberCount, Set<String> allergyIds, Set<String> avoidIds,
                List<Batch> pool, Set<String> poolBatchIds,
                Map<String, List<Batch>> allBatchesByIngredient,
                Map<String, List<TasteMemory>> memoriesByRecipe,
                Map<String, String> ingredientNames) {
            this.familyId = familyId;
            this.memberCount = memberCount;
            this.allergyIds = allergyIds;
            this.avoidIds = avoidIds;
            this.pool = pool;
            this.poolBatchIds = poolBatchIds;
            this.allBatchesByIngredient = allBatchesByIngredient;
            this.memoriesByRecipe = memoriesByRecipe;
            this.ingredientNames = ingredientNames;
        }
    }

    /** 供测试构造 Context 的工厂。 */
    public static Context context(String familyId, int memberCount, Set<String> allergyIds,
                                  Set<String> avoidIds, List<Batch> pool,
                                  List<Batch> allBatches,
                                  Map<String, List<TasteMemory>> memoriesByRecipe,
                                  Map<String, String> ingredientNames) {
        Set<String> poolIds = pool.stream()
                .map(Batch::getId).collect(Collectors.toCollection(HashSet::new));
        Map<String, List<Batch>> byIngredient = new HashMap<>();
        for (Batch b : allBatches) {
            byIngredient.computeIfAbsent(b.getIngredientId(), k -> new ArrayList<>()).add(b);
        }
        return new Context(familyId, memberCount, allergyIds, avoidIds, pool, poolIds,
                byIngredient, memoriesByRecipe, ingredientNames);
    }

    private Context buildContext(String familyId, List<User> members, LocalDate today) {
        Set<String> memberIds = members.stream().map(User::getId)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<String> allergyIds = new LinkedHashSet<>();
        Set<String> avoidIds = new LinkedHashSet<>();
        for (UserPreferences pref : preferencesRepository.findByMemberIdIn(memberIds)) {
            allergyIds.addAll(pref.getAllergies());
            avoidIds.addAll(pref.getLongTermAvoids());
        }

        List<Batch> pool = batchRepository.findAvailablePool(familyId, today);
        List<Batch> allBatches = batchRepository.findByFamilyIdOrderByExpiryDateAsc(familyId);

        // TasteMemoryRepository 没有 findByMemberIdIn；按成员逐个查（演示级 ≤8 人），
        // 不追加仓储方法（契约 14：repository/** 仅可追加且需报备，尽量用现有方法）
        Map<String, List<TasteMemory>> memoriesByRecipe = new HashMap<>();
        for (String memberId : memberIds) {
            for (TasteMemory m : tasteMemoryRepository.findByMemberId(memberId)) {
                memoriesByRecipe.computeIfAbsent(m.getRecipeId(), k -> new ArrayList<>()).add(m);
            }
        }

        // 食材名必须覆盖「菜品配方用到的」+「库存有的」+「过敏/忌口命中的」三类：
        // 只取库存批次的话，过敏食材（如 Peanut 不在任何批次里）会退化成原始 ID，
        // 于是 excluded.reason 变成 "Allergy: i_01M90..." —— 契约 01 §2.8 的
        // 示例是 "Allergy: peanut"，前端要直接展示给用户。
        Set<String> allIngredientIds = new LinkedHashSet<>();
        for (Batch b : allBatches) {
            if (b.getIngredientId() != null) {
                allIngredientIds.add(b.getIngredientId());
            }
        }
        allIngredientIds.addAll(allergyIds);
        allIngredientIds.addAll(avoidIds);
        for (Recipe recipe : recipeRepository.findKitchen(familyId)) {
            allIngredientIds.addAll(recipe.ingredientIds());
        }
        Map<String, String> ingredientNames = new LinkedHashMap<>();
        for (Ingredient i : ingredientRepository.findAllById(allIngredientIds)) {
            ingredientNames.put(i.getId(), i.getName());
        }
        return context(familyId, members.size(), allergyIds, avoidIds, pool, allBatches,
                memoriesByRecipe, ingredientNames);
    }

    /** 校验成员 ID：必须全部存在且属于本家庭，否则 40301。 */
    private List<User> loadMembers(String familyId, List<String> memberIds) {
        List<String> distinct = new ArrayList<>(new LinkedHashSet<>(memberIds));
        List<User> found = userRepository.findAllById(distinct);
        if (found.size() != distinct.size()) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        for (User user : found) {
            if (!familyId.equals(user.getFamilyId())) {
                throw new ApiException(ErrorCode.FAMILY_ISOLATED);
            }
        }
        return found;
    }

    private static final Comparator<Scored> SCORE_ORDER =
            Comparator.comparing(Scored::score, Comparator.reverseOrder())
                    .thenComparing(s -> s.recipe().getId(), Comparator.nullsFirst(Comparator.naturalOrder()));
}
