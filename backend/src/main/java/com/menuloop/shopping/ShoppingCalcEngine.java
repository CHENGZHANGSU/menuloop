package com.menuloop.shopping;

import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.PurchaseState;
import com.menuloop.domain.enums.Unit;
import com.menuloop.inventory.ExpiryCalculator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 采购清单的<b>纯计算</b>引擎（契约 {@code 04} §10 / §10.1 / §14，需求 F02–F04）。
 *
 * <h3>为什么必须是一个无状态纯函数类</h3>
 *
 * <p>契约 {@code 15} §1.1 的教训是「测试自带一份待测逻辑的副本 = 假绿色」。
 * 采购量计算是本项目<b>最容易写错且不报错</b>的一段：
 * 契约 §16 #2/#3/#4 与 §18 #15–#18 都要证明它，而生产路径上的
 * {@code findAvailablePool} 在 SQL 里就把过期批次滤掉了——<b>断言 #2 因此不可达</b>。
 *
 * <p>v1.5.0 裁定 #10 接受了 F 的方案：把「选批 + 规划扣减」抽成本纯函数，
 * 生产路径仍然只喂给它仓储查出的可用批次，测试则可以注入人造的
 * {@code EXPIRED} / {@code DISCARDED} 批次，真正证明「过期不进分配」。
 * 纯函数因此是<b>额外防线</b>，不是绕过 SQL 铁律。
 *
 * <h3>量纲：本类只认<b>基准单位</b>（v1.10.0 F-m 的核心修正）</h3>
 *
 * <p>{@code 04} §10 的伪代码把 {@code batch.remaining}（批次自己的单位，可能是 {@code kg}）
 * 与 {@code need}（已换算到基准单位 {@code g}）直接 {@code MIN}，于是
 * 「配方要 500 g、冰箱有 1 kg」会算出「只抵扣 1」→ 让用户去买 499 g。
 * 本类按 §10.1 的四条约束实现：
 * <ol>
 *   <li><b>维度相同才可抵扣</b>：{@code pc} 批次不抵扣 {@code g} 需求；</li>
 *   <li><b>批次量先 {@code × toBaseFactor()} 再比大小</b>；</li>
 *   <li><b>{@code allocations[].quantity} 用基准单位</b>（与 required/purchase 同量纲）；</li>
 *   <li><b>{@code expiryDate} 进分配明细</b>（快照，前端据此解释「为什么抵扣这一批」）。</li>
 * </ol>
 *
 * <h3>{@code expectedDiners} 不参与</h3>
 *
 * <p>v1.5.0 裁定 #13：{@code required} 直接求和，人数仅供展示。
 * 本类连人数参数都不接收 —— 让「偷偷乘人数」在结构上不可能发生。
 */
public final class ShoppingCalcEngine {

    private ShoppingCalcEngine() {
    }

    // ==================================================================
    // 值对象（全部是 record，便于测试直接构造，不依赖 Spring / JPA）
    // ==================================================================

    /** 一条原始需求（来自菜品配方）。{@code quantity} 是<b>配方自己的单位</b>下的量。 */
    public record Demand(String ingredientId, Unit unit, BigDecimal quantity) {
    }

    /**
     * 参与抵扣的批次快照。
     *
     * <p><b>不要</b>改成只传「已经过滤好的池子」：{@code state} 与 {@code expiryDate}
     * 必须进来，纯函数才能自己证明「过期/非 ACTIVE 批次不进分配」（§18 #15）。
     */
    public record PoolBatch(String id,
                            String ingredientId,
                            Unit unit,
                            BigDecimal quantity,
                            LocalDate expiryDate,
                            BatchState state) {
    }

    /** 库存分配明细行；{@code quantity} 是<b>基准单位</b>。 */
    public record AllocationLine(String batchId, BigDecimal quantity, LocalDate expiryDate) {
    }

