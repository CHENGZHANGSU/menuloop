package com.menuloop.inventory;

import com.fasterxml.jackson.core.type.TypeReference;
import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.enums.BatchSource;
import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.IngredientCategory;
import com.menuloop.domain.enums.StorageLocation;
import com.menuloop.domain.enums.StorageStatus;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.inventory.dto.BatchView;
import com.menuloop.inventory.dto.InventoryRequests;
import com.menuloop.inventory.dto.InventoryViews;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.service.IdempotencyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 库存业务服务（模块 C，需求 C01–C07 + 裁定 C-b 的内部能力）。
 *
 * <h3>不可妥协的约束（违反即返工）</h3>
 * <ol>
 *   <li><b>{@code familyId} 由调用方从 {@code CurrentUserContext.requireFamilyId()} 取</b>，
 *       本类只接受方法参数，绝不接受请求参数里的 familyId（铁律 3）。</li>
 *   <li><b>临期判定只走 {@link ExpiryCalculator}</b>：本类不出现任何
 *       {@code ChronoUnit.DAYS.between} 或自行比较日期差的逻辑。{@code storageStatus} /
 *       {@code remainingDays} 全部委托它计算。</li>
 *   <li><b>{@code quantity} 一律 {@link BigDecimal}</b>，不经 double（铁律 6）。
 *       全局 {@code JacksonConfig} 负责序列化成十进制字符串。</li>
 *   <li><b>批量建 Map 禁止 N+1</b>（契约 14 §8.1 #18）：列表/临期看板需要
 *       {@code ingredientName}/{@code category}，用一次 {@code findAllById} 建 Map。</li>
 *   <li><b>跨家庭访问 {@code 40301}</b>（契约 03）：归属校验失败一律抛
 *       {@code FAMILY_ISOLATED}，不返回 404，避免枚举探测。</li>
 *   <li><b>软删除</b>（C02）：DELETE 只把 {@code state} 置为 {@code DISCARDED}，不物理删除。</li>
 *   <li><b>食材主数据全局共享</b>：按 {@code normalizedName} 去重 upsert，杜绝重复插入。</li>
 * </ol>
 *
 * <h3>事务边界</h3>
 * 写方法标 {@code @Transactional}（{@code 04 §11} 要求「全有或全无」）。
 * 读方法不标类级事务——HomeService 踩过的坑：只读查询各自成事务，避免
 * 单个降级失败污染整个事务。本服务读方法没有降级语义，但保持同样风格。
 */
