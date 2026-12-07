package com.menuloop.shopping;

import com.fasterxml.jackson.core.type.TypeReference;
import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.enums.BatchSource;
import com.menuloop.domain.enums.IngredientCategory;
import com.menuloop.domain.enums.PurchaseState;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.Meal;
import com.menuloop.domain.model.Menu;
import com.menuloop.domain.model.MenuCycle;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.RecipeIngredient;
import com.menuloop.domain.model.ShoppingItem;
import com.menuloop.domain.model.ShoppingList;
import com.menuloop.inventory.InventoryService;
import com.menuloop.inventory.dto.BatchView;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.MenuCycleRepository;
import com.menuloop.repository.MenuRepository;
import com.menuloop.repository.ShoppingItemRepository;
import com.menuloop.repository.ShoppingListRepository;
import com.menuloop.service.IdempotencyService;
import com.menuloop.shopping.dto.ShoppingRequests;
import com.menuloop.shopping.dto.ShoppingViews;
import com.menuloop.execution.MenuQueryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * 采购清单服务（契约 {@code 02} §F · v1.10.0，需求 F02–F07）。
 *
 * <h3>五条不可妥协的约束</h3>
 *
 * <ol>
 *   <li><b>采购量只在服务端算</b>：合并、单位换算、FIFO 抵扣全部走
 *       {@link ShoppingCalcEngine} 的纯函数，本类只负责「装载 → 计算 → 落库 → 装配」。
 *       前端不得减（铁律 4）。</li>
 *   <li><b>入库只能调 C 的能力</b>：{@code InventoryService.replenish(..., idemKey = null)}
 *       （{@code 04 §13.2} F-i）。<b>绝不</b>自行 {@code new Batch(...)}。</li>
 *   <li><b>{@code familyId} 只从 {@code CurrentUserContext} 取</b>，请求体与路径里没有它（铁律 3）。</li>
 *   <li><b>同 {@code menuId} 的 generate 幂等复用同一份清单</b>：不新建第二份，
 *       否则 {@code GET /api/shopping-lists} 只能取到一份，另一份变孤儿。</li>
 *   <li><b>跨家庭一律 {@code 40301}</b>，不返回 404（避免枚举探测，契约 {@code 03}）。</li>
 * </ol>
 *
 * <h3>为什么内层幂等必须传 {@code null}（F-i，本轮最有价值的一条）</h3>
 *
 * <p>{@code replenish}/{@code deductFifo} 内部的幂等快照是 {@code REQUIRES_NEW}
 * （<b>独立提交</b>）。外层的业务事务回滚后快照<b>还在</b>，
 * 同 key 重试就会命中快照 → 返回「已入库/已扣减」而库存其实没动 ——
 * 这是静默坏库存，且只有「部分失败后重试」才触发，单看任一层代码都是对的。
 *
 * <p>防重由<b>外层</b>保证且已经足够：
 * <table border="1">
 *   <tr><th>操作</th><th>外层幂等</th><th>状态机闸门</th></tr>
 *   <tr><td>F06 purchase</td><td>{@code OP_PURCHASE_ITEM} + {@code Idempotency-Key}</td>
 *       <td>{@code item.state == PENDING}</td></tr>
 * </table>
 */
@Service
public class ShoppingService {

    private static final Logger log = LoggerFactory.getLogger(ShoppingService.class);

    /** 缺省采购保质期（契约 {@code 04} §13.1 F-c 钉死；{@code Ingredient} 无 shelfLife 字段，不加列）。 */
    public static final int DEFAULT_PURCHASE_SHELF_LIFE_DAYS = 7;

    /** 数量最多 3 位小数（契约 {@code 03} 校验规则）。 */
    private static final Pattern QUANTITY_PATTERN = Pattern.compile("^\\d+(\\.\\d{1,3})?$");

    /** 快照类型：{@code PurchaseEnvelope} 是 record，可安全反序列化（契约 14 §8.1 #17：不快照实体）。 */
    private static final TypeReference<ShoppingViews.PurchaseEnvelope> PURCHASE_TYPE =
            new TypeReference<>() {
            };

