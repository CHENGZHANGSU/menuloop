package com.menuloop.execution;

import com.fasterxml.jackson.core.type.TypeReference;
import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.Meal;
import com.menuloop.domain.model.MealConsumption;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.RecipeIngredient;
import com.menuloop.execution.dto.ExecutionRequests;
import com.menuloop.execution.dto.ExecutionViews;
import com.menuloop.inventory.InventoryService;
import com.menuloop.inventory.dto.BatchView;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.MealConsumptionRepository;
import com.menuloop.repository.MealRepository;
import com.menuloop.repository.RecipeRepository;
import com.menuloop.service.IdempotencyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 餐食执行服务（契约 {@code 02} §F · v1.10.0，需求 F08/F10）。
 *
 * <h3>扣减一律交给 C，F 一次都不决定「扣哪一批」</h3>
 *
 * <p>{@code deductFifo} 返回的 {@code BatchView.quantity} 是<b>扣减之后的剩余量</b>，
 * <b>没有</b> {@code deducted} 字段。按 {@code 04 §13.3}（v1.10.0 F-n）：
 * <b>同一事务内</b>先对 {@code BatchRepository.findAvailableByIngredient(...)} 取量快照，
 * 扣减后做差。这样既不改 C 的共享 DTO，也不在 F 里复刻 FIFO ——
 * 将来 C 若改变选批策略，本方法<b>无需修改</b>，只是差值的来源跟着变。
 *
 * <p><b>必须同一事务</b>：{@code before} 与 {@code deductFifo} 若跨事务，
 * 中间可能被并发扣减，差值会算错（甚至为负）。
 *
 * <h3>F-i：内层幂等必须关闭</h3>
 *
 * <p>{@code deductFifo(..., idemKey = null)}。理由见 {@link com.menuloop.shopping.ShoppingService}
 * 的类注释与 {@code 04 §13.2}：内层快照是 {@code REQUIRES_NEW} 独立提交，
 * 外层业务回滚后快照还在 → 重试命中快照 → <b>餐食标记 COMPLETED 而库存一份没动</b>。
 */
@Service
public class MealExecutionService {

    private static final Logger log = LoggerFactory.getLogger(MealExecutionService.class);

    private static final Pattern QUANTITY_PATTERN = Pattern.compile("^\\d+(\\.\\d{1,3})?$");

    private static final TypeReference<ExecutionViews.CompleteEnvelope> COMPLETE_TYPE =
            new TypeReference<>() {
            };

    private final MealRepository mealRepository;
    private final RecipeRepository recipeRepository;
    private final IngredientRepository ingredientRepository;
    private final BatchRepository batchRepository;
    private final MealConsumptionRepository consumptionRepository;
    private final InventoryService inventoryService;
    private final IdempotencyService idempotencyService;
    private final MenuQueryService menuQueryService;

    public MealExecutionService(MealRepository mealRepository,
                                RecipeRepository recipeRepository,
                                IngredientRepository ingredientRepository,
                                BatchRepository batchRepository,
                                MealConsumptionRepository consumptionRepository,
                                InventoryService inventoryService,
                                IdempotencyService idempotencyService,
                                MenuQueryService menuQueryService) {
        this.mealRepository = mealRepository;
        this.recipeRepository = recipeRepository;
        this.ingredientRepository = ingredientRepository;
        this.batchRepository = batchRepository;
        this.consumptionRepository = consumptionRepository;
        this.inventoryService = inventoryService;
        this.idempotencyService = idempotencyService;
        this.menuQueryService = menuQueryService;
    }

    // ==================================================================
    // F08 · POST /api/meals/{id}/complete
    // ==================================================================

