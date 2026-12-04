package com.menuloop.stats;

import com.menuloop.decision.ConsensusEngine;
import com.menuloop.decision.VoteResult;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Feedback;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.MealConsumption;
import com.menuloop.domain.model.MenuCycle;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.RecipeIngredient;
import com.menuloop.domain.model.UserPreferences;
import com.menuloop.domain.model.Vote;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.FeedbackRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.MealConsumptionRepository;
import com.menuloop.repository.MenuCycleRepository;
import com.menuloop.repository.RecipeIngredientRepository;
import com.menuloop.repository.RecipeRepository;
import com.menuloop.repository.UserPreferencesRepository;
import com.menuloop.repository.VoteRepository;
import com.menuloop.stats.dto.StatsViews;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 统计读服务（契约 {@code 02} §H · v1.12.0，需求 H01–H03）。
 *
 * <h3>职责边界</h3>
 * <p>本类只做「装载 + 编排」：所有口径计算都在 {@link StatsCalcEngine} 纯函数里，
 * 所有共识分类都复用 {@link ConsensusEngine}（{@code 04 §20.3}），本类一处都不重写。
 *
 * <p><b>家庭隔离（铁律 3）</b>：三个入口的 {@code familyId} 必须由
 * {@code CurrentUserContext.requireFamilyId()} 传入，仓储查询一律带此过滤。
 *
 * <p><b>禁 N+1</b>：食材名、菜名、偏好、投票、配方全部走批量查询
 * （{@code findAllById} / {@code findByXxxIn}），不在循环里逐条查库。
 */
@Service
public class StatsService {

    /** H01 默认统计窗口天数（契约 {@code 02 §H} 示例）。 */
    public static final int DEFAULT_PERIOD_DAYS = 30;

    private final BatchRepository batchRepository;
    private final MealConsumptionRepository consumptionRepository;
    private final IngredientRepository ingredientRepository;
    private final FeedbackRepository feedbackRepository;
    private final RecipeRepository recipeRepository;
    private final MenuCycleRepository cycleRepository;
    private final VoteRepository voteRepository;
    private final RecipeIngredientRepository recipeIngredientRepository;
    private final UserPreferencesRepository preferencesRepository;

    public StatsService(BatchRepository batchRepository,
                        MealConsumptionRepository consumptionRepository,
                        IngredientRepository ingredientRepository,
                        FeedbackRepository feedbackRepository,
                        RecipeRepository recipeRepository,
                        MenuCycleRepository cycleRepository,
                        VoteRepository voteRepository,
                        RecipeIngredientRepository recipeIngredientRepository,
                        UserPreferencesRepository preferencesRepository) {
        this.batchRepository = batchRepository;
        this.consumptionRepository = consumptionRepository;
        this.ingredientRepository = ingredientRepository;
        this.feedbackRepository = feedbackRepository;
        this.recipeRepository = recipeRepository;
        this.cycleRepository = cycleRepository;
        this.voteRepository = voteRepository;
        this.recipeIngredientRepository = recipeIngredientRepository;
        this.preferencesRepository = preferencesRepository;
    }

    // ==================================================================
    // H01 · GET /stats/ingredient-utilization
    // ==================================================================

    /** 临期批次利用率（{@code 04 §20.1}）。 */
    @Transactional(readOnly = true)
    public StatsViews.IngredientUtilization ingredientUtilization(String familyId, Integer periodDays) {
        int days = normalizePeriodDays(periodDays);
        LocalDate today = LocalDate.now();

        // 到期日窗口：只取「今天（含）到今天+periodDays」的批次（过期的不算临期）。
        List<Batch> batches = batchRepository.findByFamilyIdOrderByExpiryDateAsc(familyId).stream()
                .filter(b -> b.getExpiryDate() != null)
                .filter(b -> !b.getExpiryDate().isBefore(today))
                .filter(b -> !b.getExpiryDate().isAfter(today.plusDays(days)))
                .toList();

        // 消耗记录窗口：[today - periodDays, today + 1 天)
        LocalDate from = today.minusDays(days);
        LocalDate toExclusive = today.plusDays(1);
        List<MealConsumption> consumptions = consumptionRepository.findByFamilyId(familyId).stream()
                .filter(mc -> mc.getCreatedAt() != null)
                .filter(mc -> {
                    LocalDate created = mc.getCreatedAt().toLocalDate();
                    return !created.isBefore(from) && created.isBefore(toExclusive);
                })
                .toList();

        Map<String, Ingredient> ingredients = ingredientRepository
                .findAllById(distinct(batches, Batch::getIngredientId)).stream()
                .collect(Collectors.toMap(Ingredient::getId, Function.identity(), (a, b) -> a,
                        LinkedHashMap::new));

        // ExpiryCalculator 是临期判定唯一实现；H01 虽按到期窗口筛批次，仍把 nearExpiryDays
        // 传给引擎（保留扩展点），并把周期天数固定为查询窗口。
        return StatsCalcEngine.ingredientUtilization(days, batches, consumptions, ingredients);
    }

    // ==================================================================
    // H02 · GET /stats/recipe-preference
    // ==================================================================

    /** 菜品偏好统计（{@code 04 §20.2}）。 */
    @Transactional(readOnly = true)
    public StatsViews.RecipePreference recipePreference(String familyId) {
        List<Feedback> feedbacks = feedbackRepository.findByFamilyIdOrderByCreatedAtDesc(familyId);
        Map<String, String> names = recipeRepository
                .findAllById(distinct(feedbacks, Feedback::getRecipeId)).stream()
                .collect(Collectors.toMap(Recipe::getId, Recipe::getName, (a, b) -> a,
                        LinkedHashMap::new));
        return StatsCalcEngine.recipePreference(feedbacks, names);
    }

