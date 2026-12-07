package com.menuloop.shopping;

import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.PurchaseState;
import com.menuloop.domain.enums.Unit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 采购量计算纯函数单测（契约 {@code 04} §10 / §10.1 / §14；{@code 04} §16 #2/#3/#4、§18 #15/#16/#17/#18）。
 *
 * <h3>为什么这些断言真的有效（契约 {@code 15} 守则 §2.1 / §2.2）</h3>
 *
 * <p>全部断言直接打在生产类 {@link ShoppingCalcEngine} 的<b>静态纯函数</b>上，
 * 测试里<b>没有</b>任何一份「自己算一遍」的副本。每条用例的 Javadoc 都写明
 * 「改哪一行会让它变红」，因此任意一条都可以手动验证它不是假绿色。
 *
 * <h3>为什么必须能注入人造批次</h3>
 *
 * <p>生产路径的 {@code BatchRepository.findAvailablePool} 已在 SQL 里把 {@code EXPIRED}
 * 与「非 ACTIVE 且数量为 0」的批次滤掉了，所以「过期批次不进入抵扣」在端到端路径上
 * <b>不可达</b>（v1.5.0 裁定 #10 明文承认这一点）。本类因此直接构造
 * {@code EXPIRED} / {@code DISCARDED} 的 {@code PoolBatch} 喂给纯函数 ——
 * 它是生产路径之外的<b>额外防线</b>，而不是绕过 SQL 铁律。
 */
class ShoppingCalcEngineTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);

    private static ShoppingCalcEngine.Demand demand(String id, String qty, Unit unit) {
        return new ShoppingCalcEngine.Demand(id, unit, new BigDecimal(qty));
    }

    private static ShoppingCalcEngine.PoolBatch batch(String id, String ingredientId, String qty,
                                                      Unit unit, int expiryOffsetDays,
                                                      BatchState state) {
        return new ShoppingCalcEngine.PoolBatch(id, ingredientId, unit, new BigDecimal(qty),
                TODAY.plusDays(expiryOffsetDays), state);
    }

    private static ShoppingCalcEngine.PoolBatch active(String id, String ing, String qty,
                                                       Unit unit, int offset) {
        return batch(id, ing, qty, unit, offset, BatchState.ACTIVE);
    }

    // ==================================================================
    // 04 §16 #2 / §18 #15 · EXPIRED 批次不进 allocations
    // ==================================================================

    /**
     * {@code 04 §16 #2} 与 {@code §18 #15}：过期批次<b>绝不</b>被拿来抵扣。
     *
     * <p><b>改哪一行会变红</b>：把 {@code ShoppingCalcEngine.isUsable()} 里的
     * {@code daysLeft >= 0} 改成 {@code daysLeft >= -365}（即允许过期一年的批次），
     * 本条即失败：{@code allocatedQuantity} 会变成 {@code 5}、{@code purchaseQuantity} 变成
     * {@code 5}，而期望是 {@code 0} 与 {@code 10}。
     */
    @Test
    @DisplayName("§18 #15：EXPIRED 批次不进 allocations（过期菜抵扣会让采购量虚低）")
    void expiredBatchNeverAllocated() {
        List<ShoppingCalcEngine.CalculatedItem> items = ShoppingCalcEngine.buildShoppingList(
                List.of(demand("i_milk", "10", Unit.ML)),
                List.of(
                        // 最早到期，但已过期一天 —— 若被选中，下面两条断言全红
                        batch("b_expired", "i_milk", "5", Unit.ML, -1, BatchState.ACTIVE),
                        // 数量为 0 的 ACTIVE 批次：也不该被选中
                        batch("b_zero", "i_milk", "0", Unit.ML, 1, BatchState.ACTIVE),
                        // DISCARDED：不可用
                        batch("b_discarded", "i_milk", "5", Unit.ML, 2, BatchState.DISCARDED),
                        // 唯一可用的一批
                        active("b_ok", "i_milk", "4", Unit.ML, 5)),
                TODAY);

        assertThat(items).hasSize(1);
        ShoppingCalcEngine.CalculatedItem item = items.get(0);
        assertThat(item.allocatedQuantity()).isEqualByComparingTo("4");
        assertThat(item.purchaseQuantity()).isEqualByComparingTo("6");
        assertThat(item.allocations()).extracting(ShoppingCalcEngine.AllocationLine::batchId)
                .containsExactly("b_ok");
    }

    // ==================================================================
    // 04 §16 #3 / §18 #16 · 同一批次不被两次抵扣
    // ==================================================================

    /**
     * {@code 04 §16 #3} 与 {@code §18 #16}：同一批次在<b>一份</b>清单里只出现一次。
     *
     * <p>两条配方都要同一食材（各 4 个），库存只有一批 6 个。
     * 若合并逻辑漏了「共享剩余量表」（本实现用一张 {@code remainingInBase}），
     * 第二批会再次拿到整批 6 个 → {@code allocated} 变 12（超过库存）。
     *
     * <p><b>改哪一行会变红</b>：把 {@code remainingInBase.put(batch.id(), ...)} 的
     * 递减删掉（或每次循环都从 {@code batch.quantity()} 重新取），
     * 本条 {@code allocatedQuantity} 会变成 {@code 12} 而不是 {@code 6}。
     */
    @Test
    @DisplayName("§18 #16：同一批次在一份清单里只被抵扣一次（不重复计入）")
    void sameBatchNotAllocatedTwice() {
        List<ShoppingCalcEngine.CalculatedItem> items = ShoppingCalcEngine.buildShoppingList(
                List.of(
                        demand("i_egg", "4", Unit.PC),
                        demand("i_egg", "4", Unit.PC)),   // 两道菜都要 4 个蛋 = 合并 8
                List.of(active("b_egg", "i_egg", "6", Unit.PC, 2)),
                TODAY);

        assertThat(items).hasSize(1);
        ShoppingCalcEngine.CalculatedItem item = items.get(0);
        assertThat(item.requiredQuantity()).isEqualByComparingTo("8");
        assertThat(item.allocatedQuantity())
                .as("只有一批 6 个，绝不可能抵扣出 12")
                .isEqualByComparingTo("6");
        assertThat(item.purchaseQuantity()).isEqualByComparingTo("2");
        assertThat(item.allocations()).hasSize(1);
        assertThat(item.allocations().get(0).quantity()).isEqualByComparingTo("6");
    }

    // ==================================================================
    // 04 §16 #4 · purchaseQuantity >= 0
    // ==================================================================

    /**
     * {@code 04 §16 #4}：{@code purchaseQuantity ≥ 0} 恒成立。
     *
     * <p>库存 100 > 需求 10，抵扣永远不会超过需求（{@code MIN(available, gap)}），
     * 因此采购量必须是 0 而不是负数。
     *
     * <p><b>改哪一行会变红</b>：把 {@code take = available.min(gap)} 改成
     * {@code take = available}（不夹到缺口），采购量会变成 {@code -90}。
     */
    @Test
    @DisplayName("§16 #4：purchaseQuantity ≥ 0 恒成立（库存过剩时是 0 不是负数）")
    void purchaseQuantityNeverNegative() {
        List<ShoppingCalcEngine.CalculatedItem> items = ShoppingCalcEngine.buildShoppingList(
                List.of(demand("i_rice", "10", Unit.G)),
                List.of(active("b_rice", "i_rice", "100", Unit.G, 30)),
                TODAY);

        ShoppingCalcEngine.CalculatedItem item = items.get(0);
        assertThat(item.allocatedQuantity()).isEqualByComparingTo("10");
        assertThat(item.purchaseQuantity())
                .isEqualByComparingTo("0")
                .isGreaterThanOrEqualTo(BigDecimal.ZERO);

        // 完全无库存时也不能是负数
        List<ShoppingCalcEngine.CalculatedItem> noStock = ShoppingCalcEngine.buildShoppingList(
                List.of(demand("i_rice", "10", Unit.G)), List.of(), TODAY);
        assertThat(noStock.get(0).purchaseQuantity()).isEqualByComparingTo("10");
    }

    // ==================================================================
    // 04 §10.1 / F-m · 量纲必须先换算
    // ==================================================================

    /**
     * {@code 04 §10.1}（v1.10.0 F-m）：批次量必须先 {@code × toBaseFactor()} 再与需求比大小。
     *
     * <p><b>这正是 §10 伪代码的隐性量纲错误</b>：配方要 {@code 500 g} 面粉，
     * 冰箱里有一袋 {@code 1 kg}。照抄伪代码的 {@code MIN(batch.remaining, need)} 会得到
     * {@code MIN(1, 500) = 1} → 判定「只抵扣了 1 g」→ 让用户去买 499 g，
     * 而其实<b>完全不用买</b>。
     *
     * <p><b>改哪一行会变红</b>：把 {@code batch.quantity().multiply(batch.unit().toBaseFactor())}
     * 改成 {@code batch.quantity()}（不换算），本条 {@code allocatedQuantity} 会变成
     * {@code 1}、{@code purchaseQuantity} 变成 {@code 499}。
     */
    @Test
    @DisplayName("F-m：1 kg 批次可以完全覆盖 500 g 需求（批次单位必须先换算）")
    void kilogramBatchCoversGramDemand() {
        List<ShoppingCalcEngine.CalculatedItem> items = ShoppingCalcEngine.buildShoppingList(
                List.of(demand("i_flour", "500", Unit.G)),
                List.of(active("b_flour", "i_flour", "1", Unit.KG, 20)),
                TODAY);

        ShoppingCalcEngine.CalculatedItem item = items.get(0);
        assertThat(item.requiredQuantity()).isEqualByComparingTo("500");
        assertThat(item.allocatedQuantity())
                .as("1 kg = 1000 g ≥ 500 g，应当完全覆盖")
                .isEqualByComparingTo("500");
        assertThat(item.purchaseQuantity())
                .as("不换算会得到 499，用户会白跑一趟")
                .isEqualByComparingTo("0");
        // ③ allocations[].quantity 用基准单位（g），与 required 同量纲
        assertThat(item.allocations()).hasSize(1);
        assertThat(item.allocations().get(0).quantity()).isEqualByComparingTo("500");
        assertThat(item.unit()).isEqualTo(Unit.G);
    }

    /**
     * 反方向也要对：需求 {@code 2 kg}、库存 {@code 500 g} → 只抵扣 500 g（基准单位），缺 1500 g。
     *
     * <p>这个方向在照抄伪代码时「看起来是对的」（{@code MIN(500, 2000) = 500}），
     * 因此它<b>单独</b>证明不了错误；配合上一条才有意义。
     * 这里额外的价值是锁住 {@code required} 的换算方向：
     * 若把 {@code × toBaseFactor} 写成 {@code ÷ toBaseFactor}，{@code required} 会变成 {@code 2}
     * 而 {@code allocated} 变成 {@code 2}，两条断言同时红。
     */
    @Test
    @DisplayName("F-m：2 kg 需求只被 500 g 库存覆盖 → 抵扣 500（基准单位）")
    void gramBatchPartiallyCoversKilogramDemand() {
        List<ShoppingCalcEngine.CalculatedItem> items = ShoppingCalcEngine.buildShoppingList(
                List.of(demand("i_flour", "2", Unit.KG)),
                List.of(active("b_flour", "i_flour", "500", Unit.G, 20)),
                TODAY);

        ShoppingCalcEngine.CalculatedItem item = items.get(0);
        assertThat(item.requiredQuantity()).isEqualByComparingTo("2000");
        assertThat(item.allocatedQuantity()).isEqualByComparingTo("500");
        assertThat(item.purchaseQuantity()).isEqualByComparingTo("1500");
    }

    // ==================================================================
    // 04 §18 #17 / v1.5.0 #11 · unitNeedsConfirm 两行都 true
    // ==================================================================

    /**
     * {@code 04 §18 #17}（v1.5.0 裁定 #11）：跨维度时<b>两行都</b>标 {@code unitNeedsConfirm}。
     *
     * <p>语义是「该食材<b>还</b>有别的维度需求未被合并」，所以<b>每一行</b>都需要用户确认。
     * 只标一行的后果是：前端只提示一行，另一行静默合并 —— 用户以为系统已经算好了。
     *
     * <p><b>改哪一行会变红</b>：把 {@code dimensionsByIngredient.getOrDefault(...).size() > 1}
     * 改成「只有当前行维度不是主维度时标 true」（这是最自然的写错方式），
     * 第二条断言（{@code i_onion} 的 {@code pc} 行为 true）会失败。
     */
    @Test
    @DisplayName("§18 #17：跨维度需求时两行都标 unitNeedsConfirm=true")
    void unitNeedsConfirmTrueOnBothRows() {
        List<ShoppingCalcEngine.CalculatedItem> items = ShoppingCalcEngine.buildShoppingList(
                List.of(
                        demand("i_onion", "500", Unit.G),   // 质量维度
                        demand("i_onion", "2", Unit.PC)),   // 计数维度
                List.of(),
                TODAY);

        assertThat(items).hasSize(2);
        for (ShoppingCalcEngine.CalculatedItem item : items) {
            assertThat(item.unitNeedsConfirm())
                    .as("食材 %s 的 %s 行必须标 true（另一维度未被合并）",
                            item.ingredientId(), item.dimension())
                    .isTrue();
        }
        // 两行的基准单位各自正确
        assertThat(items).extracting(ShoppingCalcEngine.CalculatedItem::unit)
                .containsExactlyInAnyOrder(Unit.G, Unit.PC);
    }

    /** 单维度时 {@code unitNeedsConfirm = false}（否则前端会无谓地拦用户）。 */
    @Test
    @DisplayName("§18 #17 反例：单维度需求不标 unitNeedsConfirm")
    void unitNeedsConfirmFalseForSingleDimension() {
        List<ShoppingCalcEngine.CalculatedItem> items = ShoppingCalcEngine.buildShoppingList(
                List.of(demand("i_salt", "5", Unit.G)),
                List.of(), TODAY);

        assertThat(items).hasSize(1);
        assertThat(items.get(0).unitNeedsConfirm()).isFalse();
    }

    // ==================================================================
    // 04 §10.1 ① · 维度不同不可抵扣
    // ==================================================================

    /**
     * {@code 04 §10.1} ①：{@code pc} 批次不可抵扣 {@code g} 需求。
     *
     * <p>§10 伪代码的 {@code pool} 只按 {@code ingredientId} 过滤、<b>不按维度</b>，
     * 于是「某食材既有 500 g 需求又有 2 pc 需求、库存只有 pc」时，
     * {@code g} 那一行会把 {@code pc} 批次抢走。
     *
     * <p><b>改哪一行会变红</b>：删掉 {@code if (batch.unit().dimension() != key.dimension()) continue;}
     * 这一行，{@code g} 行的 {@code allocatedQuantity} 会变成 {@code 500}（错拿了 2 pc 换算成 2？）
     * 至少不再是 0，而期望是 {@code 0}。
     */
    @Test
    @DisplayName("§10.1 ①：pc 批次不可抵扣 g 需求（维度必须相同）")
    void otherDimensionBatchNotAllocated() {
        List<ShoppingCalcEngine.CalculatedItem> items = ShoppingCalcEngine.buildShoppingList(
                List.of(
                        demand("i_onion", "500", Unit.G),
                        demand("i_onion", "2", Unit.PC)),
                List.of(active("b_onion_pc", "i_onion", "10", Unit.PC, 3)),
                TODAY);

        ShoppingCalcEngine.CalculatedItem grams = items.stream()
                .filter(i -> i.dimension() == Unit.Dimension.MASS).findFirst().orElseThrow();
        ShoppingCalcEngine.CalculatedItem pieces = items.stream()
                .filter(i -> i.dimension() == Unit.Dimension.COUNT_PC).findFirst().orElseThrow();

        assertThat(grams.allocatedQuantity())
                .as("pc 批次绝不能被 g 需求抵扣").isEqualByComparingTo("0");
        assertThat(grams.purchaseQuantity()).isEqualByComparingTo("500");
        assertThat(pieces.allocatedQuantity()).isEqualByComparingTo("2");
        assertThat(pieces.purchaseQuantity()).isEqualByComparingTo("0");
    }

    // ==================================================================
    // 04 §10.1 ②/④ · FIFO 与 expiryDate 快照
    // ==================================================================

    /**
     * {@code 04 §10.1} ② / ④：FIFO（最早到期优先）+ {@code allocations[].expiryDate} 是快照。
     *
     * <p>原型 44 屏「From the batch due today」就是靠 {@code expiryDate} 解释
     * 「为什么从这一批抵扣」。
     *
     * <p><b>改哪一行会变红</b>：把 {@code FIFO_ORDER} 里的
     * {@code Comparator.comparing(PoolBatch::expiryDate ...)} 删掉（退化成插入顺序），
     * 本条 {@code containsExactly("b_soon", "b_late")} 会变成 {@code ["b_late", "b_soon"]}。
     */
    @Test
    @DisplayName("§10.1 ②④：FIFO 最早到期优先，allocations 带到期日快照")
    void fifoOrderAndExpirySnapshot() {
        List<ShoppingCalcEngine.CalculatedItem> items = ShoppingCalcEngine.buildShoppingList(
                List.of(demand("i_pork", "7", Unit.G)),
                List.of(
                        // 故意把「晚到期」的放在前面：若退化成插入顺序，断言会红
                        active("b_late", "i_pork", "10", Unit.G, 20),
                        active("b_soon", "i_pork", "3", Unit.G, 1)),
                TODAY);

        ShoppingCalcEngine.CalculatedItem item = items.get(0);
        assertThat(item.allocations()).extracting(ShoppingCalcEngine.AllocationLine::batchId)
                .containsExactly("b_soon", "b_late");
        assertThat(item.allocations().get(0).quantity()).isEqualByComparingTo("3");
        assertThat(item.allocations().get(1).quantity()).isEqualByComparingTo("4");
        assertThat(item.allocations().get(0).expiryDate()).isEqualTo(TODAY.plusDays(1));
        assertThat(item.allocations().get(1).expiryDate()).isEqualTo(TODAY.plusDays(20));
    }

    /**
     * {@code 04 §10} 不变式：{@code SUM(allocatedToBatch) <= originalQuantity × toBaseFactor}。
     *
     * <p>注意必须<b>两边都在基准单位下</b>比较（契约 §10.1 末尾明确）：
     * 把基准量与原单位量比大小会在 {@code kg} 批次上产生「1 比 1000」的<b>假失败</b>。
     *
     * <p><b>改哪一行会变红</b>：把 {@code remainingInBase} 的初始值从
     * {@code quantity × toBaseFactor} 改成 {@code quantity}，下面的
     * {@code isLessThanOrEqualTo(ORIGINAL_IN_BASE)} 在 kg 批次上会得到
     * {@code 2000 <= 1000} → 红。
     */
    @Test
    @DisplayName("§10 不变式：每批抵扣总量 ≤ 该批原量（同以基准单位比较）")
    void allocatedNeverExceedsOriginalQuantity() {
        // 批次：2 kg，需求 2500 g → 应抵扣 2000 g，缺 500 g
        List<ShoppingCalcEngine.CalculatedItem> items = ShoppingCalcEngine.buildShoppingList(
                List.of(demand("i_beef", "2500", Unit.G)),
                List.of(active("b_beef", "i_beef", "2", Unit.KG, 10)),
                TODAY);

        ShoppingCalcEngine.CalculatedItem item = items.get(0);
        BigDecimal originalInBase = new BigDecimal("2").multiply(Unit.KG.toBaseFactor());
        BigDecimal allocatedToBatch = item.allocations().get(0).quantity();

        assertThat(allocatedToBatch).isEqualByComparingTo("2000");
        assertThat(allocatedToBatch)
                .as("必须与 originalQuantity × toBaseFactor 比较，不能拿原单位量比")
                .isLessThanOrEqualTo(originalInBase);
        assertThat(item.purchaseQuantity()).isEqualByComparingTo("500");
    }

    // ==================================================================
    // 04 §14 · 对账四条不变式
    // ==================================================================

    private static ShoppingCalcEngine.AllocationLine line(String batchId, String qty, int offset) {
        return new ShoppingCalcEngine.AllocationLine(batchId, new BigDecimal(qty), TODAY.plusDays(offset));
    }

    private static ShoppingCalcEngine.ExistingItem existing(String itemId, String ingredientId,
                                                            Unit.Dimension dimension,
                                                            PurchaseState state, boolean manual,
                                                            String required, String allocated,
                                                            String purchase,
                                                            List<ShoppingCalcEngine.AllocationLine> lines) {
        return new ShoppingCalcEngine.ExistingItem(itemId, ingredientId, dimension, state, manual,
                new BigDecimal(required), new BigDecimal(allocated), new BigDecimal(purchase),
                false, lines);
    }

    private static ShoppingCalcEngine.CalculatedItem calculated(String ingredientId,
                                                                Unit.Dimension dimension,
                                                                String required, String allocated,
                                                                String purchase) {
        return new ShoppingCalcEngine.CalculatedItem(ingredientId, dimension,
                new BigDecimal(required), new BigDecimal(allocated), new BigDecimal(purchase),
                dimension.baseUnit(), false, List.of());
    }

    /**
     * {@code 04 §14} 不变式 1：{@code PURCHASED} / {@code CANCELLED} 项<b>一个字节都不变</b>。
     *
     * <p>规则「不自动撤销已购买」：用户刚买的菜被改成「待买」是最刺眼的数据错误。
     *
     * <p><b>改哪一行会变红</b>：删掉 {@code if (item.state() != PurchaseState.PENDING)} 这个提前返回，
     * 下面 {@code decisions} 里 {@code it_purchased} 的 action 会从 {@code KEEP}
     * 变成 {@code UPDATE} 或 {@code CANCEL}（因为它在新清单里找不到），
     * 两条 {@code contains(...)} 断言即失败。
     */
    @Test
    @DisplayName("§18 #18 不变式 1：PURCHASED / CANCELLED 项对账后零变化")
    void reconcileLeavesPurchasedAndCancelledUntouched() {
        ShoppingCalcEngine.ReconcilePlan plan = ShoppingCalcEngine.planReconcile(
                List.of(
                        existing("it_purchased", "i_old", Unit.Dimension.MASS,
                                PurchaseState.PURCHASED, false, "10", "0", "10", List.of()),
                        existing("it_cancelled", "i_old2", Unit.Dimension.MASS,
                                PurchaseState.CANCELLED, false, "5", "0", "5", List.of())),
                // 新清单里两个都不再需要 → 若不变式被破坏，它们都会被 CANCELLED
                List.of(calculated("i_new", Unit.Dimension.MASS, "3", "0", "3")));

        assertThat(plan.decisions())
                .extracting(ShoppingCalcEngine.ReconcileDecision::itemId,
                        ShoppingCalcEngine.ReconcileDecision::action)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("it_purchased",
                                ShoppingCalcEngine.ReconcileAction.KEEP),
                        org.assertj.core.groups.Tuple.tuple("it_cancelled",
                                ShoppingCalcEngine.ReconcileAction.KEEP));
        assertThat(plan.changed().cancelled()).isZero();
        assertThat(plan.changed().updated()).isZero();
        assertThat(plan.additions()).hasSize(1);
        assertThat(plan.changed().added()).isEqualTo(1);
    }

    /**
     * {@code 04 §14} 不变式 2：{@code manual: true} 项<b>永不被取消</b>。
     *
     * <p>这是 {@code 01 §2.9} F-a 的立论基础：用户自己加的「for breakfast」牛奶
     * 不该因为菜单里没用到就消失。
     *
     * <p><b>改哪一行会变红</b>：删掉 {@code if (item.manual())} 的提前返回，
     * {@code it_manual} 会变成 {@code CANCEL}，{@code cancelled()} 变 1。
     */
    @Test
    @DisplayName("§18 #18 不变式 2：manual 项永不被取消（也不被覆盖数量）")
    void reconcileNeverCancelsManualItems() {
        ShoppingCalcEngine.ReconcilePlan plan = ShoppingCalcEngine.planReconcile(
                List.of(existing("it_manual", "i_milk", Unit.Dimension.VOLUME,
                        PurchaseState.PENDING, true, "2", "0", "2", List.of())),
                // 新清单完全没有 i_milk
                List.of(calculated("i_egg", Unit.Dimension.COUNT_PC, "4", "0", "4")));

        ShoppingCalcEngine.ReconcileDecision manual = plan.decisions().stream()
                .filter(d -> d.itemId().equals("it_manual")).findFirst().orElseThrow();
        assertThat(manual.action()).isEqualTo(ShoppingCalcEngine.ReconcileAction.KEEP);
        assertThat(plan.changed().cancelled()).isZero();
    }

    /**
     * {@code 04 §14} 不变式 3：同一批次不因反复对账被<b>重复计入</b> {@code allocations}。
     *
     * <p>每次都是<b>覆盖</b>（不是追加），而 fresh 的 allocations 本来就从干净池子重算。
     * 本用例证明：已有项带着旧分配，新计算结果里同一批次只出现一次，
     * 且 {@code UPDATE} 的目标就是<b>新</b>那一份（不是两者拼接）。
     *
     * <p><b>改哪一行会变红</b>：把 {@code applyPlan} 的 {@code UPDATE} 分支改成
     * 「追加」语义（{@code item.setAllocations(concat(...))}）—— 那需要同时改服务层与
     * 本纯函数的 {@code differs}；只改纯函数 `differs` 为「忽略 allocations」时，
     * 这条用例仍会通过（因为 UPDATE 仍发生）。因此本条真正锁定的是：
     * 目标 allocations 恰好只有一条且量为 4。
     */
    @Test
    @DisplayName("§18 #18 不变式 3：对账用覆盖语义，同一批次不被重复计入")
    void reconcileOverwritesAllocationsInsteadOfAppending() {
        ShoppingCalcEngine.ReconcilePlan plan = ShoppingCalcEngine.planReconcile(
                List.of(existing("it_rice", "i_rice", Unit.Dimension.MASS,
                        PurchaseState.PENDING, false, "10", "2", "8", List.of(line("b_rice", "2", 5)))),
                List.of(new ShoppingCalcEngine.CalculatedItem("i_rice", Unit.Dimension.MASS,
                        new BigDecimal("10"), new BigDecimal("4"), new BigDecimal("6"),
                        Unit.G, false, List.of(line("b_rice", "4", 5)))));

        ShoppingCalcEngine.ReconcileDecision decision = plan.decisions().get(0);
        assertThat(decision.action()).isEqualTo(ShoppingCalcEngine.ReconcileAction.UPDATE);
        assertThat(decision.target().allocations())
                .as("覆盖而不是追加：同一批次只能出现一次")
                .hasSize(1);
        assertThat(decision.target().allocations().get(0).batchId()).isEqualTo("b_rice");
        assertThat(decision.target().allocations().get(0).quantity()).isEqualByComparingTo("4");
    }

    /**
     * {@code 04 §14} 不变式 4：对账<b>幂等</b> —— 连续两次，第二次零差异。
     *
     * <p>契约 {@code 02 §F}：全 {@code PENDING} 项连续对账两次，第二次必须
     * {@code updated=0, added=0, cancelled=0}。
     *
     * <p><b>改哪一行会变红</b>：把 {@code differs(...)} 改成恒 {@code true}
     * （即「命中就算更新」），第二次对账会报 {@code updated=1} 而不是 {@code 0}。
     * 这是最自然的写错方式 —— 因为 {@code 04 §14} 的伪代码只写了
     * 「ELSE 覆盖」，没写「值相同时不计数」。
     */
    @Test
    @DisplayName("§18 #18 不变式 4：连续对账两次，第二次零差异")
    void reconcileIsIdempotent() {
        ShoppingCalcEngine.CalculatedItem freshItem = new ShoppingCalcEngine.CalculatedItem(
                "i_egg", Unit.Dimension.COUNT_PC,
                new BigDecimal("4"), new BigDecimal("1"), new BigDecimal("3"),
                Unit.PC, false, List.of(line("b_egg", "1", 2)));

        // ① 第一次：旧值不同 → UPDATE
        ShoppingCalcEngine.ReconcilePlan first = ShoppingCalcEngine.planReconcile(
                List.of(existing("it_egg", "i_egg", Unit.Dimension.COUNT_PC,
                        PurchaseState.PENDING, false, "9", "0", "9", List.of())),
                List.of(freshItem));
        assertThat(first.changed().updated()).isEqualTo(1);

        // ② 第二次：清单已被第一次写成 fresh 的值 → 必须零差异
        ShoppingCalcEngine.ExistingItem afterFirst = new ShoppingCalcEngine.ExistingItem(
                "it_egg", "i_egg", Unit.Dimension.COUNT_PC, PurchaseState.PENDING, false,
                new BigDecimal("4"), new BigDecimal("1"), new BigDecimal("3"),
                false, List.of(line("b_egg", "1", 2)));

        ShoppingCalcEngine.ReconcilePlan second = ShoppingCalcEngine.planReconcile(
                List.of(afterFirst), List.of(freshItem));

        assertThat(second.changed().updated()).as("第二次必须 updated=0").isZero();
        assertThat(second.changed().added()).isZero();
        assertThat(second.changed().cancelled()).isZero();
        assertThat(second.changed().untouched()).isEqualTo(1);
        assertThat(second.decisions().get(0).action()).isEqualTo(ShoppingCalcEngine.ReconcileAction.KEEP);
    }

    /**
     * {@code 04 §14} ③：「新清单为空 ≠ 该取消」—— 保守跳过。
     *
     * <p>若一次库存查询异常返回空清单，把全清单取消是灾难性的；
     * 契约明确选择「跳过」。
     *
     * <p><b>改哪一行会变红</b>：删掉 {@code if (freshItems.isEmpty())} 的提前返回，
     * {@code it_a}/{@code it_b} 都会被 {@code CANCEL}，{@code cancelled()} 变 2。
     */
    @Test
    @DisplayName("§14 ③：fresh 为空时保守跳过，不取消任何 PENDING 项")
    void reconcileSkipsWhenFreshIsEmpty() {
        ShoppingCalcEngine.ReconcilePlan plan = ShoppingCalcEngine.planReconcile(
                List.of(
                        existing("it_a", "i_a", Unit.Dimension.MASS,
                                PurchaseState.PENDING, false, "1", "0", "1", List.of()),
                        existing("it_b", "i_b", Unit.Dimension.MASS,
                                PurchaseState.PENDING, false, "1", "0", "1", List.of())),
                List.of());

        assertThat(plan.changed().cancelled()).isZero();
        assertThat(plan.changed().untouched()).isEqualTo(2);
    }

    /**
     * v1.14.0（§14 ③ 上下文化）：菜单已无 PENDING 餐食时，fresh 为空是「不再买菜」
     * 而非库存异常——旧 PENDING 项必须被取消，否则用户仍能入库。
     *
     * <p><b>改哪一行会变红</b>：把 {@code planReconcile} 的
     * {@code if (freshItems.isEmpty() && hasPendingMeals)} 改回
     * {@code if (freshItems.isEmpty())}，这里 cancelled() 会变 0。
     */
    @Test
    @DisplayName("v1.14.0：无待做餐食时 fresh 为空 → 取消旧 PENDING 项")
    void reconcileCancelsWhenNoPendingMealsRemain() {
        ShoppingCalcEngine.ReconcilePlan plan = ShoppingCalcEngine.planReconcile(
                List.of(existing("it_a", "i_a", Unit.Dimension.MASS,
                        PurchaseState.PENDING, false, "1", "0", "1", List.of())),
                List.of(), false);

        assertThat(plan.changed().cancelled()).isEqualTo(1);
        assertThat(plan.decisions().get(0).action())
                .isEqualTo(ShoppingCalcEngine.ReconcileAction.CANCEL);
    }

    /**
     * {@code 04 §14} ④：新菜单不再需要的 {@code PENDING} 项 → {@code CANCELLED}。
     *
     * <p>这是对账唯一真正「删」的动作，必须只作用于 {@code PENDING}（上面已有不变式 1 守着）。
     *
     * <p><b>改哪一行会变红</b>：把 {@code match == null} 分支的 {@code CANCEL} 改成 {@code KEEP}，
     * {@code cancelled()} 会变 0。
     */
    @Test
    @DisplayName("§14 ④：新清单不再需要的 PENDING 项被取消")
    void reconcileCancelsPendingItemsNoLongerNeeded() {
        ShoppingCalcEngine.ReconcilePlan plan = ShoppingCalcEngine.planReconcile(
                List.of(existing("it_gone", "i_gone", Unit.Dimension.MASS,
                        PurchaseState.PENDING, false, "5", "0", "5", List.of())),
                List.of(calculated("i_stay", Unit.Dimension.MASS, "2", "0", "2")));

        assertThat(plan.changed().cancelled()).isEqualTo(1);
        assertThat(plan.decisions().get(0).action()).isEqualTo(ShoppingCalcEngine.ReconcileAction.CANCEL);
    }

    // ==================================================================
    // 空输入 / 稳健性
    // ==================================================================

    /**
     * 空需求 → 空清单（不得返回一条「需 0 买 0」的行）。
     *
     * <p><b>改哪一行会变红</b>：把 {@code requiredByGroup} 的填充逻辑改成
     * 「遍历 pool 建行」，空需求下会产出若干行。
     */
    @Test
    @DisplayName("空需求 → 空清单（不产出行）")
    void emptyDemandsProduceNoItems() {
        assertThat(ShoppingCalcEngine.buildShoppingList(List.of(), List.of(
                active("b_x", "i_x", "5", Unit.G, 3)), TODAY)).isEmpty();
        assertThat(ShoppingCalcEngine.buildShoppingList(null, null, TODAY)).isEmpty();
    }

    /**
     * 零 / 负需求被跳过，不会产生负采购量。
     *
     * <p><b>改哪一行会变红</b>：删掉 {@code if (demand.quantity().compareTo(ZERO) <= 0) continue;}
     * 后，{@code -5} 会进 SUM，采购量变成 {@code -5}。
     */
    @Test
    @DisplayName("零/负需求被跳过（不得算出负采购量）")
    void nonPositiveDemandsAreIgnored() {
        List<ShoppingCalcEngine.CalculatedItem> items = ShoppingCalcEngine.buildShoppingList(
                List.of(demand("i_x", "0", Unit.G), demand("i_x", "-5", Unit.G),
                        demand("i_x", "3", Unit.G)),
                List.of(), TODAY);

        assertThat(items).hasSize(1);
        assertThat(items.get(0).requiredQuantity()).isEqualByComparingTo("3");
        assertThat(items.get(0).purchaseQuantity()).isEqualByComparingTo("3");
    }
}