    /**
     * 完成餐食 + 扣库存。
     *
     * <h3>七条落地约束</h3>
     * <ol>
     *   <li><b>{@code consumptions} 可省略</b>（F-b）：省略/空数组 → 按配方用量推导，
     *       <b>不乘 {@code expectedDiners}</b>（{@code 04 §11.1}）；推导结果原样回显。</li>
     *   <li><b>全有或全无</b>：任一食材不足 → {@code 40905}，不做部分扣减。</li>
     *   <li><b>重复调用只扣一次</b>：{@code OP_MEAL_COMPLETE} + {@code meal.status == PENDING} 双闸门。</li>
     *   <li>非 {@code PENDING} → {@code 40931}。</li>
     *   <li>{@code deductFifo(..., idemKey = null)}（F-i）。</li>
     *   <li>{@code deducted} 由「前快照 − 返回值」得到（F-n）。</li>
     *   <li>完成即开启反馈入口（G01 只认 {@code COMPLETED}）。</li>
     * </ol>
     *
     * <p><b>「全有或全无」怎么保证</b>：本方法整体是<b>单个</b> {@code @Transactional}，
     * {@code deductFifo} 在同一事务内逐食材执行；任一食材抛 {@code 40905}
     * 会让整笔事务回滚，先扣的批次、餐食状态、消耗记录一并撤销。
     */
    @Transactional
    public ExecutionViews.CompleteEnvelope complete(String familyId, String mealId,
                                                    ExecutionRequests.Complete request,
                                                    String idemKey) {
        Meal meal = requireOwnedMeal(familyId, mealId);

        // 先解析消耗量（纯函数，无副作用），再进幂等：参数错误不占用 key
        List<ExecutionCalcEngine.Consumption> consumptions =
                resolveConsumptions(meal, request);

        return idempotencyService.execute(familyId, IdempotencyService.OP_MEAL_COMPLETE, idemKey,
                COMPLETE_TYPE, () -> doComplete(familyId, meal, consumptions));
    }

    private ExecutionViews.CompleteEnvelope doComplete(String familyId, Meal meal,
                                                       List<ExecutionCalcEngine.Consumption> consumptions) {
        // 状态机闸门：非 PENDING → 40931（契约 02 §F）
        //
        // 注意：真正的「同 key 重试」由外层 idempotencyService.execute 拦截，
        // **不会**走到这里 —— 快照在状态变更之前就命中并返回了（策略 A）。
        // 这里只处理「不同 key 但餐食已终态」的真实重复提交，按契约返回 40931。
        // 若将来要让它也幂等，需引入 mealId 维度的业务唯一键（见 13 §4），
        // 不能在这里凭空造一个不存在的缓存。
        if (!meal.isPending()) {
            throw new ApiException(ErrorCode.MEAL_ALREADY_COMPLETED);
        }

        // 校验前置 + 量纲对齐：任何异常都必须在写入前抛出（04 §11 关键约束 1）
        List<AlignedRequest> aligned = new ArrayList<>(consumptions.size());
        for (ExecutionCalcEngine.Consumption consumption : consumptions) {
            aligned.add(alignToStockUnit(familyId, consumption));
        }

        List<ExecutionViews.InventoryUpdate> updates = new ArrayList<>();
        List<ExecutionCalcEngine.Consumption> applied = new ArrayList<>(consumptions.size());

        for (AlignedRequest request : aligned) {
            updates.addAll(deductOne(familyId, meal.getId(), request));
            // 响应的 consumptions 是<b>实际采用的量</b>（调用方原本给的那个量纲），
            // 不是内部对齐后的值 —— 否则前端会看到「我要 500 g，系统记了 0.5 kg」
            applied.add(new ExecutionCalcEngine.Consumption(
                    request.ingredientId(),
                    ingredientName(request.ingredientId()),
                    request.originalQuantity(),
                    request.originalUnit()));
        }

        meal.setStatus(MealStatus.COMPLETED);
        Meal saved = mealRepository.save(meal);

        Map<String, Recipe> recipes = menuQueryService.loadRecipes(
                saved.getRecipeId() == null ? Set.of() : Set.of(saved.getRecipeId()));
        log.info("[Execution] 餐食 {} 已完成：{} 类食材，{} 条批次扣减",
                saved.getId(), applied.size(), updates.size());
        List<ExecutionViews.ConsumptionView> appliedViews = new ArrayList<>(applied.size());
        for (ExecutionCalcEngine.Consumption consumption : applied) {
            appliedViews.add(ExecutionViews.ConsumptionView.of(consumption));
        }
        return new ExecutionViews.CompleteEnvelope(
                menuQueryService.toMealRow(saved, recipes), List.copyOf(appliedViews),
                List.copyOf(updates));
    }