    private final ShoppingListRepository listRepository;
    private final ShoppingItemRepository itemRepository;
    private final BatchRepository batchRepository;
    private final MenuRepository menuRepository;
    private final MenuCycleRepository cycleRepository;
    private final InventoryService inventoryService;
    private final IdempotencyService idempotencyService;
    private final MenuQueryService menuQueryService;

    public ShoppingService(ShoppingListRepository listRepository,
                           ShoppingItemRepository itemRepository,
                           BatchRepository batchRepository,
                           MenuRepository menuRepository,
                           MenuCycleRepository cycleRepository,
                           InventoryService inventoryService,
                           IdempotencyService idempotencyService,
                           MenuQueryService menuQueryService) {
        this.listRepository = listRepository;
        this.itemRepository = itemRepository;
        this.batchRepository = batchRepository;
        this.menuRepository = menuRepository;
        this.cycleRepository = cycleRepository;
        this.inventoryService = inventoryService;
        this.idempotencyService = idempotencyService;
        this.menuQueryService = menuQueryService;
    }

    // ==================================================================
    // F02–F04 · POST /api/shopping-lists/generate
    // ==================================================================

    /**
     * 生成（或就地重算）采购清单。
     *
     * <p><b>幂等</b>：同一 {@code menuId} 重复调用<b>复用</b>同一份清单并就地重算
     * （v1.10.0 F-g / b5）。用户点两次「生成」不会得到两份清单。
     *
     * <p><b>v1.14.0</b>：只统计 {@code PENDING} 餐食（见 {@link #calculate}）。
     * 对账复用同一结果，已无待做餐食时清单逐步收敛为空。
     */
    @Transactional
    public ShoppingViews.GenerateEnvelope generate(String familyId, ShoppingRequests.Generate request) {
        String menuId = request == null ? null : request.menuId();
        Menu menu = menuQueryService.requireOwnedMenu(familyId, menuId);

        LocalDate today = LocalDate.now();
        List<ShoppingCalcEngine.CalculatedItem> fresh = calculate(familyId, menu, today);

        ShoppingList list = listRepository
                .findFirstByFamilyIdAndMenuIdOrderByCreatedAtDesc(familyId, menu.getId())
                .orElseGet(() -> listRepository.save(new ShoppingList(familyId, menu.getId())));

        // 与 F07 对账<b>同一条代码路径</b>（契约 02 §F 明文要求）：
        // 让「重新生成」与「对账刷新」的结果不可能出现两套语义。
        ShoppingCalcEngine.ReconcilePlan plan = ShoppingCalcEngine.planReconcile(
                toExistingItems(list.getItems()), fresh, hasPendingMeals(menu));
        applyPlan(list, plan, today);

        // saveAndFlush 而不是 save：新增行的 ID 在 flush 时才分配，
        // 而响应体紧接着就要装配（否则 API 会返回 "id": null）。
        list = listRepository.saveAndFlush(list);
        List<ShoppingViews.ShoppingItemView> items = toItemViews(list);
        log.info("[Shopping] 菜单 {} 的清单 {} 已生成/重算：{} 项（updated={}, added={}, cancelled={}）",
                menu.getId(), list.getId(), items.size(),
                plan.changed().updated(), plan.changed().added(), plan.changed().cancelled());

        return new ShoppingViews.GenerateEnvelope(
                list.getId(), list.getMenuId(), items, groupByCategory(items));
    }

    // ==================================================================
    // F05 · GET /api/shopping-lists?menuId=
    // ==================================================================

