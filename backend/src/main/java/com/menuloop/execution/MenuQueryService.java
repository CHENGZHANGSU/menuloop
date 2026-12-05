package com.menuloop.execution;

import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.enums.CycleStatus;
import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.MealType;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.Meal;
import com.menuloop.domain.model.Menu;
import com.menuloop.domain.model.MenuCycle;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.RecipeIngredient;
import com.menuloop.execution.dto.ExecutionViews;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.MenuCycleRepository;
import com.menuloop.repository.MenuRepository;
import com.menuloop.repository.RecipeRepository;
import com.menuloop.repository.VoteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 菜单读取与视图装配（契约 {@code 02} §F，需求 F01/F09/F11）。
 *
 * <h3>职责边界</h3>
 *
 * <p>本类只做「装载 + 装配」，<b>不做任何计算决策</b>：
 * {@code menuStatus} 交给 {@link ExecutionCalcEngine#menuStatus}，
 * 采购量与抵扣交给 {@link com.menuloop.shopping.ShoppingCalcEngine}，
 * 库存变更交给 {@code InventoryService}（{@code 14 §2} 共享衔接点）。
 *
 * <h3>三条落地约束</h3>
 * <ol>
 *   <li><b>跨家庭一律 {@code 40301}</b>：不存在与属于他人家庭<b>同码</b>，
 *       不返回 404，避免用响应差异枚举他人数据（契约 {@code 03}）。</li>
 *   <li><b>批量建 Map，禁止 N+1</b>：{@code recipeName} / {@code ingredientName}
 *       各用一次 {@code findAllById}（契约 {@code 14} §8.1 #18）。</li>
 *   <li><b>不落库任何派生量</b>：{@code menuStatus} 与 {@code requiredIngredients}
 *       都是响应里现算的（契约 {@code 01} §2.11）。</li>
 * </ol>
 */
@Service
public class MenuQueryService {

    private static final Logger log = LoggerFactory.getLogger(MenuQueryService.class);

    private final MenuRepository menuRepository;
    private final RecipeRepository recipeRepository;
    private final IngredientRepository ingredientRepository;

    public MenuQueryService(MenuRepository menuRepository,
                            RecipeRepository recipeRepository,
                            IngredientRepository ingredientRepository,
                            MenuCycleRepository cycleRepository,
                            VoteRepository voteRepository) {
        this.menuRepository = menuRepository;
        this.recipeRepository = recipeRepository;
        this.ingredientRepository = ingredientRepository;
        this.cycleRepository = cycleRepository;
        this.voteRepository = voteRepository;
    }

    // ==================================================================
    // F01 · GET /api/menus/current
    // ==================================================================

    /**
     * 家庭最近一份已确认菜单；无菜单时返回 {@code null}（<b>显式 null</b>，由 Controller 包成信封）。
     *
     * <p>与 B 的 {@code currentMenu} 同源同构（{@code 02 §B} B-a），取自同一个仓储方法。
     */
    public ExecutionViews.MenuView current(String familyId) {
        Optional<Menu> menu = menuRepository.findFirstByFamilyIdOrderByTargetDateDescCreatedAtDesc(familyId);
        return menu.map(this::toView).orElse(null);
    }

    // ==================================================================
    // F-a · GET /api/menus/{menuId}
    // ==================================================================

    /**
     * 指定菜单（v1.10.0 F-a 新增）。
     *
     * <p><b>为什么必须补</b>：UI08 的路由是 {@code /menu/detail/:menuId}，
     * 而原来只有无参的 {@code /menus/current}。用户从历史列表点进 {@code mn_OLD}，
     * 只会看到「当前菜单」—— 页面内容与 URL 不符且无任何提示。
     */
    public ExecutionViews.MenuView byId(String familyId, String menuId) {
        return toView(requireOwnedMenu(familyId, menuId));
    }

    // ==================================================================
    // F09 · GET /api/menus/history
    // ==================================================================

    /** 历史菜单（{@code targetDate} 降序 + 分页），每项带派生 {@code menuStatus}。 */
    @Transactional(readOnly = true)
    public ExecutionViews.MenuPage history(String familyId, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(0, page - 1), Math.max(1, size));
        Page<Menu> result = menuRepository.findByFamilyIdOrderByTargetDateDesc(familyId, pageable);
        List<ExecutionViews.MenuView> items = new ArrayList<>(result.getContent().size());
        for (Menu menu : result.getContent()) {
            items.add(toView(menu));
        }
        return new ExecutionViews.MenuPage(items, page, size, result.getTotalElements());
    }

    // ==================================================================
    // 周视图 · GET /api/menus/week（2026-12，Meals 落地页 "This week"）
    // ==================================================================

    /** 周视图固定 7 天；每天固定三餐顺序（前端据此渲染截图版式的三行）。 */
    private static final MealType[] WEEK_MEAL_ORDER = {MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER};
    private static final int WEEK_DAYS = 7;

    private final com.menuloop.repository.MenuCycleRepository cycleRepository;
    private final com.menuloop.repository.VoteRepository voteRepository;

    /**
     * 7 天 × 3 餐的周视图。
     *
     * <p>服务端分组（铁律 4）：{@code [startDate, startDate+6]} 内的家庭菜单按
     * {@code (targetDate, mealType)} 装入固定三餐骨架；空槽 {@code menu=null}，
     * 前端只渲染不重算。每行附带该菜单来源周期的进行中投票入口
     * （{@code VOTING} 且未过截止），与首页 B-b 的 {@code PendingVote} 同口径。
     *
     * @param familyId  来自 token（铁律 3）
     * @param startDate 起始日（含）；{@code null} 表示今天
     * @param userId    调用者 id，用于 {@code voted} 判断
     */
    @Transactional(readOnly = true)
    public ExecutionViews.WeekView week(String familyId, java.time.LocalDate startDate, String userId) {
        java.time.LocalDate start = startDate == null ? java.time.LocalDate.now() : startDate;
        java.time.LocalDate end = start.plusDays(WEEK_DAYS - 1L);

        // 一次范围查询；Menu.meals 是 EAGER，事务内装配即可（禁止 N+1）。
        Map<String, Menu> byKey = new LinkedHashMap<>();
        for (Menu menu : menuRepository.findByFamilyIdAndTargetDateBetween(familyId, start, end)) {
            byKey.put(menu.getTargetDate() + "|" + menu.getMealType(), menu);
        }

        // 本家庭进行中的投票周期（未过截止），按 cycleId 索引供各行引用。
        Map<String, MenuCycle> openVoting = new LinkedHashMap<>();
        for (MenuCycle cycle : cycleRepository.findByFamilyIdAndStatus(familyId, CycleStatus.VOTING)) {
            if (!cycle.isVotingClosed()) {
                openVoting.put(cycle.getId(), cycle);
            }
        }

        List<ExecutionViews.WeekView.WeekDay> days = new ArrayList<>(WEEK_DAYS);
        for (int i = 0; i < WEEK_DAYS; i++) {
            java.time.LocalDate date = start.plusDays(i);
            List<ExecutionViews.WeekView.WeekMeal> meals = new ArrayList<>(WEEK_MEAL_ORDER.length);
            for (MealType mealType : WEEK_MEAL_ORDER) {
                Menu menu = byKey.get(date + "|" + mealType);
                ExecutionViews.WeekView.VotingInfo voting = null;
                if (menu != null && menu.getCycleId() != null) {
                    MenuCycle cycle = openVoting.get(menu.getCycleId());
                    if (cycle != null) {
                        voting = buildVotingInfo(cycle, userId);
                    }
                }
                meals.add(new ExecutionViews.WeekView.WeekMeal(
                        mealType,
                        menu == null ? null : toView(menu),
                        voting));
            }
            days.add(new ExecutionViews.WeekView.WeekDay(date, meals));
        }
        return new ExecutionViews.WeekView(start, end, days);
    }

    /** 与 {@code HomeService.buildPendingVote} 同口径；查不到投票状态按未投处理。 */
    private ExecutionViews.WeekView.VotingInfo buildVotingInfo(MenuCycle cycle, String userId) {
        boolean voted;
        try {
            voted = !voteRepository.findByCycleIdAndMemberId(cycle.getId(), userId).isEmpty();
        } catch (RuntimeException ex) {
            log.warn("[Menu] 读取周期 {} 的投票状态失败，按未投票处理", cycle.getId(), ex);
            voted = false;
        }
        return new ExecutionViews.WeekView.VotingInfo(cycle.getId(), cycle.getDeadline(), voted);
    }

    // ==================================================================
    // 内部：装载与装配
    // ==================================================================

    /**
     * 取菜单并做归属校验；不存在与跨家庭<b>同码 {@code 40301}</b>。
     */
    public Menu requireOwnedMenu(String familyId, String menuId) {
        if (menuId == null || menuId.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "menuId is required");
        }
        Menu menu = menuRepository.findById(menuId).orElse(null);
        if (menu == null || !familyId.equals(menu.getFamilyId())) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        return menu;
    }

    /**
     * 装配 {@code menu} 视图。
     *
     * <p>两次批量查询（菜品一次、食材一次），与菜单里的菜数无关 —— 禁止在循环里查库。
     */
    public ExecutionViews.MenuView toView(Menu menu) {
        List<Meal> meals = menu.getMeals() == null ? List.of() : menu.getMeals();

        Set<String> recipeIds = new LinkedHashSet<>();
        for (Meal meal : meals) {
            if (meal.getRecipeId() != null) {
                recipeIds.add(meal.getRecipeId());
            }
        }
        Map<String, Recipe> recipes = loadRecipes(recipeIds);
        Map<String, String> ingredientNames = loadIngredientNames(collectIngredientIds(recipes.values()));

        List<ExecutionViews.MealRow> rows = new ArrayList<>(meals.size());
        List<MealStatus> statuses = new ArrayList<>(meals.size());
        for (Meal meal : meals) {
            Recipe recipe = recipes.get(meal.getRecipeId());
            if (recipe == null) {
                // 菜品被删 / ID 悬空：不吞掉这一行，否则用户看到「少了一道菜」却不知道为什么
                log.warn("[Menu] 菜单 {} 的餐食 {} 引用了不存在的菜品 {}",
                        menu.getId(), meal.getId(), meal.getRecipeId());
            }
            MealStatus status = meal.getStatus() == null ? MealStatus.PENDING : meal.getStatus();
            statuses.add(status);
            rows.add(new ExecutionViews.MealRow(
                    meal.getId(),
                    menu.getId(),                 // F-j：menuId 必须出现
                    meal.getRecipeId(),
                    recipe == null ? null : recipe.getName(),
                    status,
                    meal.getExpectedDiners(),
                    meal.getAssigneeId()));       // F-j：assigneeId 必须出现（未认领为 null）
        }

        return new ExecutionViews.MenuView(
                menu.getId(),
                menu.getCycleId(),
                menu.getTargetDate(),
                menu.getMealType() == null ? MealType.DINNER : menu.getMealType(),
                ExecutionCalcEngine.menuStatus(statuses),
                List.copyOf(rows),
                requiredIngredients(meals, recipes, ingredientNames, menu.getMealType()));
    }

    /**
     * 菜单所需食材（{@code 04} §10 的 {@code required}）。
     *
     * <p>分组键是 {@code (ingredientId, dimension)}，同维度先换算到基准单位再求和：
     * <ul>
     *   <li>跨维度<b>不相加</b>（{@code g} 与 {@code pc} 合并会得到无意义的数字，
     *       {@code 03} 的 {@code 40933} 就是为这件事设的）；</li>
     *   <li><b>不乘 {@code expectedDiners}</b>（v1.5.0 裁定 #13）：人数仅展示。</li>
     * </ul>
     *
     * <p>量纲与 {@link com.menuloop.shopping.ShoppingCalcEngine} 完全一致，
     * 因此菜单页的「需 500 g」与采购页的「需 500 g」不会出现两个数。
     */
    public List<ExecutionViews.RequiredIngredient> requiredIngredients(
            List<Meal> meals, Map<String, Recipe> recipes,
            Map<String, String> ingredientNames, MealType mealType) {

        record Key(String ingredientId, Unit.Dimension dimension) {
        }
        Map<Key, BigDecimal> sums = new LinkedHashMap<>();
        for (Meal meal : meals) {
            Recipe recipe = recipes.get(meal.getRecipeId());
            if (recipe == null || recipe.getIngredients() == null) {
                continue;
            }
            for (RecipeIngredient item : recipe.getIngredients()) {
                if (item.getIngredientId() == null || item.getUnit() == null
                        || item.getQuantity() == null) {
                    continue;
                }
                Key key = new Key(item.getIngredientId(), item.getUnit().dimension());
                BigDecimal normalized = item.getQuantity().multiply(item.getUnit().toBaseFactor());
                sums.merge(key, normalized, BigDecimal::add);
            }
        }

        List<ExecutionViews.RequiredIngredient> result = new ArrayList<>(sums.size());
        for (Map.Entry<Key, BigDecimal> entry : sums.entrySet()) {
            result.add(new ExecutionViews.RequiredIngredient(
                    entry.getKey().ingredientId(),
                    ingredientNames.get(entry.getKey().ingredientId()),
                    entry.getValue(),
                    entry.getKey().dimension().baseUnit().wire()));
        }
        return List.copyOf(result);
    }

    /** 一次性按 ID 取菜品，返回 {@code id → Recipe}；入参为空时不查库。 */
    public Map<String, Recipe> loadRecipes(Set<String> recipeIds) {
        if (recipeIds == null || recipeIds.isEmpty()) {
            return Map.of();
        }
        Map<String, Recipe> map = new LinkedHashMap<>();
        for (Recipe recipe : recipeRepository.findAllById(recipeIds)) {
            map.put(recipe.getId(), recipe);
        }
        return map;
    }

    /** 一次性按 ID 取食材名，返回 {@code id → name}；入参为空时不查库。 */
    public Map<String, String> loadIngredientNames(Set<String> ingredientIds) {
        if (ingredientIds == null || ingredientIds.isEmpty()) {
            return Map.of();
        }
        Map<String, String> map = new LinkedHashMap<>();
        for (Ingredient ingredient : ingredientRepository.findAllById(ingredientIds)) {
            map.put(ingredient.getId(), ingredient.getName());
        }
        return map;
    }

    /** 一次性按 ID 取食材实体（需要 {@code category} 等更多字段时用）。 */
    public Map<String, Ingredient> loadIngredients(Set<String> ingredientIds) {
        if (ingredientIds == null || ingredientIds.isEmpty()) {
            return Map.of();
        }
        Map<String, Ingredient> map = new LinkedHashMap<>();
        for (Ingredient ingredient : ingredientRepository.findAllById(ingredientIds)) {
            map.put(ingredient.getId(), ingredient);
        }
        return map;
    }

    /** 一组菜品配方用到的全部食材 ID（去重）。 */
    public Set<String> collectIngredientIds(java.util.Collection<Recipe> recipes) {
        Set<String> ids = new LinkedHashSet<>();
        if (recipes == null) {
            return ids;
        }
        for (Recipe recipe : recipes) {
            ids.addAll(recipe.ingredientIds());
        }
        return ids;
    }

    /** 单条餐食视图（{@code complete}/{@code cancel}/{@code claim} 的响应复用）。 */
    public ExecutionViews.MealRow toMealRow(Meal meal, Map<String, Recipe> recipes) {
        Recipe recipe = recipes.get(meal.getRecipeId());
        return new ExecutionViews.MealRow(
                meal.getId(),
                meal.getMenu() == null ? null : meal.getMenu().getId(),
                meal.getRecipeId(),
                recipe == null ? null : recipe.getName(),
                meal.getStatus() == null ? MealStatus.PENDING : meal.getStatus(),
                meal.getExpectedDiners(),
                meal.getAssigneeId());
    }
}