@Service
public class InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryService.class);

    /** 数量最多 3 位小数（契约 {@code 03} 校验规则）。 */
    private static final Pattern QUANTITY_PATTERN =
            Pattern.compile("^\\d+(\\.\\d{1,3})?$");

    /** HTTP 录入操作标识（与内部入库分开，避免同 key 跨入口互相命中快照）。 */
    public static final String OP_CREATE = "INVENTORY_CREATE";
    /** HTTP 修改操作标识。 */
    public static final String OP_UPDATE = "INVENTORY_UPDATE";
    /** 内部能力：入库操作标识（供幂等键隔离）。 */
    public static final String OP_REPLENISH = "INVENTORY_REPLENISH";
    /** 内部能力：扣减操作标识。 */
    public static final String OP_DEDUCT_FIFO = "INVENTORY_DEDUCT_FIFO";

    /** 结果类型快照：供 IdempotencyService 反序列化（DTO/Map，不快照 JPA 实体，契约 #17）。 */
    private static final TypeReference<BatchView> BATCH_VIEW_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<List<BatchView>> BATCH_VIEW_LIST_TYPE = new TypeReference<>() {
    };

    private final BatchRepository batchRepository;
    private final IngredientRepository ingredientRepository;
    private final ExpiryCalculator expiryCalculator;
    private final IdempotencyService idempotencyService;

    public InventoryService(BatchRepository batchRepository,
                            IngredientRepository ingredientRepository,
                            ExpiryCalculator expiryCalculator,
                            IdempotencyService idempotencyService) {
        this.batchRepository = batchRepository;
        this.ingredientRepository = ingredientRepository;
        this.expiryCalculator = expiryCalculator;
        this.idempotencyService = idempotencyService;
    }

    // ==================================================================
    // C01/C03 · POST /api/inventory
    // ==================================================================

    /**
     * 录入食材（新建批次）+ 食材主数据自动扩充（C01/C03）。
     *
     * <p>{@code familyId} 必须是 {@code CurrentUserContext.requireFamilyId()} 的值；
     * 本方法不做权限校验——ADMIN 由 Controller 的 {@code requireAdmin()} 保证。
     *
     * <p>写操作接入 {@link IdempotencyService}（策略 A：同 key 返回首次结果）。
     */
    @Transactional
    public BatchView create(String familyId, InventoryRequests.Create request, String idemKey) {
        // 校验前置：任何失败都不产生副作用（幂等键也不会被占用，IdempotencyService 失败即释放）
        String ingredientName = requireText(request.ingredientName(), "ingredientName");
        IngredientCategory category = request.category();
        if (category == null) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Invalid category");
        }
        BigDecimal quantity = parseQuantity(request.quantity());
        Unit unit = parseUnit(request.unit());
        LocalDate expiryDate = parseExpiryDate(request.expiryDate());
        StorageLocation location = parseStorageLocation(request.storageLocation());

        return idempotencyService.execute(familyId, OP_CREATE, idemKey, BATCH_VIEW_TYPE, () -> {
            Ingredient ingredient = upsertIngredient(ingredientName, category, unit);
            Batch batch = new Batch(familyId, ingredient.getId(), quantity, unit,
                    expiryDate, location, BatchSource.MANUAL);
            Batch saved = batchRepository.save(batch);
            return toView(saved, Map.of(ingredient.getId(), ingredient), LocalDate.now());
        });
    }

    /**
     * 食材主数据 upsert（{@code 02} §D：「用户录入新食材时自动扩充主数据」）。
     *
     * <p>按 {@code normalizedName} 去重：先查，不存在才插入；唯一索引 {@code uk_ingredient_norm_name}
     * 是并发兜底。若并发插入撞唯一约束，回查已有行并返回，<b>绝不产生重复主数据</b>。
     */
    @Transactional
    public Ingredient upsertIngredient(String name, IngredientCategory category, Unit defaultUnit) {
        String normalized = Ingredient.normalize(name);
        Optional<Ingredient> existing = ingredientRepository.findByNormalizedName(normalized);
        if (existing.isPresent()) {
            return existing.get();
        }
        try {
            return ingredientRepository.saveAndFlush(new Ingredient(name, category, defaultUnit));
        } catch (org.springframework.dao.DataIntegrityViolationException ex) {
            // 并发下另一请求先插入：回查命中即可，不把唯一冲突暴露成 500
            return ingredientRepository.findByNormalizedName(normalized)
                    .orElseThrow(() -> ex);
        }
    }

    // ==================================================================
    // C02/C03 · PUT /api/inventory/batch/{batchId}
    // ==================================================================

    /** 修改批次；归属他人家庭 → {@code 40301}。 */
    @Transactional
    public BatchView update(String familyId, String batchId, InventoryRequests.Update request, String idemKey) {
        Batch batch = requireOwnedBatch(familyId, batchId);

        BigDecimal quantity = parseQuantity(request.quantity());
        Unit unit = parseUnit(request.unit());
        LocalDate expiryDate = parseExpiryDate(request.expiryDate());
        StorageLocation location = parseStorageLocation(request.storageLocation());

        return idempotencyService.execute(familyId, OP_UPDATE, idemKey, BATCH_VIEW_TYPE, () -> {
            batch.setQuantity(quantity);
            // 编辑后数量 > 0，恢复 ACTIVE（若此前因为是 CONSUMED 才被编辑）
            if (batch.getState() == BatchState.CONSUMED) {
                batch.setState(BatchState.ACTIVE);
            }
            batch.setUnit(unit);
            batch.setExpiryDate(expiryDate);
            batch.setStorageLocation(location);
            Batch saved = batchRepository.save(batch);
            Ingredient ingredient = ingredientRepository.findById(saved.getIngredientId()).orElse(null);
            Map<String, Ingredient> byId = ingredient == null
                    ? Map.of() : Map.of(ingredient.getId(), ingredient);
            return toView(saved, byId, LocalDate.now());
        });
    }

    // ==================================================================
    // C02 · DELETE /api/inventory/batch/{batchId}（软删除）
    // ==================================================================

    /** 软删除：{@code state = DISCARDED}，保留历史（C02）。 */
    @Transactional
    public void discard(String familyId, String batchId) {
        Batch batch = requireOwnedBatch(familyId, batchId);
        batch.setState(BatchState.DISCARDED);
        batchRepository.save(batch);
    }

    // ==================================================================
    // C02/C07 · GET /api/inventory（内存过滤 + 手动分页）
    // ==================================================================

    /**
     * 库存列表。
     *
     * <p>{@code storageStatus} 是计算字段，无法下推 SQL（契约 14 §8.1 #15）→
     * 内存过滤 + 手动分页；<b>{@code total} 必须是过滤后的真实数</b>。
     *
     * <p>批量取食材：一次 {@code findAllById} 建 Map，禁止逐条查（N+1，#18）。
     */
    public InventoryViews.Page<BatchView> list(String familyId, String query,
                                               IngredientCategory category,
                                               StorageStatus storageStatus,
                                               int page, int size) {
        LocalDate today = LocalDate.now();

        // 批次一次查出；食材批量建 Map（N+1 禁令）。两者都只查一次。
        List<Batch> batches = batchRepository.findByFamilyIdOrderByExpiryDateAsc(familyId);
        Map<String, Ingredient> ingredients = loadIngredients(batches);

        List<BatchView> filtered = new ArrayList<>();
        for (Batch batch : batches) {
            Ingredient ingredient = ingredients.get(batch.getIngredientId());

            if (category != null && (ingredient == null || ingredient.getCategory() != category)) {
                continue;
            }
            if (query != null && !query.isBlank()) {
                String needle = query.trim().toLowerCase();
                String name = ingredient == null ? "" : ingredient.getName().toLowerCase();
                if (!name.contains(needle)) {
                    continue;
                }
            }

            BatchView view = toView(batch, ingredients, today);
            if (storageStatus != null && view.storageStatus() != storageStatus) {
                continue;
            }
            filtered.add(view);
        }

        int total = filtered.size();
        int from = Math.max(0, (page - 1) * size);
        int to = Math.min(total, from + size);
        List<BatchView> items = from >= total ? List.of() : List.copyOf(filtered.subList(from, to));
        return new InventoryViews.Page<>(items, page, size, total);
    }

    /** 按已查出的批次批量取食材，返回 {@code id → Ingredient}；入参为空时不查库。 */
    private Map<String, Ingredient> loadIngredients(List<Batch> batches) {
        Set<String> ids = new LinkedHashSet<>();
        for (Batch batch : batches) {
            if (batch.getIngredientId() != null) {
                ids.add(batch.getIngredientId());
            }
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<String, Ingredient> map = new LinkedHashMap<>();
        for (Ingredient ingredient : ingredientRepository.findAllById(ids)) {
            map.put(ingredient.getId(), ingredient);
        }
        return map;
    }

    // ==================================================================
    // C04/C05 · GET /api/inventory/expiring
    // ==================================================================

    /**
     * 清仓看板：EXPIRED 与 NEAR_EXPIRY 分组；nearExpiry 按 {@code remainingDays} 升序。
     *
     * <p><b>只取 ACTIVE 批次</b>：{@code CONSUMED}/{@code DISCARDED} 已不在库存里，
     * 显示为「临期」会误导用户去找已吃完/已丢弃的菜（也符合 {@code 04 §1} 「非 ACTIVE 不参与判定」）。
     */
    public InventoryViews.Expiring expiring(String familyId) {
        LocalDate today = LocalDate.now();
        List<Batch> batches = batchRepository.findByFamilyIdOrderByExpiryDateAsc(familyId);
        Map<String, Ingredient> ingredients = loadIngredients(batches);

        List<BatchView> expired = new ArrayList<>();
        List<BatchView> nearExpiry = new ArrayList<>();
        for (Batch batch : batches) {
            if (batch.getState() != BatchState.ACTIVE) {
                continue;
            }
            StorageStatus status = expiryCalculator.statusOf(batch.getExpiryDate(), today);
            if (status == StorageStatus.EXPIRED) {
                expired.add(toView(batch, ingredients, today));
            } else if (status == StorageStatus.NEAR_EXPIRY) {
                nearExpiry.add(toView(batch, ingredients, today));
            }
            // NORMAL / null 不进看板
        }

        // remainingDays 升序 → 到期日升序 → batchId 兜底（同一天不依赖底层列表顺序）
        Comparator<BatchView> order = Comparator
                .comparingLong(BatchView::remainingDays)
                .thenComparing(BatchView::expiryDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(BatchView::id, Comparator.nullsLast(Comparator.naturalOrder()));
        expired.sort(order);
        nearExpiry.sort(order);
        return new InventoryViews.Expiring(List.copyOf(expired), List.copyOf(nearExpiry));
    }

    // ==================================================================
    // §D · GET /api/ingredients（全局食材主数据）
    // ==================================================================

    /** 食材主数据分页：全局共享，不加家庭过滤。 */
    public InventoryViews.Page<InventoryViews.IngredientView> ingredients(String query, int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page - 1), size);
        var result = (query == null || query.isBlank())
                ? ingredientRepository.findAll(pageable)
                : ingredientRepository.findByNameContainingIgnoreCase(query.trim(), pageable);
        List<InventoryViews.IngredientView> items = result.getContent().stream()
                .map(i -> new InventoryViews.IngredientView(
                        i.getId(), i.getName(), i.getCategory(),
                        i.getDefaultUnit() == null ? null : i.getDefaultUnit().wire()))
                .toList();
        return new InventoryViews.Page<>(items, page, size, result.getTotalElements());
    }

    // ==================================================================
    // C06 · 内部能力（v1.7.0 裁定 C-b，供 F06/F08 直接注入调用）
    // ==================================================================

    /**
     * 采购入库（F06 底层能力，裁定 C-b）。
     *
     * <p>新建/合并入库批次，{@code source = PURCHASE}。
     * <b>幂等</b>：同 {@code idemKey} 只入一次库（策略 A，返回首次结果）。
     *
     * @param familyId   必须来自 {@code CurrentUserContext.requireFamilyId()}
     * @param ingredientId 食材主数据 ID
     * @param quantity   入库数量，{@code > 0} 且最多 3 位小数
     * @param unit       单位
     * @param expiryDate 到期日（不得是过去）
     * @param source     来源（F06 传 {@code PURCHASE}；一般不由调用方改，保留参数以对齐契约签名）
     * @param idemKey    幂等键；null/空白表示不做幂等
     */
    @Transactional
    public BatchView replenish(String familyId, String ingredientId, BigDecimal quantity, Unit unit,
                               LocalDate expiryDate, BatchSource source, String idemKey) {
        requireFamily(familyId);
        requireIngredientId(ingredientId);
        validateQuantity(quantity);
        if (unit == null) {
            throw new ApiException(ErrorCode.INVALID_UNIT);
        }
        if (expiryDate == null || expiryDate.isBefore(LocalDate.now())) {
            throw new ApiException(ErrorCode.EXPIRY_IN_PAST);
        }
        BatchSource actualSource = source == null ? BatchSource.PURCHASE : source;

        return idempotencyService.execute(familyId, OP_REPLENISH, idemKey, BATCH_VIEW_TYPE, () -> {
            Batch batch = new Batch(familyId, ingredientId, quantity, unit,
                    expiryDate, null, actualSource);
            Batch saved = batchRepository.save(batch);
            Ingredient ingredient = ingredientRepository.findById(ingredientId).orElse(null);
            Map<String, Ingredient> byId = ingredient == null
                    ? Map.of() : Map.of(ingredient.getId(), ingredient);
            return toView(saved, byId, LocalDate.now());
        });
    }

    /**
     * FIFO 扣减（F08 底层能力，裁定 C-b）。
     *
     * <h3>五条不变式（都有单测覆盖）</h3>
     * <ol>
     *   <li><b>EXPIRED / 非 ACTIVE 批次永不参与</b>：仓储 {@code findAvailableByIngredient}
     *       已过滤，且本方法用 {@link ExpiryCalculator#isUsable} 做第二道防线（{@code 04 §11}）。</li>
     *   <li><b>同一批次不重复抵扣</b>：规划阶段每个可用批次只遍历一次，按 ID 去重累加。</li>
     *   <li><b>库存不足抛 {@code 40905}</b>：规划完剩余量 &gt; 0 即抛，不产生任何写入。</li>
     *   <li><b>幂等</b>：同 {@code idemKey} 返回首次结果，不重复扣减（策略 A）。</li>
     *   <li><b>全有或全无</b>：先校验、后扣减。任何异常在写入前抛出，不依赖事务回滚兜底。</li>
     * </ol>
     *
     * <p>返回的 {@code List<BatchView>} 是本次<b>被扣减的批次快照</b>（含扣减后的数量），
     * 供 F08 记录实际消耗；F 模块可直接消费。
     */
    @Transactional
    public List<BatchView> deductFifo(String familyId, String ingredientId, BigDecimal quantity,
                                      Unit unit, String idemKey) {
        requireFamily(familyId);
        requireIngredientId(ingredientId);
        validateQuantity(quantity);
        if (unit == null) {
            throw new ApiException(ErrorCode.INVALID_UNIT);
        }

        return idempotencyService.execute(familyId, OP_DEDUCT_FIFO, idemKey, BATCH_VIEW_LIST_TYPE, () -> {
            LocalDate today = LocalDate.now();

            // ① 仓储层已 FIFO 排序 + 排除过期/非 ACTIVE；② 这里做防御性二次校验
            List<Batch> candidates = batchRepository.findAvailableByIngredient(familyId, ingredientId, today);
            Map<String, BigDecimal> planById = new LinkedHashMap<>();
            BigDecimal remaining = quantity;
            for (Batch batch : candidates) {
                if (batch.getState() != BatchState.ACTIVE
                        || !expiryCalculator.isUsable(batch.getExpiryDate(), today)) {
                    throw new ApiException(ErrorCode.BATCH_UNAVAILABLE);
                }
                // 同一批次只规划一次（② 不变式：不重复抵扣）
                if (planById.containsKey(batch.getId())) {
                    continue;
                }
                BigDecimal take = batch.getQuantity().min(remaining);
                if (take.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                planById.put(batch.getId(), take);
                remaining = remaining.subtract(take);
                if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                    break;
                }
            }
            // ③ 库存不足 → 整体失败，尚未写入任何批次
            if (remaining.compareTo(BigDecimal.ZERO) > 0) {
                throw new ApiException(ErrorCode.INSUFFICIENT_STOCK);
            }

            // ⑤ 校验全部通过后才真正扣减（全有或全无）
            List<BatchView> result = new ArrayList<>(planById.size());
            Ingredient ingredient = ingredientRepository.findById(ingredientId).orElse(null);
            Map<String, Ingredient> byId = ingredient == null
                    ? Map.of() : Map.of(ingredient.getId(), ingredient);
            for (Batch batch : candidates) {
                BigDecimal take = planById.get(batch.getId());
                if (take == null) {
                    continue;
                }
                BigDecimal left = batch.getQuantity().subtract(take);
                batch.setQuantity(left);
                if (left.compareTo(BigDecimal.ZERO) == 0) {
                    batch.setState(BatchState.CONSUMED);
                }
                Batch saved = batchRepository.save(batch);
                result.add(toView(saved, byId, today));
            }
            return List.copyOf(result);
        });
    }

    // ==================================================================
    // 归属校验 / 校验工具 / 视图转换
    // ==================================================================

    /** 取本家庭批次；不属于本家庭（含不存在）一律 {@code 40301}，避免枚举探测。 */
    private Batch requireOwnedBatch(String familyId, String batchId) {
        requireFamily(familyId);
        Batch batch = batchRepository.findById(batchId).orElse(null);
        if (batch == null || !familyId.equals(batch.getFamilyId())) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        return batch;
    }

    /** 把 Batch + 食材 Map 转成契约视图（临期字段全部委托 ExpiryCalculator）。 */
    public BatchView toView(Batch batch, Map<String, Ingredient> ingredients, LocalDate today) {
        Ingredient ingredient = ingredients.get(batch.getIngredientId());
        StorageStatus status = batch.getState() == BatchState.ACTIVE
                ? expiryCalculator.statusOf(batch.getExpiryDate(), today)
                : null;
        long remaining = batch.getExpiryDate() == null
                ? 0L : expiryCalculator.remainingDays(batch.getExpiryDate(), today);
        return new BatchView(
                batch.getId(),
                batch.getIngredientId(),
                ingredient == null ? null : ingredient.getName(),
                ingredient == null ? null : ingredient.getCategory(),
                batch.getQuantity(),
                batch.getUnit() == null ? null : batch.getUnit().wire(),
                batch.getExpiryDate(),
                status,
                batch.getStorageLocation(),
                batch.getState(),
                batch.getSource(),
                remaining,
                batch.getCreatedAt()
        );
    }

    // ---------------------------- 校验 ----------------------------

    private static void requireFamily(String familyId) {
        if (familyId == null || familyId.isBlank()) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
    }

    private static void requireIngredientId(String ingredientId) {
        if (ingredientId == null || ingredientId.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "ingredientId is required");
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, field + " is required");
        }
        return value.trim();
    }

    /** 数量校验：十进制字符串、{@code > 0}、最多 3 位小数（契约 03 → 40004）。 */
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

    /** 内部能力用：直接校验 BigDecimal（不经字符串）。 */
    private static void validateQuantity(BigDecimal value) {
        if (value == null || value.compareTo(BigDecimal.ZERO) <= 0 || value.scale() > 3) {
            throw new ApiException(ErrorCode.INVALID_QUANTITY);
        }
    }

    /** 单位白名单（契约 03 → 40005）。 */
    private static Unit parseUnit(String raw) {
        Unit unit = Unit.parseOrNull(raw);
        if (unit == null) {
            throw new ApiException(ErrorCode.INVALID_UNIT);
        }
        return unit;
    }

    /** 到期日：允许等于今天，仅拒绝过去（契约 03 → 40006）。 */
    private static LocalDate parseExpiryDate(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "expiryDate is required");
        }
        try {
            LocalDate date = LocalDate.parse(raw.trim());
            if (date.isBefore(LocalDate.now())) {
                throw new ApiException(ErrorCode.EXPIRY_IN_PAST);
            }
            return date;
        } catch (DateTimeParseException ex) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Invalid expiryDate format");
        }
    }

    /** 存储位置：null 允许（契约字段可空）；非法值 → 40001。 */
    private static StorageLocation parseStorageLocation(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return StorageLocation.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Invalid storageLocation");
        }
    }
}
