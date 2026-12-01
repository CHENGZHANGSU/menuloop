package com.menuloop.domain.model;

import com.menuloop.domain.enums.BatchSource;
import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.StorageLocation;
import com.menuloop.domain.enums.Unit;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 库存批次（契约 {@code 01} §2.4，需求 C01/C03）。
 *
 * <p>批次是「临期判断」「库存分配（FIFO）」「库存抵扣」的<b>最小单位</b>（C03）：
 * 同一种食材可存在多个批次，各有独立数量、单位、到期日。
 *
 * <p>关键约束：
 * <ul>
 *   <li>{@code originalQuantity} 记录初次入库量，用于校验
 *       {@code SUM(allocatedToBatch) <= batch.originalQuantity}（{@code 04} §10 不变式）</li>
 *   <li>{@code storageStatus} / {@code remainingDays} 是<b>计算字段</b>，
 *       不落库，由 {@link com.menuloop.inventory.ExpiryCalculator} 在响应时实时算</li>
 *   <li>数量一律 {@link BigDecimal}，JSON 序列化为十进制字符串（铁律 6）</li>
 * </ul>
 */
@Entity
@Table(
        name = "batch",
        indexes = {
                @Index(name = "idx_batch_family_ingredient", columnList = "family_id,ingredient_id"),
                @Index(name = "idx_batch_family_state_expiry", columnList = "family_id,state,expiry_date")
        }
)
public class Batch extends BaseEntity {

    /** 所属家庭。所有查询强制带此过滤（A05 / I09）。 */
    @Column(name = "family_id", nullable = false, length = 40)
    private String familyId;

    @Column(name = "ingredient_id", nullable = false, length = 40)
    private String ingredientId;

    /** 当前剩余数量。扣减时递减，归零则 state → CONSUMED。 */
    @Column(name = "quantity", nullable = false, precision = 18, scale = 3)
    private BigDecimal quantity;

    /** 初次入库量；不随扣减变化，供不变式校验与统计（H01）。 */
    @Column(name = "original_quantity", nullable = false, precision = 18, scale = 3)
    private BigDecimal originalQuantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "unit", nullable = false, length = 12)
    private Unit unit;

    /** 到期日。临期/过期判定的唯一依据（{@code 04} §1）。 */
    @Column(name = "expiry_date", nullable = false)
    private LocalDate expiryDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "storage_location", length = 16)
    private StorageLocation storageLocation;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 16)
    private BatchState state = BatchState.ACTIVE;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 16)
    private BatchSource source = BatchSource.MANUAL;

    protected Batch() {
    }

    public Batch(String familyId, String ingredientId, BigDecimal quantity, Unit unit,
                 LocalDate expiryDate, StorageLocation storageLocation, BatchSource source) {
        this.familyId = familyId;
        this.ingredientId = ingredientId;
        this.quantity = quantity;
        this.originalQuantity = quantity;
        this.unit = unit;
        this.expiryDate = expiryDate;
        this.storageLocation = storageLocation;
        this.source = source;
        this.state = BatchState.ACTIVE;
    }

    @Override
    protected String prefix() {
        return "b";
    }

    /** 是否可参与抵扣与推荐：只认 {@code ACTIVE}（{@code 04} §2 铁律）。 */
    public boolean isAvailable() {
        return this.state == BatchState.ACTIVE && this.quantity != null
                && this.quantity.compareTo(BigDecimal.ZERO) > 0;
    }

    public String getFamilyId() {
        return familyId;
    }

    public void setFamilyId(String familyId) {
        this.familyId = familyId;
    }

    public String getIngredientId() {
        return ingredientId;
    }

    public void setIngredientId(String ingredientId) {
        this.ingredientId = ingredientId;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
    }

    public BigDecimal getOriginalQuantity() {
        return originalQuantity;
    }

    public void setOriginalQuantity(BigDecimal originalQuantity) {
        this.originalQuantity = originalQuantity;
    }

    public Unit getUnit() {
        return unit;
    }

    public void setUnit(Unit unit) {
        this.unit = unit;
    }

    public LocalDate getExpiryDate() {
        return expiryDate;
    }

    public void setExpiryDate(LocalDate expiryDate) {
        this.expiryDate = expiryDate;
    }

    public StorageLocation getStorageLocation() {
        return storageLocation;
    }

    public void setStorageLocation(StorageLocation storageLocation) {
        this.storageLocation = storageLocation;
    }

    public BatchState getState() {
        return state;
    }

    public void setState(BatchState state) {
        this.state = state;
    }

    public BatchSource getSource() {
        return source;
    }

    public void setSource(BatchSource source) {
        this.source = source;
    }
}
