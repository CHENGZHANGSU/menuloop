package com.menuloop.home;

import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.CycleStatus;
import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.PurchaseState;
import com.menuloop.domain.enums.StorageStatus;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Feedback;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.Meal;
import com.menuloop.domain.model.Menu;
import com.menuloop.domain.model.MenuCycle;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.RecipeIngredient;
import com.menuloop.home.dto.HomeDashboardView;
import com.menuloop.inventory.ExpiryCalculator;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.FeedbackRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.MealRepository;
import com.menuloop.repository.MenuCycleRepository;
import com.menuloop.repository.MenuRepository;
import com.menuloop.repository.RecipeRepository;
import com.menuloop.repository.ShoppingItemRepository;
import com.menuloop.repository.VoteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * 首页聚合服务（契约 {@code 02} §B · v1.6.0，需求 B01–B04）。
 *
 * <h3>四条不可妥协的约束</h3>
 *
 * <ol>
 *   <li><b>{@code familyId} 由调用方从 {@code CurrentUserContext.requireFamilyId()} 取</b>，
 *       本类不接受任何来自请求参数的 {@code familyId}（铁律 3）。
 *       把它做成方法参数（而不是在服务里读 ThreadLocal）是为了让「越权」这种缺陷
 *       在单测里可被构造出来——传别人的 {@code familyId} 就必须查不到数据。</li>
 *   <li><b>临期判定只走 {@link ExpiryCalculator}</b>：{@code remainingDays()} 与
 *       {@code statusOf()} 都注入调用，本类<b>不出现任何日期差运算</b>
 *       （契约 {@code 11}「后端已冻结的设计」：复制一份判定，一处 {@code <=} 写成 {@code <}
 *       就静默算错且不抛异常）。</li>
 *   <li><b>{@code quantity} 一律 {@link java.math.BigDecimal}</b>，由全局
 *       {@code JacksonConfig} 序列化成十进制字符串（铁律 5）。本类不做 {@code double} 转换。</li>
 *   <li><b>{@code todo} 三项各自独立降级</b>：任一来源查询失败 → 该项 {@code 0}，
 *       不阻塞 {@code currentMenu} / {@code expiringIngredients}（契约 {@code 02} §B 降级语义）。
 *       这也是本类<b>不加类级 {@code @Transactional}</b> 的原因：单个只读查询失败若发生在
 *       同一事务里，会被标记 rollback-only，随后提交抛 {@code UnexpectedRollbackException}
 *       ——「优雅降级」反而变成整页 500。每次仓储调用各自成事务，互不污染。</li>
 * </ol>
 *
 * <h3>为什么 todo 直接查仓储、不等 C/E/F/G 的读接口</h3>
 *
 * 契约 {@code 13} §2 已把 B 的依赖从「硬阻塞」降级为「数据完备度」：
 * 下游模块的读接口尚不存在，但实体与仓储是 lead 冻结好的共享设施。
 * 直接查询既能立刻点亮角标，也不产生跨模块耦合——本类不 import 任何
 * {@code decision/**}、{@code shopping/**}、{@code feedback/**} 的类。
 */
@Service
public class HomeService {

    private static final Logger log = LoggerFactory.getLogger(HomeService.class);

    /**
     * 首页临期区上限（契约 {@code 02} §B：首页只做引导，完整列表在 {@code /fridge}）。
     *
     * <p>放在服务里而不是散落的魔术数字，测试可以断言同一个常量。
     */
    public static final int EXPIRING_LIMIT = 5;

    /** {@code EXPIRED} 排在 {@code NEAR_EXPIRY} 之前（B-c）。 */
    private static final int RANK_EXPIRED = 0;
    private static final int RANK_NEAR_EXPIRY = 1;

    private final MenuRepository menuRepository;
    private final RecipeRepository recipeRepository;
    private final IngredientRepository ingredientRepository;
    private final BatchRepository batchRepository;
    private final MenuCycleRepository cycleRepository;
    private final VoteRepository voteRepository;
    private final MealRepository mealRepository;
    private final FeedbackRepository feedbackRepository;
    private final ShoppingItemRepository shoppingItemRepository;
    private final ExpiryCalculator expiryCalculator;

    public HomeService(MenuRepository menuRepository,
                       RecipeRepository recipeRepository,
                       IngredientRepository ingredientRepository,
                       BatchRepository batchRepository,
                       MenuCycleRepository cycleRepository,
                       VoteRepository voteRepository,
                       MealRepository mealRepository,
                       FeedbackRepository feedbackRepository,
                       ShoppingItemRepository shoppingItemRepository,
                       ExpiryCalculator expiryCalculator) {
        this.menuRepository = menuRepository;
        this.recipeRepository = recipeRepository;
        this.ingredientRepository = ingredientRepository;
        this.batchRepository = batchRepository;
        this.cycleRepository = cycleRepository;
        this.voteRepository = voteRepository;
        this.mealRepository = mealRepository;
        this.feedbackRepository = feedbackRepository;
        this.shoppingItemRepository = shoppingItemRepository;
        this.expiryCalculator = expiryCalculator;
    }

    /**
     * 临期区排序（B-c）：过期组在前 → {@code remainingDays} 升序 → {@code batchId} 兜底。
     *
     * <p><b>刻意不用 {@code StorageStatus.ordinal()}</b> 做降序：那等于把排序语义绑在
     * 枚举的声明顺序上，将来有人调整 {@code StorageStatus} 的常量顺序（看起来完全无害）
     * 就会让「过期菜排最前」静默失效。这里用显式 rank 表达「只分两组，EXPIRED 在前」。
     *
     * <p>第三级 {@code batchId} 不是装饰：同一到期日的多个批次若无兜底比较键，
     * 排序结果依赖底层列表顺序，分页/重放时会出现「同一请求两次顺序不同」。
     */
    private static final Comparator<HomeDashboardView.ExpiringIngredient> EXPIRING_ORDER =
            Comparator.comparingInt((HomeDashboardView.ExpiringIngredient item) -> rankOf(item.storageStatus()))
                    .thenComparingLong(HomeDashboardView.ExpiringIngredient::remainingDays)
                    .thenComparing(HomeDashboardView.ExpiringIngredient::batchId,
                            Comparator.nullsFirst(Comparator.naturalOrder()));

    private static int rankOf(StorageStatus status) {
        return status == StorageStatus.EXPIRED ? RANK_EXPIRED : RANK_NEAR_EXPIRY;
    }

    /**
     * 聚合首页四块数据 + 服务器时间。
     *
     * @param familyId 必须来自 {@code CurrentUserContext.requireFamilyId()}
     * @param userId   当前调用者，用于判断 {@code pendingVote.voted}（<b>不是</b>全局投票状态）
     */
    public HomeDashboardView dashboard(String familyId, String userId) {
        // 服务器当前日期只取一次：同一次响应里所有 remainingDays 必须基于同一个「今天」，
        // 否则跨零点请求会出现同屏两个基准（一行 -1、一行 0），前端无从解释。
        LocalDate today = LocalDate.now();

        // todo 与 pendingVote 同源（同一次周期查询）：分两次算会出现
        // 「角标说还有 1 个待投票、卡片说已投」的自相矛盾。
        TodoBlock todoBlock = buildTodo(familyId, userId);

        return new HomeDashboardView(
                buildCurrentMenu(familyId),
                buildExpiringIngredients(familyId, today),
                todoBlock.todo(),
                todoBlock.pendingVote(),
                // serverTime 取响应组装时刻：倒计时唯一合法基准（B-b）。
                // 前端必须用它与 deadline 相减，禁止读本地时钟（05 §4 / 12 §7）。
                OffsetDateTime.now());
    }

    // ==================================================================
    // B01 · 当前菜单
    // ==================================================================

    /**
     * 当前已确认菜单，形状与 §F {@code GET /api/menus/current} 的 {@code menu} 同构（B-a）。
     *
     * <p>不参与降级：契约明确「{@code currentMenu}（直接查 {@code Menu} 表）查库失败即真实 500」。
     */
    private HomeDashboardView.CurrentMenu buildCurrentMenu(String familyId) {
        Optional<Menu> maybeMenu =
                menuRepository.findFirstByFamilyIdOrderByTargetDateDescCreatedAtDesc(familyId);
        if (maybeMenu.isEmpty()) {
            // 无已确认菜单 → 显式 null（前端据此渲染 EmptyState）
            return null;
        }
        Menu menu = maybeMenu.get();
        List<Meal> meals = menu.getMeals() == null ? List.of() : menu.getMeals();

        // ---- 批量取菜名：一次 findAllById，禁止在循环里逐条查（N+1，契约 14 §8.1 #18）----
        Set<String> recipeIds = new LinkedHashSet<>();
        for (Meal meal : meals) {
            if (meal.getRecipeId() != null) {
                recipeIds.add(meal.getRecipeId());
            }
        }
        Map<String, Recipe> recipesById = loadRecipes(recipeIds);

        // ---- 餐食行 ----
        List<HomeDashboardView.MealView> mealViews = new ArrayList<>(meals.size());
        for (Meal meal : meals) {
            Recipe recipe = recipesById.get(meal.getRecipeId());
            if (recipe == null) {
                // 菜品被删 / ID 悬空：不吞掉这一行，否则用户会看到「少了一道菜」却不知道为什么。
                log.warn("[Home] 菜单 {} 的餐食 {} 引用了不存在的菜品 {}，recipeName 输出 null",
                        menu.getId(), meal.getId(), meal.getRecipeId());
            }
            mealViews.add(new HomeDashboardView.MealView(
                    meal.getId(),
                    meal.getRecipeId(),
                    recipe == null ? null : recipe.getName(),
                    meal.getStatus(),
                    meal.getExpectedDiners()));
        }

        return new HomeDashboardView.CurrentMenu(
                menu.getId(),
                menu.getCycleId(),
                menu.getTargetDate(),
                menu.getMealType(),
                mealViews,
                aggregateRequiredIngredients(meals, recipesById));
    }

    /** 一次性按 ID 取菜品，返回 {@code id → Recipe}；入参为空时不查库。 */
    private Map<String, Recipe> loadRecipes(Set<String> recipeIds) {
        if (recipeIds.isEmpty()) {
            return Map.of();
        }
        Map<String, Recipe> map = new LinkedHashMap<>();
        for (Recipe recipe : recipeRepository.findAllById(recipeIds)) {
            map.put(recipe.getId(), recipe);
        }
        return map;
    }

    /**
     * 菜单所需食材聚合（{@code 04} §10 的 {@code required}）。
     *
     * <p>分组键按工单约定用 {@code (ingredientId, unit)}：
     * 跨维度单位<b>不相加</b>（{@code g} 与 {@code pc} 是不同维度，合并会得到无意义的数字，
     * 契约 {@code 03} 的 {@code 40933} 就是为这件事设的）。
     * 同维度内的 {@code g}/{@code kg} 换算留给 F02 的采购清单；
     * 首页只做展示级汇总，不引入 {@code unitNeedsConfirm} 语义。
     *
     * <p><b>不乘 {@code expectedDiners}</b>：{@code 04} §10 的 {@code required} 直接求和，
     * 用餐人数仅展示（契约 v1.5.0 裁定 #13，F 曾提出相乘，已被否决）。
     */
    private List<HomeDashboardView.RequiredIngredient> aggregateRequiredIngredients(
            List<Meal> meals, Map<String, Recipe> recipesById) {

        Map<String, HomeDashboardView.RequiredIngredient> byKey = new LinkedHashMap<>();
        for (Meal meal : meals) {
            Recipe recipe = recipesById.get(meal.getRecipeId());
            if (recipe == null || recipe.getIngredients() == null) {
                continue;
            }
            for (RecipeIngredient item : recipe.getIngredients()) {
                if (item.getIngredientId() == null || item.getUnit() == null || item.getQuantity() == null) {
                    continue;
                }
                String unitWire = item.getUnit().wire();
                String key = item.getIngredientId() + '|' + unitWire;
                HomeDashboardView.RequiredIngredient existing = byKey.get(key);
                if (existing == null) {
                    byKey.put(key, new HomeDashboardView.RequiredIngredient(
                            item.getIngredientId(), item.getQuantity(), unitWire));
                } else {
                    // BigDecimal 相加，不经 double（铁律 5）
                    byKey.put(key, new HomeDashboardView.RequiredIngredient(
                            existing.ingredientId(),
                            existing.quantity().add(item.getQuantity()),
                            unitWire));
                }
            }
        }
        return new ArrayList<>(byKey.values());
    }

    // ==================================================================
    // B02 · 临期食材（含 EXPIRED，B-c）
    // ==================================================================

    /**
     * 临期/过期批次，最多 {@value #EXPIRING_LIMIT} 条。
     *
     * <p>只取 {@code ACTIVE} 批次：{@code CONSUMED}/{@code DISCARDED} 已经不在库存里，
     * 把它们显示成「临期」会让用户去找已经吃完的菜
     * （{@code ExpiryCalculator} 的类注释也明确「非 ACTIVE 批次表示不参与判定」）。
     *
     * <p>不参与降级：查库失败即真实 500（契约 {@code 02} §B）。
     */
    private List<HomeDashboardView.ExpiringIngredient> buildExpiringIngredients(
            String familyId, LocalDate today) {

        List<Batch> batches = batchRepository.findByFamilyIdOrderByExpiryDateAsc(familyId);

        // 第一遍：判定 + 收集需要查名的 ingredientId（批量查，禁止逐条 N+1）
        List<Batch> matched = new ArrayList<>();
        Set<String> ingredientIds = new LinkedHashSet<>();
        for (Batch batch : batches) {
            if (batch.getState() != BatchState.ACTIVE) {
                continue;
            }
            StorageStatus status = expiryCalculator.statusOf(batch.getExpiryDate(), today);
            if (status == null || status == StorageStatus.NORMAL) {
                continue;
            }
            matched.add(batch);
            if (batch.getIngredientId() != null) {
                ingredientIds.add(batch.getIngredientId());
            }
        }
        if (matched.isEmpty()) {
            return List.of();
        }

        Map<String, String> nameById = loadIngredientNames(ingredientIds);

        List<HomeDashboardView.ExpiringIngredient> items = new ArrayList<>(matched.size());
        for (Batch batch : matched) {
            StorageStatus status = expiryCalculator.statusOf(batch.getExpiryDate(), today);
            // remainingDays 已过期为负数，刻意不截断到 0：
            // 前端用 -1 / 0 区分「昨天就坏了」与「今天到底」，文案不同（契约 02 §B）。
            long remainingDays = expiryCalculator.remainingDays(batch.getExpiryDate(), today);
            items.add(new HomeDashboardView.ExpiringIngredient(
                    batch.getId(),
                    nameById.get(batch.getIngredientId()),
                    batch.getQuantity(),
                    batch.getUnit() == null ? null : batch.getUnit().wire(),
                    batch.getExpiryDate(),
                    remainingDays,
                    status));
        }

        items.sort(EXPIRING_ORDER);
        return items.size() <= EXPIRING_LIMIT
                ? List.copyOf(items)
                : List.copyOf(items.subList(0, EXPIRING_LIMIT));
    }

    /** 批量取食材名，返回 {@code id → name}；入参为空时不查库。 */
    private Map<String, String> loadIngredientNames(Set<String> ingredientIds) {
        if (ingredientIds.isEmpty()) {
            return Map.of();
        }
        Map<String, String> map = new LinkedHashMap<>();
        for (Ingredient ingredient : ingredientRepository.findAllById(ingredientIds)) {
            map.put(ingredient.getId(), ingredient.getName());
        }
        return map;
    }

    // ==================================================================
    // B03 · 家庭待办（三项独立降级）
    // ==================================================================

    /** {@code todo} 与 {@code pendingVote} 的内部载体（两者同源，必须一起算出）。 */
    private record TodoBlock(HomeDashboardView.Todo todo, HomeDashboardView.PendingVote pendingVote) {
    }

    /**
     * 组装 {@code todo} 与 {@code pendingVote}。
     *
     * <p>三项各自 try/catch：契约 {@code 02} §B 要求「任一来源模块尚未实现时，该项返回 0
     * 且不阻塞其余字段」——首页首屏不应因为一个角标而整页 500。
     */
    private TodoBlock buildTodo(String familyId, String userId) {

        // ---- 待投票 + 待投票卡片（同源）----
        List<MenuCycle> openVoting;
        try {
            openVoting = votingCyclesNotClosed(familyId);
        } catch (RuntimeException ex) {
            log.warn("[Home] 待投票查询失败，按契约 02 §B 降级为 0（familyId={}）", familyId, ex);
            openVoting = List.of();
        }

        HomeDashboardView.PendingVote pendingVote = null;
        if (!openVoting.isEmpty()) {
            // 规则「菜单周期」保证同家庭至多一个非终态周期；万一历史数据有多个，
            // 取最新创建的那个，与 /decisions 列表首项的语义一致。
            MenuCycle cycle = openVoting.stream()
                    .max(Comparator.comparing(MenuCycle::getCreatedAt,
                                    Comparator.nullsFirst(Comparator.naturalOrder()))
                            .thenComparing(MenuCycle::getId))
                    .orElseThrow();
            pendingVote = buildPendingVote(cycle, userId);
        }

        // ---- 待采购（F05 的 PENDING 项）----
        long pendingPurchases = safeCount("pendingPurchases",
                () -> shoppingItemRepository.countByShoppingListFamilyIdAndState(
                        familyId, PurchaseState.PENDING));

        // ---- 待反馈（F08 完成未评价的餐食）----
        long pendingFeedbacks = safeCount("pendingFeedbacks", () -> countPendingFeedbacks(familyId));

        return new TodoBlock(
                new HomeDashboardView.Todo(openVoting.size(), pendingPurchases, pendingFeedbacks),
                pendingVote);
    }

    /**
     * 家庭当前的 {@code VOTING} 周期，且<b>已过截止时间的不算</b>。
     *
     * <p>截止判定复用 {@link MenuCycle#isVotingClosed()}，本类不自己比时间
     * （规则「投票截止」：只以服务器时间为准）。
     */
    private List<MenuCycle> votingCyclesNotClosed(String familyId) {
        List<MenuCycle> voting = cycleRepository.findByFamilyIdAndStatus(familyId, CycleStatus.VOTING);
        List<MenuCycle> open = new ArrayList<>(voting.size());
        for (MenuCycle cycle : voting) {
            if (!cycle.isVotingClosed()) {
                open.add(cycle);
            }
        }
        return open;
    }

    /**
     * 待投票卡片：{@code voted} 是<b>调用者</b>的投票状态，不是全局状态
     * （契约 {@code 02} §B：「{@code voted} 是该成员的投票状态，不是全局」）。
     */
    private HomeDashboardView.PendingVote buildPendingVote(MenuCycle cycle, String userId) {
        boolean voted;
        try {
            voted = !voteRepository.findByCycleIdAndMemberId(cycle.getId(), userId).isEmpty();
        } catch (RuntimeException ex) {
            // 查不到投票状态时按「未投」处理：投票是 upsert，重复投无害；
            // 反之若误判为已投，用户会永远看不到投票入口。
            log.warn("[Home] 读取周期 {} 的投票状态失败，按未投票处理", cycle.getId(), ex);
            voted = false;
        }
        return new HomeDashboardView.PendingVote(cycle.getId(), cycle.getDeadline(), voted);
    }

    /**
     * 待反馈数 = 家庭内 {@code COMPLETED} 的餐食 − 已有评价的餐食。
     *
     * <p>两条查询各一次，用 {@code mealId} 集合做差，<b>不在循环里查库</b>：
     * 评价表已有 {@code findByFamilyIdOrderByCreatedAtDesc}，一次取全量即可
     * （演示量级 <100 行；若将来变大，应改为仓储层 {@code NOT EXISTS} 计数并向 lead 报备）。
     *
     * <p>语义是<b>家庭级</b>（这道菜有没有人评过），不是「每个成员都评过」：
     * 首页角标的用途是「有没有人该去评价」，按成员乘一遍会让角标虚高。
     */
    private long countPendingFeedbacks(String familyId) {
        List<Meal> completed = mealRepository.findByFamilyIdAndStatus(familyId, MealStatus.COMPLETED);
        if (completed.isEmpty()) {
            return 0L;
        }
        Set<String> judgedMealIds = new HashSet<>();
        for (Feedback feedback : feedbackRepository.findByFamilyIdOrderByCreatedAtDesc(familyId)) {
            if (feedback.getMealId() != null) {
                judgedMealIds.add(feedback.getMealId());
            }
        }
        long pending = 0L;
        for (Meal meal : completed) {
            if (!judgedMealIds.contains(meal.getId())) {
                pending++;
            }
        }
        return pending;
    }

    /**
     * 降级包装：查询失败按契约返回 {@code 0}，并留下 warn 级证据。
     *
     * <p>只捕获 {@link RuntimeException}（仓储层实际会抛的类型）；
     * {@link Error} 不捕——OOM 之类必须让进程暴露问题，不能伪装成「今天没待办」。
     */
    private long safeCount(String label, LongSupplier supplier) {
        try {
            return supplier.getAsLong();
        } catch (RuntimeException ex) {
            log.warn("[Home] 待办项 {} 查询失败，按契约 02 §B 降级为 0", label, ex);
            return 0L;
        }
    }
}
