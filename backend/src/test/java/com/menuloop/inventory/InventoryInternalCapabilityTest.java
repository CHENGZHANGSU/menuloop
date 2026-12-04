package com.menuloop.inventory;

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
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.IngredientRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * C06 内部能力单测（v1.7.0 裁定 C-b）。
 *
 * <p>覆盖 {@link InventoryService#deductFifo} 五条不变式和
 * {@link InventoryService#replenish} 幂等。全部走真实 Spring 上下文 +
 * H2 仓储（不 mock），这样「SQL 层是否真的排除 EXPIRED」「幂等键是否真的落库」
 * 都被实际验证，而不是测测试自己的副本（契约 15 测试有效性守则）。
 */
@SpringBootTest
class InventoryInternalCapabilityTest {

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private BatchRepository batchRepository;

    @Autowired
    private IngredientRepository ingredientRepository;

    @Autowired
    private ExpiryCalculator expiryCalculator;

    private String newFamily() {
        return "f_test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private String newIngredient(String base) {
        String name = base + " " + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        return ingredientRepository.save(
                new Ingredient(name, IngredientCategory.VEGETABLE, Unit.G)).getId();
    }

    private Batch seed(String familyId, String ingredientId, String qty, Unit unit,
                       LocalDate expiry, BatchState state) {
        Batch batch = new Batch(familyId, ingredientId, new BigDecimal(qty), unit,
                expiry, StorageLocation.FRIDGE, BatchSource.MANUAL);
        batch.setState(state);
        return batchRepository.save(batch);
    }

    private static String errorCodeOf(Throwable ex) {
        assertThat(ex).isInstanceOf(ApiException.class);
        return ((ApiException) ex).errorCode().name();
    }

    // ==================================================================
    // deductFifo 五条不变式
    // ==================================================================

    @Test
    @DisplayName("C06 #1：EXPIRED 批次永不参与扣减（含 DISCARDED/CONSUMED 非 ACTIVE）")
    void deductFifoExcludesExpiredAndInactive() {
        String familyId = newFamily();
        String ingredientId = newIngredient("ExpiryGuard");
        LocalDate today = LocalDate.now();

        // 最早到期的是过期批次（-1 天）：若被选中，下面会拿走它的 5 份 → 断言红
        Batch expired = seed(familyId, ingredientId, "5", Unit.G, today.minusDays(1), BatchState.ACTIVE);
        Batch discarded = seed(familyId, ingredientId, "5", Unit.G, today.plusDays(2), BatchState.DISCARDED);
        Batch usable = seed(familyId, ingredientId, "10", Unit.G, today.plusDays(10), BatchState.ACTIVE);

        List<BatchView> result = inventoryService.deductFifo(
                familyId, ingredientId, new BigDecimal("4"), Unit.G, "idem-expired-" + UUID.randomUUID());

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo(usable.getId());
        assertThat(batchRepository.findById(expired.getId()).orElseThrow().getQuantity())
                .as("EXPIRED 批次数量必须原封不动")
                .isEqualByComparingTo("5");
        assertThat(batchRepository.findById(discarded.getId()).orElseThrow().getQuantity())
                .as("DISCARDED 批次不得被扣减")
                .isEqualByComparingTo("5");
        assertThat(batchRepository.findById(usable.getId()).orElseThrow().getQuantity())
                .isEqualByComparingTo("6");
    }

    @Test
    @DisplayName("C06 #2：FIFO —— 最早到期的可用批次先扣，且同一批次不重复抵扣")
    void deductFifoUsesEarliestExpiryFirstAndNoDuplicateBatch() {
        String familyId = newFamily();
        String ingredientId = newIngredient("FifoItem");
        LocalDate today = LocalDate.now();

        Batch later = seed(familyId, ingredientId, "10", Unit.G, today.plusDays(20), BatchState.ACTIVE);
        Batch earliest = seed(familyId, ingredientId, "3", Unit.G, today.plusDays(1), BatchState.ACTIVE);
        Batch middle = seed(familyId, ingredientId, "4", Unit.G, today.plusDays(5), BatchState.ACTIVE);

        // 需求 6：先扣 earliest 3，再扣 middle 3（middle 剩 1），later 一点不扣
        List<BatchView> result = inventoryService.deductFifo(
                familyId, ingredientId, new BigDecimal("6"), Unit.G, "idem-fifo-" + UUID.randomUUID());

        assertThat(result).hasSize(2);
        assertThat(result).extracting(BatchView::id)
                .containsExactly(earliest.getId(), middle.getId());
        assertThat(batchRepository.findById(earliest.getId()).orElseThrow().getState())
                .isEqualTo(BatchState.CONSUMED);
        assertThat(batchRepository.findById(earliest.getId()).orElseThrow().getQuantity())
                .isEqualByComparingTo("0");
        assertThat(batchRepository.findById(middle.getId()).orElseThrow().getQuantity())
                .isEqualByComparingTo("1");
        assertThat(batchRepository.findById(later.getId()).orElseThrow().getQuantity())
                .as("尚未轮到的批次不得被扣除")
                .isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("C06 #3：库存不足抛 40905，且全有或全无（不产生部分扣减）")
    void deductFifoInsufficientStockThrows40905WithoutPartialDeduction() {
        String familyId = newFamily();
        String ingredientId = newIngredient("ShortStock");
        LocalDate today = LocalDate.now();

        Batch b1 = seed(familyId, ingredientId, "2", Unit.G, today.plusDays(1), BatchState.ACTIVE);
        Batch b2 = seed(familyId, ingredientId, "3", Unit.G, today.plusDays(5), BatchState.ACTIVE);

        assertThatThrownBy(() -> inventoryService.deductFifo(
                familyId, ingredientId, new BigDecimal("6"), Unit.G,
                "idem-short-" + UUID.randomUUID()))
                .satisfies(ex -> assertThat(errorCodeOf(ex)).isEqualTo(ErrorCode.INSUFFICIENT_STOCK.name()));

        assertThat(batchRepository.findById(b1.getId()).orElseThrow().getQuantity()).isEqualByComparingTo("2");
        assertThat(batchRepository.findById(b2.getId()).orElseThrow().getQuantity()).isEqualByComparingTo("3");
        assertThat(batchRepository.findById(b1.getId()).orElseThrow().getState()).isEqualTo(BatchState.ACTIVE);
    }

    @Test
    @DisplayName("C06 #4：deductFifo 幂等 —— 同 key 重复调用只扣一次（策略 A）")
    void deductFifoIsIdempotent() {
        String familyId = newFamily();
        String ingredientId = newIngredient("IdemDeduct");
        String idemKey = "idem-deduct-" + UUID.randomUUID();
        Batch batch = seed(familyId, ingredientId, "10", Unit.G,
                LocalDate.now().plusDays(10), BatchState.ACTIVE);

        List<BatchView> first = inventoryService.deductFifo(
                familyId, ingredientId, new BigDecimal("3"), Unit.G, idemKey);
        List<BatchView> second = inventoryService.deductFifo(
                familyId, ingredientId, new BigDecimal("3"), Unit.G, idemKey);

        assertThat(first).extracting(BatchView::id).containsExactly(batch.getId());
        assertThat(second).extracting(BatchView::id).containsExactly(batch.getId());
        assertThat(batchRepository.findById(batch.getId()).orElseThrow().getQuantity())
                .as("同 key 第二次调用不得再次扣减")
                .isEqualByComparingTo("7");
    }

    @Test
    @DisplayName("C06 #5：全有或全无 —— 多批次场景失败时每一批都保持原样")
    void deductFifoAllOrNothingAcrossBatches() {
        String familyId = newFamily();
        String ingredientId = newIngredient("AtomicDeduct");
        LocalDate today = LocalDate.now();

        Batch b1 = seed(familyId, ingredientId, "2", Unit.G, today.plusDays(1), BatchState.ACTIVE);
        Batch b2 = seed(familyId, ingredientId, "3", Unit.G, today.plusDays(2), BatchState.ACTIVE);
        Batch b3 = seed(familyId, ingredientId, "4", Unit.G, today.plusDays(3), BatchState.ACTIVE);

        // 需求 9 > 总量 9 → 整体失败
        assertThatThrownBy(() -> inventoryService.deductFifo(
                familyId, ingredientId, new BigDecimal("10"), Unit.G,
                "idem-atomic-" + UUID.randomUUID()))
                .satisfies(ex -> assertThat(errorCodeOf(ex)).isEqualTo(ErrorCode.INSUFFICIENT_STOCK.name()));

        for (Batch b : List.of(b1, b2, b3)) {
            Batch reloaded = batchRepository.findById(b.getId()).orElseThrow();
            assertThat(reloaded.getQuantity()).isEqualByComparingTo(b.getQuantity());
            assertThat(reloaded.getState()).isEqualTo(BatchState.ACTIVE);
        }
    }

    // ==================================================================
    // replenish 幂等
    // ==================================================================

    @Test
    @DisplayName("C06：replenish 幂等 —— 同 key 只入一次库，source=PURCHASE")
    void replenishIsIdempotent() {
        String familyId = newFamily();
        String ingredientId = newIngredient("ReplenishItem");
        String idemKey = "idem-replenish-" + UUID.randomUUID();
        LocalDate expiry = LocalDate.now().plusDays(30);

        BatchView first = inventoryService.replenish(familyId, ingredientId,
                new BigDecimal("5"), Unit.G, expiry, BatchSource.PURCHASE, idemKey);
        BatchView second = inventoryService.replenish(familyId, ingredientId,
                new BigDecimal("5"), Unit.G, expiry, BatchSource.PURCHASE, idemKey);

        assertThat(first.id()).isEqualTo(second.id());
        assertThat(first.source()).isEqualTo(BatchSource.PURCHASE);
        assertThat(batchRepository.findByFamilyIdAndIngredientId(familyId, ingredientId))
                .as("幂等键必须阻止第二次入库")
                .hasSize(1);
        assertThat(batchRepository.findById(first.id()).orElseThrow().getQuantity())
                .isEqualByComparingTo("5");
    }

    @Test
    @DisplayName("C06：replenish 拒绝过期日期（40006）与非法数量（40004）")
    void replenishValidatesInputs() {
        String familyId = newFamily();
        String ingredientId = newIngredient("ReplenishValidate");

        assertThatThrownBy(() -> inventoryService.replenish(familyId, ingredientId,
                new BigDecimal("1"), Unit.G, LocalDate.now().minusDays(1),
                BatchSource.PURCHASE, null))
                .satisfies(ex -> assertThat(errorCodeOf(ex)).isEqualTo(ErrorCode.EXPIRY_IN_PAST.name()));

        assertThatThrownBy(() -> inventoryService.replenish(familyId, ingredientId,
                new BigDecimal("-1"), Unit.G, LocalDate.now().plusDays(1),
                BatchSource.PURCHASE, null))
                .satisfies(ex -> assertThat(errorCodeOf(ex)).isEqualTo(ErrorCode.INVALID_QUANTITY.name()));
    }

    @Test
    @DisplayName("C06：ExpiryCalculator 是唯一判定来源 —— 今天到期判 NEAR_EXPIRY 而非 EXPIRED")
    void internalCapabilityUsesExpiryCalculator() {
        String familyId = newFamily();
        String ingredientId = newIngredient("BoundaryItem");
        LocalDate today = LocalDate.now();
        Batch batch = seed(familyId, ingredientId, "2", Unit.G, today, BatchState.ACTIVE);

        assertThat(expiryCalculator.statusOf(batch.getExpiryDate(), today))
                .isEqualTo(StorageStatus.NEAR_EXPIRY);
        assertThat(expiryCalculator.remainingDays(batch.getExpiryDate(), today)).isZero();

        // 今天到期的批次仍可参与 FIFO 扣减（04 §1 边界）
        List<BatchView> result = inventoryService.deductFifo(
                familyId, ingredientId, new BigDecimal("1"), Unit.G, "idem-boundary-" + UUID.randomUUID());
        assertThat(result).extracting(BatchView::id).containsExactly(batch.getId());
    }
}