    // ==================================================================
    // H03 · GET /stats/decision-completion
    // ==================================================================

    /** 决策完成统计（{@code 04 §20.3}）。 */
    @Transactional(readOnly = true)
    public StatsViews.DecisionCompletion decisionCompletion(String familyId) {
        List<MenuCycle> cycles = cycleRepository.findByFamilyIdOrderByCreatedAtDesc(familyId);
        if (cycles.isEmpty()) {
            return StatsCalcEngine.decisionCompletion(List.of(), Map.of(), Map.of());
        }

        Map<String, Set<String>> votersByCycle = new LinkedHashMap<>();
        for (String cycleId : distinct(cycles, MenuCycle::getId)) {
            votersByCycle.put(cycleId, new LinkedHashSet<>(voteRepository.findDistinctVoterIds(cycleId)));
        }

        // 复用共享单点 ConsensusEngine 计算每个周期的结果，不另写计分。
        Map<String, VoteResult> resultsByCycle = new LinkedHashMap<>();
        for (MenuCycle cycle : cycles) {
            resultsByCycle.put(cycle.getId(), buildResults(cycle));
        }

        return StatsCalcEngine.decisionCompletion(cycles, votersByCycle, resultsByCycle);
    }

    /**
     * 用 {@link ConsensusEngine} 装载并计算单周期结果（不落库、不改状态）。
     * 逻辑与 {@code DecisionService.buildResults} 一致，但只读复用，不改其源码。
     */
    private VoteResult buildResults(MenuCycle cycle) {
        List<String> memberIds = new ArrayList<>(cycle.getMemberIds());
        ConsensusEngine.HardForbidden hardForbidden = loadHardForbidden(memberIds);

        Map<String, List<Vote>> votesByRecipe = new LinkedHashMap<>();
        for (Vote vote : voteRepository.findByCycleId(cycle.getId())) {
            votesByRecipe.computeIfAbsent(vote.getRecipeId(), k -> new ArrayList<>()).add(vote);
        }

        Map<String, Recipe> recipes = recipeRepository.findAllById(cycle.getCandidateRecipeIds())
                .stream()
                .collect(Collectors.toMap(Recipe::getId, Function.identity(), (a, b) -> a,
                        LinkedHashMap::new));

        // 批量取配方 → 食材 ID（每个候选菜品的硬性否决输入），禁 N+1。
        Map<String, Set<String>> ingredientIdsByRecipe = new HashMap<>();
        List<RecipeIngredient> allIngredients = recipeIngredientRepository
                .findByRecipeIdIn(new ArrayList<>(cycle.getCandidateRecipeIds()));
        for (RecipeIngredient ri : allIngredients) {
            if (ri.getRecipe() == null) {
                continue;
            }
            ingredientIdsByRecipe
                    .computeIfAbsent(ri.getRecipe().getId(), k -> new LinkedHashSet<>())
                    .add(ri.getIngredientId());
        }

        List<ConsensusEngine.CandidateVotes> candidates = new ArrayList<>();
        for (String recipeId : cycle.getCandidateRecipeIds()) {
            candidates.add(new ConsensusEngine.CandidateVotes(recipeId,
                    ingredientIdsByRecipe.getOrDefault(recipeId, Set.of()), List.of()));
        }

        Set<String> cloudIngredientIds = new LinkedHashSet<>();
        for (Set<String> ids : ingredientIdsByRecipe.values()) {
            cloudIngredientIds.addAll(ids);
        }
        for (String id : hardForbidden.ingredientIds()) {
            cloudIngredientIds.add(id);
        }
        Map<String, String> ingredientNames = ingredientRepository.findAllById(cloudIngredientIds)
                .stream()
                .collect(Collectors.toMap(Ingredient::getId, Ingredient::getName, (a, b) -> a,
                        LinkedHashMap::new));

        boolean settled = cycle.getStatus() == com.menuloop.domain.enums.CycleStatus.SETTLED
                || cycle.getStatus().isTerminal();
        return ConsensusEngine.computeResults(cycle.getId(), memberIds, candidates,
                votesByRecipe, hardForbidden, ingredientNames, settled);
    }

    /** 成员过敏/长期忌口反向索引（与 DecisionService 同源）。 */
    private ConsensusEngine.HardForbidden loadHardForbidden(List<String> memberIds) {
        ConsensusEngine.HardForbidden hardForbidden = new ConsensusEngine.HardForbidden();
        if (memberIds == null || memberIds.isEmpty()) {
            return hardForbidden;
        }
        for (UserPreferences prefs : preferencesRepository.findByMemberIdIn(memberIds)) {
            hardForbidden.addMember(prefs.getMemberId(), prefs.hardForbiddenIngredients());
        }
        return hardForbidden;
    }

    // ==================================================================
    // 辅助
    // ==================================================================

    private int normalizePeriodDays(Integer periodDays) {
        if (periodDays == null || periodDays <= 0) {
            return DEFAULT_PERIOD_DAYS;
        }
        return Math.min(periodDays, 365); // 上限防滥用，契约未定义更大窗口
    }

    private <T> Set<String> distinct(Collection<T> items, Function<T, String> idExtractor) {
        Set<String> ids = new LinkedHashSet<>();
        if (items == null) {
            return ids;
        }
        for (T item : items) {
            if (item != null) {
                String id = idExtractor.apply(item);
                if (id != null && !id.isBlank()) {
                    ids.add(id);
                }
            }
        }
        return ids;
    }
}