    /**
     * 采购清单详情。
     *
     * @param menuId <b>可选</b>（v1.10.0 b6 / F-h）：F11 多日菜单下必须能指定「哪一份」；
     *               缺省取家庭最新一份。无清单时 {@code list} 为显式 {@code null}
     */
    @Transactional(readOnly = true)
    public ShoppingViews.ShoppingListBody get(String familyId, String menuId) {
        if (menuId == null || menuId.isBlank()) {
            return listRepository.findFirstByFamilyIdOrderByCreatedAtDesc(familyId)
                    .map(this::toBody).orElse(null);
        }
        // 指定了 menuId 就必须校验菜单归属：否则「传别人的 menuId 得到空清单」
        // 会变成一种探测手段（能区分「该菜单存在但没有清单」与「根本不存在」）。
        // 契约 03：跨家庭一律 40301，不返回 404。
        Menu menu = menuQueryService.requireOwnedMenu(familyId, menuId);
        return listRepository
                .findFirstByFamilyIdAndMenuIdOrderByCreatedAtDesc(familyId, menu.getId())
                .map(this::toBody).orElse(null);
    }

    // ==================================================================
    // F05 · PUT /api/shopping-lists/items/{itemId}
    // ==================================================================

    /**
     * 修改采购项：三个字段<b>全部可选</b>，只更新出现的字段。
     *
     * <p><b>改 {@code purchaseQuantity} 不得反向改 {@code required/allocated}</b>：
     * 用户是在「我要买 3 个」这个层面覆盖，{@code required − allocated} 是服务端的事实。
     * 改写它会让下次对账把用户的覆盖<b>静默冲掉</b>。
     *
     * <p>置 {@code state = PURCHASED} 走本端点<b>不建批次</b>：这是「我在店里买了」的勾选，
     * {@code /purchase} 才是「加进冰箱」。
     */
    @Transactional
    public ShoppingViews.ShoppingItemView updateItem(String familyId, String itemId,
                                                     ShoppingRequests.UpdateItem request) {
        ShoppingItem item = requireOwnedItem(familyId, itemId);
        if (request == null) {
            return toItemView(item, loadIngredients(List.of(item)));
        }

        if (request.purchaseQuantity() != null && !request.purchaseQuantity().isBlank()) {
            BigDecimal value = parseNonNegative(request.purchaseQuantity());
            item.overridePurchaseQuantity(value);
        }
        if (request.state() != null && !request.state().isBlank()) {
            item.setState(parseState(request.state()));
        }
        if (request.note() != null) {
            item.setNote(request.note().isBlank() ? null : trimTo(request.note(), 200));
        }
        ShoppingItem saved = itemRepository.save(item);
        return toItemView(saved, loadIngredients(List.of(saved)));
    }

    // ==================================================================
    // F05 · POST /api/shopping-lists/items（手动添加）
    // ==================================================================

    /**
     * 手动添加采购项（v1.2 G1 / S1，{@code manual: true}）。
     *
     * <p><b>手动项的 {@code unit} 保留用户填的原单位，不换算到基准单位</b>：
     * 用户说「2 L」就该看到「2 L」，改成「2000 ml」是噪声。
     * 因此其 {@code unitNeedsConfirm} <b>恒为 false</b>
     * （它不来自配方合并，不存在跨维度歧义）。
     */
    @Transactional
    public ShoppingViews.ShoppingItemView addItem(String familyId, ShoppingRequests.AddItem request) {
        if (request == null || request.ingredientId() == null || request.ingredientId().isBlank()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "ingredientId is required");
        }
        BigDecimal quantity = parseNonNegative(request.purchaseQuantity());