    /** 计算出的采购项（尚未落库）。 */
    public record CalculatedItem(String ingredientId,
                                 Unit.Dimension dimension,
                                 BigDecimal requiredQuantity,
                                 BigDecimal allocatedQuantity,
                                 BigDecimal purchaseQuantity,
                                 Unit unit,
                                 boolean unitNeedsConfirm,
                                 List<AllocationLine> allocations) {
    }

    /** 分组键：{@code (ingredientId, dimension)}，<b>一个维度一行</b>（契约 {@code 01} §0 / §10）。 */
    private record GroupKey(String ingredientId, Unit.Dimension dimension) {
    }

    // ==================================================================
    // §10 · 采购清单计算
    // ==================================================================

    /**
     * 按契约 {@code 04} §10 / §10.1 计算采购项。
     *
     * @param demands 菜单全部配方需求（含跨菜品重复的同一食材，本方法负责合并）
     * @param pool    家庭可用库存批次（可以含过期/非 ACTIVE 项，本方法自己过滤）
     * @param today   服务器当前日期，<b>禁止</b>用客户端时间
     * @return 每个 {@code (ingredientId, dimension)} 一行，量纲一律基准单位
     */
    public static List<CalculatedItem> buildShoppingList(List<Demand> demands,
                                                         List<PoolBatch> pool,
                                                         LocalDate today) {
        // ---------- ① 合并需求：先换算到维度基准单位，再按 (ingredientId, dimension) 求和 ----------
        Map<GroupKey, BigDecimal> requiredByGroup = new LinkedHashMap<>();
        Map<String, Set<Unit.Dimension>> dimensionsByIngredient = new LinkedHashMap<>();

        if (demands != null) {
            for (Demand demand : demands) {
                if (demand == null || demand.ingredientId() == null || demand.ingredientId().isBlank()
                        || demand.unit() == null || demand.quantity() == null) {
                    continue;
                }
                // 0 / 负数不是合法需求，跳过而不是让 SUM 变负（负需求会算出负采购量）
                if (demand.quantity().compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                Unit.Dimension dimension = demand.unit().dimension();
                GroupKey key = new GroupKey(demand.ingredientId(), dimension);
                BigDecimal normalized = demand.quantity().multiply(demand.unit().toBaseFactor());
                requiredByGroup.merge(key, normalized, BigDecimal::add);
                dimensionsByIngredient
                        .computeIfAbsent(demand.ingredientId(), k -> new LinkedHashSet<>())
                        .add(dimension);
            }
        }

        // ---------- ② 可用批次：过滤 + FIFO 排序（§10.1 availableFor） ----------
        List<PoolBatch> usable = new ArrayList<>();
        if (pool != null) {
            for (PoolBatch batch : pool) {
                if (isUsable(batch, today)) {
                    usable.add(batch);
                }
            }
        }
        usable.sort(FIFO_ORDER);

        // 本次计算上下文内的「剩余量」（基准单位）。共享一张表是 §16 #3 的实现：
        // 同一批次被某个维度取走后，后面的维度再也取不到它。
        Map<String, BigDecimal> remainingInBase = new LinkedHashMap<>();
        for (PoolBatch batch : usable) {
            remainingInBase.put(batch.id(), batch.quantity().multiply(batch.unit().toBaseFactor()));
        }

        // ---------- ③ 逐组分配 ----------
        List<CalculatedItem> items = new ArrayList<>(requiredByGroup.size());
        for (Map.Entry<GroupKey, BigDecimal> entry : requiredByGroup.entrySet()) {
            GroupKey key = entry.getKey();
            BigDecimal need = entry.getValue();
            BigDecimal allocated = BigDecimal.ZERO;
            List<AllocationLine> allocations = new ArrayList<>();

            for (PoolBatch batch : usable) {
                if (!key.ingredientId().equals(batch.ingredientId())) {
                    continue;
                }
                // ① 维度必须相同：pc 批次永不抵扣 g 需求
                if (batch.unit().dimension() != key.dimension()) {
                    continue;
                }
                BigDecimal available = remainingInBase.get(batch.id());
                if (available == null || available.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                BigDecimal gap = need.subtract(allocated);
                if (gap.compareTo(BigDecimal.ZERO) <= 0) {
                    break;
                }
                // ② 两边都已是基准单位，MIN 才有意义
                BigDecimal take = available.min(gap);
                if (take.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                remainingInBase.put(batch.id(), available.subtract(take));
                // ③ 分配量用基准单位；④ 快照到期日
                allocations.add(new AllocationLine(batch.id(), take, batch.expiryDate()));
                allocated = allocated.add(take);
                if (allocated.compareTo(need) >= 0) {
                    break;
                }
            }

            // 规则「采购计算」：最低为零（§16 #4）
            BigDecimal purchase = need.subtract(allocated);
            if (purchase.compareTo(BigDecimal.ZERO) < 0) {
                purchase = BigDecimal.ZERO;
            }

            // v1.5.0 #11：该食材还有其它维度需求未被合并 → <b>两行都标 true</b>
            boolean unitNeedsConfirm =
                    dimensionsByIngredient.getOrDefault(key.ingredientId(), Set.of()).size() > 1;

            items.add(new CalculatedItem(
                    key.ingredientId(),
                    key.dimension(),
                    need,
                    allocated,
                    purchase,
                    // 每行带自己的基准单位（g / ml / pc ...）
                    key.dimension().baseUnit(),
                    unitNeedsConfirm,
                    List.copyOf(allocations)));
        }
        return List.copyOf(items);
    }

    /**
     * 批次是否可参与抵扣（契约 {@code 04} §2 铁律 + §11 第二道防线）。
     *
     * <p>日期比较<b>只走</b> {@link ExpiryCalculator#daysLeft}：临期/剩余天数是
     * 「复制粘贴会静默出错」的典型，项目已把它收成唯一实现（契约 {@code 14} §2）。
     * 「到期日 = 今天」仍可用 —— {@code daysLeft == 0} 不算过期。
     */
    private static boolean isUsable(PoolBatch batch, LocalDate today) {
        if (batch == null || batch.id() == null || batch.ingredientId() == null) {
            return false;
        }
        if (batch.state() != BatchState.ACTIVE) {
            return false;
        }
        if (batch.unit() == null || batch.quantity() == null) {
            return false;
        }
        if (batch.quantity().compareTo(BigDecimal.ZERO) <= 0) {
            return false;
        }
        return batch.expiryDate() != null
                && ExpiryCalculator.daysLeft(batch.expiryDate(), today) >= 0;
    }

    /**
     * FIFO：{@code expiryDate ASC, id ASC}（§10.1 ②）。
     *
     * <p>{@code id} 兜底不是装饰：同一到期日的多批次若没有稳定次序，
     * 同一份清单两次生成会得到不同的 {@code allocations}，对账恒不幂等（§18 #18/#4）。
     */
    private static final Comparator<PoolBatch> FIFO_ORDER =
            Comparator.comparing(PoolBatch::expiryDate, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(PoolBatch::id, Comparator.nullsLast(Comparator.naturalOrder()));

    // ==================================================================
    // §14 · 对账（menu-changed）的纯逻辑
    // ==================================================================

    /** 对账时已有采购项的快照（不传实体，避免懒加载与脏写）。 */
    public record ExistingItem(String itemId,
                               String ingredientId,
                               Unit.Dimension dimension,
                               PurchaseState state,
                               boolean manual,
                               BigDecimal requiredQuantity,
                               BigDecimal allocatedQuantity,
                               BigDecimal purchaseQuantity,
                               boolean unitNeedsConfirm,
                               List<AllocationLine> allocations) {
    }

    /** 对账动作。 */
    public enum ReconcileAction {
        /** 一个字节都不动（已购买/已取消/手动项/无差异）。 */
        KEEP,
        /** 新菜单不再需要该需求 → {@code CANCELLED}。 */
        CANCEL,
        /** 就地覆盖数量与分配明细。 */
        UPDATE
    }

    /** 单条对账决策；{@code target} 仅在 {@link ReconcileAction#UPDATE} 时有值。 */
    public record ReconcileDecision(String itemId, ReconcileAction action, CalculatedItem target) {
    }

    /** 对账计数（契约 {@code 02} §F {@code changed{updated,added,cancelled,untouched}}）。 */
    public record Changed(int updated, int added, int cancelled, int untouched) {
    }

    /** 对账计划：给服务层照着执行，不含任何仓储调用。 */
    public record ReconcilePlan(List<ReconcileDecision> decisions,
                                List<CalculatedItem> additions,
                                Changed changed) {
    }

    /**
     * 生成对账计划（契约 {@code 04} §14）。
     *
     * <pre>
     * FOR item in list.items:
     *     IF item.state != PENDING: CONTINUE       // ① 已购买/已取消：一律不动
     *     IF item.manual:           CONTINUE       // ② 手动项：只由用户处理
     *     IF fresh.isEmpty() AND hasPendingMeals: CONTINUE  // ③ 仍有待做餐食却算空 → 库存异常，保守跳过
     *     // v1.14.0：hasPendingMeals=false 时不跳过——菜单已收尾，旧 PENDING 项必须取消
     *     match = fresh 里同 (ingredientId, dimension) 的项
     *     match == null → CANCELLED
     *     else          → 覆盖 required / allocated / purchase / unitNeedsConfirm / allocations
     * FOR match in fresh: 若清单里没有同 key 的行 → 新增 PENDING 行
     * </pre>
     *
     * <p>四条不变式（契约要求各有单测）：
     * <ol>
     *   <li>{@code PURCHASED} / {@code CANCELLED} 项零变化；</li>
     *   <li>{@code manual} 项永不被取消；</li>
     *   <li>同一批次不因反复对账被重复计入 —— 每次都是<b>覆盖</b>，而 fresh 来自干净池子；</li>
     *   <li>幂等：连续两次，第二次零差异（{@code updated/added/cancelled} 全为 0）。</li>
     * </ol>
     *
     * <p>第 4 条依赖 {@code updated} 只在<b>值真的变了</b>时计数，
     * 而不是「命中就算更新」—— 否则第二次对账仍会报 {@code updated=N}。
     */
    public static ReconcilePlan planReconcile(List<ExistingItem> existing, List<CalculatedItem> fresh) {
        // 兼容既有调用/单测：默认「仍有待做餐食」，保留 §14 ③ 的保守跳过语义。
        return planReconcile(existing, fresh, true);
    }

    /**
     * v1.14.0：上下文相关的对账计划。
     *
     * @param hasPendingMeals 菜单里是否还有 {@code PENDING} 餐食。为 {@code false}
     *                        时菜单已收尾，{@code fresh} 为空是「不再需要买菜」而非
     *                        库存异常，旧的 PENDING 项应被 {@code CANCELLED}。
     */
    public static ReconcilePlan planReconcile(List<ExistingItem> existing, List<CalculatedItem> fresh,
                                              boolean hasPendingMeals) {
        List<CalculatedItem> freshItems = fresh == null ? List.of() : fresh;
        List<ExistingItem> existingItems = existing == null ? List.of() : existing;

        List<ReconcileDecision> decisions = new ArrayList<>(existingItems.size());
        int updated = 0;
        int cancelled = 0;
        int untouched = 0;

        Set<GroupKey> existingKeys = new HashSet<>();
        for (ExistingItem item : existingItems) {
            existingKeys.add(new GroupKey(item.ingredientId(), item.dimension()));
        }

        for (ExistingItem item : existingItems) {
            // ① 已购买 / 已取消：一个字节都不动（规则「不自动撤销已购买」）
            if (item.state() != PurchaseState.PENDING) {
                decisions.add(new ReconcileDecision(item.itemId(), ReconcileAction.KEEP, null));
                untouched++;
                continue;
            }
            // ② 手动项：只由用户处理（契约 01 §2.9 F-a 的立论基础）
            if (item.manual()) {
                decisions.add(new ReconcileDecision(item.itemId(), ReconcileAction.KEEP, null));
                untouched++;
                continue;
            }
            // ③ v1.14.0：仅当「仍有待做餐食」但 fresh 为空才保守跳过（库存异常，
            //    避免误清空清单）。菜单已无 PENDING 餐食时 fresh 为空是正常收尾，
            //    落到下面的 match==null → CANCEL，旧待购项不再可入库。
            if (freshItems.isEmpty() && hasPendingMeals) {
                decisions.add(new ReconcileDecision(item.itemId(), ReconcileAction.KEEP, null));
                untouched++;
                continue;
            }

            CalculatedItem match = find(freshItems, item.ingredientId(), item.dimension());
            if (match == null) {
                decisions.add(new ReconcileDecision(item.itemId(), ReconcileAction.CANCEL, null));
                cancelled++;
            } else if (differs(item, match)) {
                decisions.add(new ReconcileDecision(item.itemId(), ReconcileAction.UPDATE, match));
                updated++;
            } else {
                decisions.add(new ReconcileDecision(item.itemId(), ReconcileAction.KEEP, null));
                untouched++;
            }
        }

        List<CalculatedItem> additions = new ArrayList<>();
        for (CalculatedItem item : freshItems) {
            if (!existingKeys.contains(new GroupKey(item.ingredientId(), item.dimension()))) {
                additions.add(item);
            }
        }

        return new ReconcilePlan(
                List.copyOf(decisions),
                List.copyOf(additions),
                new Changed(updated, additions.size(), cancelled, untouched));
    }

    private static CalculatedItem find(List<CalculatedItem> items, String ingredientId,
                                       Unit.Dimension dimension) {
        for (CalculatedItem item : items) {
            if (item.ingredientId().equals(ingredientId) && item.dimension() == dimension) {
                return item;
            }
        }
        return null;
    }

    /** 数量一律 {@code compareTo}（{@code 1.0} 与 {@code 1.00} 是同一个值）。 */
    private static boolean differs(ExistingItem existing, CalculatedItem fresh) {
        if (!same(existing.requiredQuantity(), fresh.requiredQuantity())) {
            return true;
        }
        if (!same(existing.allocatedQuantity(), fresh.allocatedQuantity())) {
            return true;
        }
        if (!same(existing.purchaseQuantity(), fresh.purchaseQuantity())) {
            return true;
        }
        if (existing.unitNeedsConfirm() != fresh.unitNeedsConfirm()) {
            return true;
        }
        return !sameAllocations(existing.allocations(), fresh.allocations());
    }

    private static boolean same(BigDecimal left, BigDecimal right) {
        BigDecimal a = left == null ? BigDecimal.ZERO : left;
        BigDecimal b = right == null ? BigDecimal.ZERO : right;
        return a.compareTo(b) == 0;
    }

    private static boolean sameAllocations(List<AllocationLine> left, List<AllocationLine> right) {
        List<AllocationLine> a = left == null ? List.of() : left;
        List<AllocationLine> b = right == null ? List.of() : right;
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            AllocationLine x = a.get(i);
            AllocationLine y = b.get(i);
            if (!x.batchId().equals(y.batchId())) {
                return false;
            }
            if (!same(x.quantity(), y.quantity())) {
                return false;
            }
            if (x.expiryDate() == null ? y.expiryDate() != null
                    : !x.expiryDate().equals(y.expiryDate())) {
                return false;
            }
        }
        return true;
    }
}