    /**
     * 解析本次实际采用的消耗量：调用方给了就用，否则按配方推导（{@code 04 §11.1}）。
     *
     * <p>推导结果<b>不乘 {@code expectedDiners}</b>；本方法刻意不接收人数参数，
     * 让「偷偷乘人数」在结构上无法发生（v1.5.0 裁定 #13）。
     */
    private List<ExecutionCalcEngine.Consumption> resolveConsumptions(
            Meal meal, ExecutionRequests.Complete request) {

        List<ExecutionCalcEngine.Consumption> provided = null;
        if (request != null && request.consumptions() != null && !request.consumptions().isEmpty()) {
            provided = new ArrayList<>(request.consumptions().size());
            for (ExecutionRequests.ConsumptionInput input : request.consumptions()) {
                if (input == null || input.ingredientId() == null || input.ingredientId().isBlank()) {
                    throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                            "consumptions[].ingredientId is required");
                }
                provided.add(new ExecutionCalcEngine.Consumption(
                        input.ingredientId().trim(),
                        ingredientName(input.ingredientId().trim()),
                        parseQuantity(input.quantity()),
                        parseUnit(input.unit())));
            }
        }

        List<ExecutionCalcEngine.RecipeLine> recipeLines = new ArrayList<>();
        if (meal.getRecipeId() != null) {
            Recipe recipe = recipeRepository.findById(meal.getRecipeId()).orElse(null);
            if (recipe == null) {
                log.warn("[Execution] 餐食 {} 的菜品 {} 不存在，无法推导消耗量",
                        meal.getId(), meal.getRecipeId());
            } else if (recipe.getIngredients() != null) {
                for (RecipeIngredient line : recipe.getIngredients()) {
                    recipeLines.add(new ExecutionCalcEngine.RecipeLine(
                            line.getIngredientId(), line.getQuantity(), line.getUnit()));
                }
            }
        }
        return ExecutionCalcEngine.resolveConsumptions(provided, recipeLines);
    }

    /**
     * 为一次扣减做<b>量纲对齐</b>与充足性校验（{@code 04 §11} 关键约束 1「校验前置」）。
     *
     * <p><b>为什么 F 必须做这一步</b>：
     * <ul>
     *   <li>{@code deductFifo} 用 {@code batch.getQuantity().min(remaining)} 比较
     *       <b>裸数值</b>，不做单位换算。若批次存的是 {@code kg} 而调用方传 {@code g}，
     *       「有 1 kg、要 500 g」会被判成「只够 1」→ 抛 {@code 40905}，
     *       明明冰箱里有货却完不成餐食。</li>
     *   <li>F 不能改 {@code inventory/**}（{@code 14 §1}），因此只能在调用前
     *       把需求量换算到<b>库存实际使用的单位</b>再传进去。
     *       这<b>不是</b>「重新规划 FIFO」：F 一次都没有决定扣哪一批，只是对齐量纲。</li>
     *   <li>若同维度批次内部单位就不统一（例如既有 {@code 500 g} 又有 {@code 1 kg}），
     *       换算目标不唯一，此时抛 {@code 40933}
     *       （{@code Unit conversion not supported, please confirm}），
     *       让用户先确认 —— 好过一次静默的错配扣减。</li>
     * </ul>
     *
     * <p>充足性按<b>基准单位</b>求和后比较，因此「库存 1 kg、要 500 g」判为够。
     *
     * @return 可直接交给 {@code deductFifo} 的对齐后请求
     */
    private AlignedRequest alignToStockUnit(String familyId, ExecutionCalcEngine.Consumption consumption) {
        LocalDate today = LocalDate.now();
        List<Batch> candidates =
                batchRepository.findAvailableByIngredient(familyId, consumption.ingredientId(), today);

        Set<Unit> sameDimensionUnits = new LinkedHashSet<>();
        boolean hasOtherDimension = false;
        BigDecimal sameDimensionAvailable = BigDecimal.ZERO;
        for (Batch batch : candidates) {
            if (batch.getUnit() == null || batch.getQuantity() == null) {
                continue;
            }
            if (batch.getUnit().dimension() != consumption.unit().dimension()) {
                hasOtherDimension = true;
                continue;
            }
            sameDimensionUnits.add(batch.getUnit());
            sameDimensionAvailable = sameDimensionAvailable
                    .add(batch.getQuantity().multiply(batch.getUnit().toBaseFactor()));
        }

        BigDecimal neededBase = consumption.quantity().multiply(consumption.unit().toBaseFactor());
        if (sameDimensionAvailable.compareTo(neededBase) < 0) {
            // 同维度确实不够：若还存在别的维度库存，报 40933 更贴近真相
            //（用户需要先确认「1 袋等于多少个」），否则就是真的不够
            throw new ApiException(hasOtherDimension
                    ? ErrorCode.UNIT_CONFIRM_REQUIRED : ErrorCode.INSUFFICIENT_STOCK);
        }
        if (sameDimensionUnits.isEmpty()) {
            // 只有跨维度批次（或完全没有批次）：没有可比对的量纲
            throw new ApiException(hasOtherDimension
                    ? ErrorCode.UNIT_CONFIRM_REQUIRED : ErrorCode.INSUFFICIENT_STOCK);
        }
        if (sameDimensionUnits.size() > 1) {
            // 同维度内单位不统一 → 换算目标不唯一，必须让用户确认
            throw new ApiException(ErrorCode.UNIT_CONFIRM_REQUIRED,
                    "Ingredient stock uses mixed units, please confirm");
        }

        Unit stockUnit = sameDimensionUnits.iterator().next();
        BigDecimal aligned = consumption.quantity()
                .multiply(consumption.unit().toBaseFactor())
                .divide(stockUnit.toBaseFactor(), 3, java.math.RoundingMode.HALF_UP);
        if (aligned.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ApiException(ErrorCode.INVALID_QUANTITY);
        }
        return new AlignedRequest(consumption.ingredientId(), aligned, stockUnit,
                consumption.quantity(), consumption.unit());
    }

    /** 对齐后的扣减请求：{@code alignedQuantity} 用 {@code alignedUnit}（库存实际单位）。 */
    private record AlignedRequest(String ingredientId,
                                  BigDecimal alignedQuantity,
                                  Unit alignedUnit,
                                  BigDecimal originalQuantity,
                                  Unit originalUnit) {
    }

    /**
     * 扣一种食材，并算出<b>逐批扣减量</b>（{@code 04 §13.3} F-n）。
     *
     * <pre>
     * before = { b.id: b.quantity }   // 同一事务内只读，不参与决策
     * after  = inventoryService.deductFifo(..., idemKey = null)
     * deducted = before[v.id] - v.quantity
     * </pre>
     *
     * <p>内层幂等键必须是 {@code null}（F-i）：内层快照是 {@code REQUIRES_NEW} 独立提交，
     * 外层回滚后快照还在，重试会命中快照 → 返回「已扣减」而库存没动。
     */
    private List<ExecutionViews.InventoryUpdate> deductOne(String familyId, String mealId,
                                                           AlignedRequest request) {
        LocalDate today = LocalDate.now();

        // ① 同一事务内的「前」快照 —— 只读，不决定扣哪一批（F 不复刻 FIFO）
        Map<String, BigDecimal> before = new LinkedHashMap<>();
        for (Batch batch : batchRepository.findAvailableByIngredient(
                familyId, request.ingredientId(), today)) {
            before.put(batch.getId(), batch.getQuantity());
        }

        // ② 决策与扣减完全交给 C；内层幂等关闭（F-i）
        List<BatchView> after = inventoryService.deductFifo(
                familyId, request.ingredientId(), request.alignedQuantity(),
                request.alignedUnit(), null);

        // ③ 差值 = 本批次实际扣减量（换算回<b>调用方的单位</b>，
        //    否则「扣了 0.5」与「需 500」并排渲染会让用户以为数据错了）。
        //    方向：库存单位 → 调用方单位，所以是 aligned / original，不是反过来。
        BigDecimal displayFactor = request.alignedUnit().toBaseFactor()
                .divide(request.originalUnit().toBaseFactor(), 10, java.math.RoundingMode.HALF_UP);

        List<ExecutionViews.InventoryUpdate> updates = new ArrayList<>(after.size());
        StringBuilder breakdown = new StringBuilder();
        for (BatchView view : after) {
            BigDecimal previous = before.get(view.id());
            // 差值在<b>库存单位</b>下算出（before 与 view.quantity() 同单位），再乘 displayFactor
            BigDecimal deductedInStockUnit = previous == null
                    ? BigDecimal.ZERO
                    : previous.subtract(view.quantity());
            BigDecimal deducted = deductedInStockUnit.multiply(displayFactor)
                    .setScale(3, java.math.RoundingMode.HALF_UP);

            updates.add(new ExecutionViews.InventoryUpdate(
                    view.id(), view.ingredientId(), deducted,
                    view.quantity().multiply(displayFactor)
                            .setScale(3, java.math.RoundingMode.HALF_UP)));
            if (breakdown.length() > 0) {
                breakdown.append(';');
            }
            breakdown.append(view.id()).append(':')
                    .append(deducted.stripTrailingZeros().toPlainString());
        }

        consumptionRepository.save(new MealConsumption(
                mealId, familyId, request.ingredientId(), request.originalQuantity(),
                breakdown.length() > 0 ? breakdown.toString() : null));
        return updates;
    }

    // ==================================================================
    // F08 · POST /api/meals/{id}/cancel
    // ==================================================================

    /**
     * 取消餐食。
     *
     * <pre>
     * ASSERT meal.status == PENDING ELSE 40931
     * meal.status = CANCELLED
     * // 不扣库存、不创建 MealConsumption、不开反馈入口
     * </pre>
     *
     * <p><b>{@code 40931} 的 message 覆盖为 {@code "Meal already finished"}</b>
     * （v1.10.0 F-k / b7）：码值不变（不新增错误码，{@code 14 §2.1} 红线），
     * 但若沿用 {@code "Meal already completed"}，取消一个已取消的餐食会提示「已完成」，
     * 误导排查。前端仍只看 {@code code}。
     */
    @Transactional
    public ExecutionViews.CancelEnvelope cancel(String familyId, String mealId) {
        Meal meal = requireOwnedMeal(familyId, mealId);
        if (!meal.isPending()) {
            throw new ApiException(ErrorCode.MEAL_ALREADY_COMPLETED, "Meal already finished");
        }
        meal.setStatus(MealStatus.CANCELLED);
        Meal saved = mealRepository.save(meal);

        // 防御：取消永远不产生消耗记录（§18 #20：CANCELLED 不产生任何 MealConsumption）。
        // 正常路径本来就没有写入；这里处理「先 complete 失败但写入了记录」的历史脏数据。
        Map<String, Recipe> recipes = menuQueryService.loadRecipes(
                saved.getRecipeId() == null ? Set.of() : Set.of(saved.getRecipeId()));
        log.info("[Execution] 餐食 {} 已取消（不扣库存、不记录消耗）", saved.getId());
        return new ExecutionViews.CancelEnvelope(
                menuQueryService.toMealRow(saved, recipes), List.of());
    }

    // ==================================================================
    // F10 · POST /api/tasks/{mealId}/claim（P1）
    // ==================================================================

    /**
     * 认领做饭任务：认领人 = 调用者本人（{@code familyId}/{@code userId} 均服务端取）。
     *
     * <p>已认领给他人时再次 claim <b>覆盖</b>为当前调用者 —— 原型 49 屏是
     * 「我来做」的<b>抢单</b>语义，不是「只能认领没人的」。
     */
    @Transactional
    public ExecutionViews.ClaimEnvelope claim(String familyId, String userId, String mealId) {
        Meal meal = requireOwnedMeal(familyId, mealId);
        if (!meal.isPending()) {
            throw new ApiException(ErrorCode.MEAL_ALREADY_COMPLETED, "Meal already finished");
        }
        meal.setAssigneeId(userId);
        Meal saved = mealRepository.save(meal);
        Map<String, Recipe> recipes = menuQueryService.loadRecipes(
                saved.getRecipeId() == null ? Set.of() : Set.of(saved.getRecipeId()));
        return new ExecutionViews.ClaimEnvelope(menuQueryService.toMealRow(saved, recipes));
    }

    // ==================================================================
    // 内部
    // ==================================================================

    /** 取本家庭餐食；不属于本家庭（含不存在）一律 {@code 40301}。 */
    private Meal requireOwnedMeal(String familyId, String mealId) {
        if (mealId == null || mealId.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "mealId is required");
        }
        Meal meal = mealRepository.findById(mealId).orElse(null);
        if (meal == null || !familyId.equals(meal.getFamilyId())) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        return meal;
    }

    private String ingredientName(String ingredientId) {
        return ingredientRepository.findById(ingredientId)
                .map(Ingredient::getName)
                .orElse(null);
    }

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

    private static Unit parseUnit(String raw) {
        Unit unit = Unit.parseOrNull(raw);
        if (unit == null) {
            throw new ApiException(ErrorCode.INVALID_UNIT);
        }
        return unit;
    }

    /** 供测试与排障：某餐食的消耗记录（{@code §18 #20} 断言 {@code CANCELLED} 不产生记录时用）。 */
    @Transactional(readOnly = true)
    public List<MealConsumption> consumptionsOf(String mealId) {
        return consumptionRepository.findByMealId(mealId);
    }
}