        ShoppingList list = listRepository.findFirstByFamilyIdOrderByCreatedAtDesc(familyId)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_PARAMETERS,
                        "No shopping list found, generate one first"));

        String ingredientId = request.ingredientId().trim();
        Ingredient ingredient = menuQueryService.loadIngredients(Set.of(ingredientId)).get(ingredientId);
        Unit unit = parseUnitOrDefault(request.unit(), ingredient);

        ShoppingItem item = new ShoppingItem(list, ingredientId, quantity, unit);
        item.setManual(true);
        item.setNote(request.note() == null || request.note().isBlank()
                ? null : trimTo(request.note(), 200));
        // 手动项：required = 用户想买的量，allocated = 0 → purchase = required。
        // unitNeedsConfirm 恒 false（不来自配方合并，无跨维度歧义）。
        item.recalculate(BigDecimal.ZERO);
        item.setUnitNeedsConfirm(false);
        item.setAllocations(List.of());
        list.addItem(item);
        // 必须显式 persist：只靠父集合的级联也要等到事务提交才分配 ID，
        // 而响应体是在提交<b>之前</b>装配的 —— 那会让 API 返回 "id": null。
        ShoppingItem saved = itemRepository.save(item);

        Map<String, Ingredient> ingredients = new LinkedHashMap<>();
        if (ingredient != null) {
            ingredients.put(ingredient.getId(), ingredient);
        }
        return toItemView(saved, ingredients);
    }

    // ==================================================================
    // F06 · POST /api/shopping-lists/items/{itemId}/purchase
    // ==================================================================

    /**
     * 确认购买 → 入库（F06）。
     *
     * <ul>
     *   <li>{@code actualQuantity} 缺省 = {@code item.purchaseQuantity}；</li>
     *   <li>{@code expiryDate} 可选，缺省 {@code today + 7}（{@code 04 §13.1} F-c），
     *       过去日期 → {@code 40006}；</li>
     *   <li>以<b>实际数量</b>入库并回写 {@code actualQuantity}（需求 F06）；</li>
     *   <li>非 {@code PENDING} 项 → {@code 40931}；</li>
     *   <li>幂等：策略 A（{@code OP_PURCHASE_ITEM}），重复调用返回<b>首次结果</b>，不建第二个批次；</li>
     *   <li>入库<b>必须</b>调 {@code InventoryService.replenish(..., idemKey = null)}（F-i）。</li>
     * </ul>
     */
    @Transactional
    public ShoppingViews.PurchaseEnvelope purchase(String familyId, String itemId,
                                                   ShoppingRequests.Purchase request, String idemKey) {
        ShoppingItem item = requireOwnedItem(familyId, itemId);

        // 数量与日期在进入幂等之前校验：失败不占用 key，允许用户改了再重试
        BigDecimal actualQuantity = (request == null || request.actualQuantity() == null
                || request.actualQuantity().isBlank())
                ? item.getPurchaseQuantity()
                : parseQuantity(request.actualQuantity());
        if (actualQuantity == null || actualQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ApiException(ErrorCode.INVALID_QUANTITY);
        }
        LocalDate expiryDate = resolveExpiryDate(request == null ? null : request.expiryDate());

        return idempotencyService.execute(familyId, IdempotencyService.OP_PURCHASE_ITEM, idemKey,
                PURCHASE_TYPE, () -> doPurchase(familyId, item, actualQuantity, expiryDate));
    }

    private ShoppingViews.PurchaseEnvelope doPurchase(String familyId, ShoppingItem item,
                                                      BigDecimal actualQuantity, LocalDate expiryDate) {
        // 状态机闸门：非 PENDING 一律 40931（策略 A 的幂等之外的第二道防线）
        if (item.getState() != PurchaseState.PENDING) {
            throw new ApiException(ErrorCode.MEAL_ALREADY_COMPLETED,
                    "Shopping item already handled");
        }
        Unit unit = item.getUnit();
        if (unit == null) {
            throw new ApiException(ErrorCode.INVALID_UNIT);
        }

        // F-i：内层幂等必须关闭（idemKey = null），防重由外层 OP_PURCHASE_ITEM + 状态机保证
        BatchView batch = inventoryService.replenish(
                familyId, item.getIngredientId(), actualQuantity, unit, expiryDate,
                BatchSource.PURCHASE, null);

        item.setState(PurchaseState.PURCHASED);
        item.setActualQuantity(actualQuantity);
        ShoppingItem saved = itemRepository.save(item);

        ShoppingViews.PurchaseBatch batchView = new ShoppingViews.PurchaseBatch(
                batch.id(), batch.ingredientId(), batch.quantity(), batch.unit(),
                batch.expiryDate(), batch.source() == null ? null : batch.source().name());
        log.info("[Shopping] 采购项 {} 已入库：{} {} → 批次 {}（到期 {}）",
                saved.getId(), actualQuantity, unit.wire(), batch.id(), expiryDate);
        return new ShoppingViews.PurchaseEnvelope(
                toItemView(saved, loadIngredients(List.of(saved))), batchView);
    }

    // ==================================================================
    // F07 · POST /api/decisions/{id}/menu-changed（v1.10.0 F-d：对账 refresh）
    // ==================================================================

    /**
     * 对账刷新（不再是「菜单被改之后的联动」——系统里根本没有改菜单的接口）。
     *
     * <p>按<b>当前菜单 + 当前库存</b>重算一次，把差异收敛到 {@code PENDING} 项上，
     * 返回 {@code changed{updated,added,cancelled,untouched}} 让前端能说清「刷新改了什么」。
     *
     * <p>四条不变式见 {@link ShoppingCalcEngine#planReconcile}。
     * <b>不重跑 D05/E07</b>：对账不新增菜品，那一步无从执行（{@code 04 §14} 明文）。
     */
    @Transactional
    public ShoppingViews.ReconcileEnvelope reconcile(String familyId, String cycleId,
                                                     ShoppingRequests.Reconcile request) {
        Menu menu = resolveMenuForReconcile(familyId, cycleId, request == null ? null : request.menuId());

        LocalDate today = LocalDate.now();
        List<ShoppingCalcEngine.CalculatedItem> fresh = calculate(familyId, menu, today);

        ShoppingList list = listRepository
                .findFirstByFamilyIdAndMenuIdOrderByCreatedAtDesc(familyId, menu.getId())
                .orElseGet(() -> listRepository.save(new ShoppingList(familyId, menu.getId())));

        ShoppingCalcEngine.ReconcilePlan plan = ShoppingCalcEngine.planReconcile(
                toExistingItems(list.getItems()), fresh, hasPendingMeals(menu));
        applyPlan(list, plan, today);

        // 同 generate：新增行的 ID 要 flush 后才可用，而响应体紧接着装配
        list = listRepository.saveAndFlush(list);
        ShoppingViews.Changed changed = new ShoppingViews.Changed(
                plan.changed().updated(), plan.changed().added(),
                plan.changed().cancelled(), plan.changed().untouched());
        log.info("[Shopping] 对账完成 menu={} list={} changed={}", menu.getId(), list.getId(), changed);
        return new ShoppingViews.ReconcileEnvelope(toBody(list), changed);
    }

    /**
     * 解析要对账的菜单。
     *
     * <p>跨家庭的周期 → {@code 40301}（与「不存在」同码，避免枚举）；
     * 本家庭但该周期还没确认菜单 → {@code 40904}（写操作失败信号，message 说明原因）。
     */
    private Menu resolveMenuForReconcile(String familyId, String cycleId, String menuId) {
        if (menuId != null && !menuId.isBlank()) {
            return menuQueryService.requireOwnedMenu(familyId, menuId);
        }
        if (cycleId == null || cycleId.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "cycleId is required");
        }
        MenuCycle cycle = cycleRepository.findById(cycleId).orElse(null);
        if (cycle == null || !familyId.equals(cycle.getFamilyId())) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        return menuRepository.findByFamilyIdAndCycleId(familyId, cycle.getId())
                .orElseThrow(() -> new ApiException(ErrorCode.NO_VALID_CANDIDATES,
                        "This cycle has no confirmed menu yet"));
    }

    // ==================================================================
    // 内部：计算 / 落库计划 / 视图
    // ==================================================================

    /** 菜单里是否还有 {@code PENDING} 餐食（v1.14.0 对账上下文）。 */
    private static boolean hasPendingMeals(Menu menu) {
        List<Meal> meals = menu.getMeals() == null ? List.of() : menu.getMeals();
        return meals.stream().anyMatch(Meal::isPending);
    }

    /**
     * 装载需求与库存池，交给纯函数计算（本方法不含任何算法）。
     *
     * <p><b>v1.14.0</b>：只统计 {@code PENDING} 餐食的食材需求。已 {@code COMPLETED}
     * / {@code CANCELLED} 的餐食不再需要买菜——前者在 complete 时已扣过库存（F08），
     * 后者本就不该扣；把它们的食材再算进清单会凭空产出待购项（契约 04 §10）。
     */
    private List<ShoppingCalcEngine.CalculatedItem> calculate(String familyId, Menu menu, LocalDate today) {
        List<Meal> meals = menu.getMeals() == null ? List.of() : menu.getMeals();
        Set<String> recipeIds = new LinkedHashSet<>();
        for (Meal meal : meals) {
            if (meal.isPending() && meal.getRecipeId() != null) {
                recipeIds.add(meal.getRecipeId());
            }
        }
        Map<String, Recipe> recipes = menuQueryService.loadRecipes(recipeIds);

        List<ShoppingCalcEngine.Demand> demands = new ArrayList<>();
        for (Meal meal : meals) {
            if (!meal.isPending()) {
                continue;
            }
            Recipe recipe = recipes.get(meal.getRecipeId());
            if (recipe == null || recipe.getIngredients() == null) {
                continue;
            }
            for (RecipeIngredient line : recipe.getIngredients()) {
                // 断言：不乘 expectedDiners（v1.5.0 #13）。这里刻意不读 meal.getExpectedDiners()。
                demands.add(new ShoppingCalcEngine.Demand(
                        line.getIngredientId(), line.getUnit(), line.getQuantity()));
            }
        }

        List<Batch> pool = batchRepository.findAvailablePool(familyId, today);
        List<ShoppingCalcEngine.PoolBatch> poolBatches = new ArrayList<>(pool.size());
        for (Batch batch : pool) {
            poolBatches.add(new ShoppingCalcEngine.PoolBatch(
                    batch.getId(), batch.getIngredientId(), batch.getUnit(),
                    batch.getQuantity(), batch.getExpiryDate(), batch.getState()));
        }
        return ShoppingCalcEngine.buildShoppingList(demands, poolBatches, today);
    }

    /** 把领域实体转成对账快照（不把实体交给纯函数，避免懒加载与脏写）。 */
    private List<ShoppingCalcEngine.ExistingItem> toExistingItems(List<ShoppingItem> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<ShoppingCalcEngine.ExistingItem> result = new ArrayList<>(items.size());
        for (ShoppingItem item : items) {
            Unit unit = item.getUnit();
            List<ShoppingCalcEngine.AllocationLine> allocations = new ArrayList<>();
            for (ShoppingItem.Allocation allocation : item.getAllocations()) {
                allocations.add(new ShoppingCalcEngine.AllocationLine(
                        allocation.getBatchId(), allocation.getQuantity(), allocation.getExpiryDate()));
            }
            result.add(new ShoppingCalcEngine.ExistingItem(
                    item.getId(),
                    item.getIngredientId(),
                    unit == null ? Unit.Dimension.COUNT_PC : unit.dimension(),
                    item.getState(),
                    item.isManual(),
                    item.getRequiredQuantity(),
                    item.getAllocatedQuantity(),
                    item.getPurchaseQuantity(),
                    item.isUnitNeedsConfirm(),
                    allocations));
        }
        return result;
    }

    /** 执行对账计划（唯一的写路径，generate 与 menu-changed 共用）。 */
    private void applyPlan(ShoppingList list, ShoppingCalcEngine.ReconcilePlan plan, LocalDate today) {
        if (!plan.decisions().isEmpty()) {
            Map<String, ShoppingItem> byId = new LinkedHashMap<>();
            for (ShoppingItem item : list.getItems()) {
                byId.put(item.getId(), item);
            }
            for (ShoppingCalcEngine.ReconcileDecision decision : plan.decisions()) {
                ShoppingItem item = byId.get(decision.itemId());
                if (item == null) {
                    continue;
                }
                switch (decision.action()) {
                    case CANCEL -> item.setState(PurchaseState.CANCELLED);
                    case UPDATE -> {
                        ShoppingCalcEngine.CalculatedItem target = decision.target();
                        item.setUnit(target.unit());
                        item.setRequiredQuantity(target.requiredQuantity());
                        item.recalculate(target.allocatedQuantity());
                        item.setUnitNeedsConfirm(target.unitNeedsConfirm());
                        item.setAllocations(toAllocations(target.allocations()));
                        // 服务端重算，不叠加（04 §14 ELSE 分支）
                        item.overridePurchaseQuantity(target.purchaseQuantity());
                    }
                    case KEEP -> {
                        // 一个字节都不动
                    }
                }
            }
        }

        for (ShoppingCalcEngine.CalculatedItem added : plan.additions()) {
            ShoppingItem item = new ShoppingItem(list, added.ingredientId(),
                    added.requiredQuantity(), added.unit());
            item.recalculate(added.allocatedQuantity());
            item.setUnitNeedsConfirm(added.unitNeedsConfirm());
            item.setAllocations(toAllocations(added.allocations()));
            item.overridePurchaseQuantity(added.purchaseQuantity());
            item.setManual(false);
            list.addItem(item);
        }
    }

    private static List<ShoppingItem.Allocation> toAllocations(
            List<ShoppingCalcEngine.AllocationLine> lines) {
        List<ShoppingItem.Allocation> result = new ArrayList<>();
        if (lines != null) {
            for (ShoppingCalcEngine.AllocationLine line : lines) {
                result.add(new ShoppingItem.Allocation(line.batchId(), line.quantity(), line.expiryDate()));
            }
        }
        return result;
    }

    private ShoppingViews.ShoppingListBody toBody(ShoppingList list) {
        List<ShoppingViews.ShoppingItemView> items = toItemViews(list);
        return new ShoppingViews.ShoppingListBody(
                list.getId(), list.getMenuId(), items, groupByCategory(items));
    }

    private List<ShoppingViews.ShoppingItemView> toItemViews(ShoppingList list) {
        List<ShoppingItem> items = list.getItems() == null ? List.of() : list.getItems();
        Map<String, Ingredient> ingredients = loadIngredients(items);
        List<ShoppingViews.ShoppingItemView> views = new ArrayList<>(items.size());
        for (ShoppingItem item : items) {
            views.add(toItemView(item, ingredients));
        }
        return List.copyOf(views);
    }

    private ShoppingViews.ShoppingItemView toItemView(ShoppingItem item, Map<String, Ingredient> ingredients) {
        Ingredient ingredient = ingredients.get(item.getIngredientId());
        List<ShoppingViews.AllocationView> allocations = new ArrayList<>();
        for (ShoppingItem.Allocation allocation : item.getAllocations()) {
            allocations.add(new ShoppingViews.AllocationView(
                    allocation.getBatchId(), allocation.getQuantity(), allocation.getExpiryDate()));
        }
        return new ShoppingViews.ShoppingItemView(
                item.getId(),
                item.getIngredientId(),
                ingredient == null ? null : ingredient.getName(),
                ingredient == null ? null : ingredient.getCategory(),
                item.getRequiredQuantity(),
                item.getAllocatedQuantity(),
                item.getPurchaseQuantity(),
                item.getUnit() == null ? null : item.getUnit().wire(),
                item.isUnitNeedsConfirm(),
                item.getState(),
                item.isManual(),
                item.getNote(),
                item.getActualQuantity(),
                List.copyOf(allocations));
    }

    /** 批量取食材（禁止 N+1，契约 {@code 14} §8.1 #18）。 */
    private Map<String, Ingredient> loadIngredients(List<ShoppingItem> items) {
        Set<String> ids = new LinkedHashSet<>();
        for (ShoppingItem item : items) {
            if (item.getIngredientId() != null) {
                ids.add(item.getIngredientId());
            }
        }
        return menuQueryService.loadIngredients(ids);
    }

    /**
     * 按类别分组（F05「采购项按类别分组，便于线下采购」）。
     *
     * <p>用 {@link TreeMap} 让 key 的字母序稳定（每次刷新顺序一致，前端不会「跳」）；
     * 无食材主数据可查的项归入 {@code OTHER}。
     */
    private static Map<String, List<ShoppingViews.ShoppingItemView>> groupByCategory(
            List<ShoppingViews.ShoppingItemView> items) {
        Map<String, List<ShoppingViews.ShoppingItemView>> grouped = new TreeMap<>();
        for (ShoppingViews.ShoppingItemView item : items) {
            IngredientCategory category = item.category();
            String key = category == null ? IngredientCategory.OTHER.name() : category.name();
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(item);
        }
        Map<String, List<ShoppingViews.ShoppingItemView>> result = new LinkedHashMap<>();
        for (Map.Entry<String, List<ShoppingViews.ShoppingItemView>> entry : grouped.entrySet()) {
            result.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return result;
    }

    // ==================================================================
    // 归属校验 / 校验工具
    // ==================================================================

    /** 取本家庭采购项；不属于本家庭（含不存在）一律 {@code 40301}。 */
    private ShoppingItem requireOwnedItem(String familyId, String itemId) {
        if (itemId == null || itemId.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "itemId is required");
        }
        ShoppingItem item = itemRepository.findById(itemId).orElse(null);
        if (item == null) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        ShoppingList list = item.getShoppingList();
        if (list == null || !familyId.equals(list.getFamilyId())) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        return item;
    }

    /**
     * 到期日：可选，缺省 {@code today + 7}（{@code 04 §13.1} F-c）。
     *
     * <p>沿用契约 {@code 03} 的边界：「允许等于今天，只拒绝过去」。
     */
    static LocalDate resolveExpiryDate(String raw) {
        LocalDate today = LocalDate.now();
        if (raw == null || raw.isBlank()) {
            return today.plusDays(DEFAULT_PURCHASE_SHELF_LIFE_DAYS);
        }
        try {
            LocalDate date = LocalDate.parse(raw.trim());
            if (date.isBefore(today)) {
                throw new ApiException(ErrorCode.EXPIRY_IN_PAST);
            }
            return date;
        } catch (DateTimeParseException ex) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Invalid expiryDate format");
        }
    }

    /** 数量：十进制字符串、{@code > 0}、最多 3 位小数（40004）。 */
    private static BigDecimal parseQuantity(String raw) {
        if (raw == null || !QUANTITY_PATTERN.matcher(raw.trim()).matches()) {
            throw new ApiException(ErrorCode.INVALID_QUANTITY);
        }
        BigDecimal value = new BigDecimal(raw.trim());
        if (value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ApiException(ErrorCode.INVALID_QUANTITY);
        }
        return value;
    }

    /** 允许 0（用户可能把「要买 0 个」当作取消买的意图），拒绝负数。 */
    private static BigDecimal parseNonNegative(String raw) {
        if (raw == null || !QUANTITY_PATTERN.matcher(raw.trim()).matches()) {
            throw new ApiException(ErrorCode.INVALID_QUANTITY);
        }
        return new BigDecimal(raw.trim());
    }

    private static PurchaseState parseState(String raw) {
        try {
            return PurchaseState.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Invalid state");
        }
    }

    private static Unit parseUnitOrDefault(String raw, Ingredient ingredient) {
        if (raw != null && !raw.isBlank()) {
            Unit parsed = Unit.parseOrNull(raw);
            if (parsed == null) {
                throw new ApiException(ErrorCode.INVALID_UNIT);
            }
            return parsed;
        }
        if (ingredient != null && ingredient.getDefaultUnit() != null) {
            return ingredient.getDefaultUnit();
        }
        return Unit.PC;
    }

    private static String trimTo(String value, int max) {
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }
}
