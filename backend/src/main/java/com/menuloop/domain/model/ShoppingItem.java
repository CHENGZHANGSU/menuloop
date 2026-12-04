package com.menuloop.domain.model;

import com.menuloop.domain.enums.PurchaseState;
import com.menuloop.domain.enums.Unit;
import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 采购项（契约 {@code 01} §2.9，需求 F02–F06）。
 *
 * <p><b>不变式</b>（{@code 04} §10，必须由单元测试覆盖）：
 * {@code purchaseQuantity = max(requiredQuantity - allocatedQuantity, 0)}。
 *
 * <p>分组键是 {@code (ingredientId, dimension)}，<b>一个维度一行</b>（v1.1），
 * 每行带自己的 {@code unit}。{@code unitNeedsConfirm = true} 表示该食材
 * 还存在其它维度的需求未合并进来，前端必须让用户确认。
 */
@Entity
@Table(
        name = "shopping_item",
        indexes = {
                @Index(name = "idx_si_list", columnList = "list_id"),
                @Index(name = "idx_si_state", columnList = "state")
        }
)
public class ShoppingItem extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "list_id", nullable = false)
    private ShoppingList shoppingList;

    @Column(name = "ingredient_id", nullable = false, length = 40)
    private String ingredientId;

    /** 菜单所需总量（已换算到本行维度基准单位）。 */
    @Column(name = "required_quantity", nullable = false, precision = 18, scale = 3)
    private BigDecimal requiredQuantity;

    /** 被可用库存（FIFO）抵扣的量。 */
    @Column(name = "allocated_quantity", nullable = false, precision = 18, scale = 3)
    private BigDecimal allocatedQuantity = BigDecimal.ZERO;

    /** 需采购量 = max(required - allocated, 0)。 */
    @Column(name = "purchase_quantity", nullable = false, precision = 18, scale = 3)
    private BigDecimal purchaseQuantity = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "unit", nullable = false, length = 12)
    private Unit unit;

    /** true = 该食材另有其它维度需求未合并，需用户确认（规则「单位换算」）。 */
    @Column(name = "unit_needs_confirm", nullable = false)
    private boolean unitNeedsConfirm;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 16)
    private PurchaseState state = PurchaseState.PENDING;

    /** 实际购买量（F06），未购买时为 null。 */
    @Column(name = "actual_quantity", precision = 18, scale = 3)
    private BigDecimal actualQuantity;

    /**
     * 是否为用户手动添加的采购项（契约 {@code 02} §F v1.2 新增的 {@code POST /api/shopping-lists/items}）。
     *
     * <p><b>为什么必须是持久化字段而不是计算属性：</b>
     * 菜单变更联动（F07，{@code 04} §14）的规则是「手动项<b>不被自动取消</b>，
     * 只由用户手动处理」。若没有这个标记，F07 无法区分「这条是引擎算出来的」
     * 与「这条是用户自己加的」，只能一刀切地全部取消或全部保留，
     * 两者都是错的：前者会删掉用户刚加的东西，后者会让过期需求一直挂在清单上。
     */
    @Column(name = "manual", nullable = false)
    private boolean manual;

    /** 用户为手动项填写的备注（如 {@code "for breakfast"}），可为空。 */
    @Column(name = "note", length = 200)
    private String note;

    /** 库存分配明细：记录「批次 → 抵扣量」，保证同一批次不重复抵扣。 */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "shopping_item_allocation", joinColumns = @JoinColumn(name = "item_id"))
    @jakarta.persistence.OrderBy("batchId ASC")
    private List<Allocation> allocations = new ArrayList<>();

    protected ShoppingItem() {
    }

    public ShoppingItem(ShoppingList shoppingList, String ingredientId, BigDecimal requiredQuantity, Unit unit) {
        this.shoppingList = shoppingList;
        this.ingredientId = ingredientId;
        this.requiredQuantity = requiredQuantity;
        this.unit = unit;
        this.state = PurchaseState.PENDING;
        recalculate(null);
    }

    @Override
    protected String prefix() {
        return "si";
    }

    /**
     * 重算派生字段（{@code 04} §10 不变式）。
     *
     * <p>只在此处一处赋值，保证 {@code purchaseQuantity} 永远与
     * {@code required - allocated} 一致，不会出现两处各算一次而漂移。
     *
     * @param allocated 已分配量；null 视为 0
     */
    public void recalculate(BigDecimal allocated) {
        this.allocatedQuantity = allocated == null ? BigDecimal.ZERO : allocated;
        BigDecimal diff = this.requiredQuantity.subtract(this.allocatedQuantity);
        this.purchaseQuantity = diff.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : diff;
    }

    /** 库存分配明细行（值对象，随采购项持久化）。 */
    @jakarta.persistence.Embeddable
    public static class Allocation {

        @Column(name = "batch_id", nullable = false, length = 40)
        private String batchId;

        @Column(name = "quantity", nullable = false, precision = 18, scale = 3)
        private BigDecimal quantity;

        /**
         * 被分配批次的到期日（快照，非关联）。
         *
         * <p>契约 {@code 01} §2.9 的 {@code allocations[]} 要求带 {@code expiryDate}，
         * 前端据此向用户解释「为什么抵扣的是这一批」。
         * <b>快照而不是每次 join {@code Batch}</b>，有两个理由：
         * <ol>
         *   <li>清单生成后批次可能被消耗/丢弃，实时 join 会拿到对不上的数据；</li>
         *   <li>清单页是高频读取，避免每次渲染多一轮查库（F 模块已提示过量问题）。</li>
         * </ol>
         */
        @Column(name = "expiry_date")
        private java.time.LocalDate expiryDate;

        protected Allocation() {
        }

        public Allocation(String batchId, BigDecimal quantity) {
            this(batchId, quantity, null);
        }

        public Allocation(String batchId, BigDecimal quantity, java.time.LocalDate expiryDate) {
            this.batchId = batchId;
            this.quantity = quantity;
            this.expiryDate = expiryDate;
        }

        public String getBatchId() {
            return batchId;
        }

        public BigDecimal getQuantity() {
            return quantity;
        }

        public java.time.LocalDate getExpiryDate() {
            return expiryDate;
        }
    }

    public ShoppingList getShoppingList() {
        return shoppingList;
    }

    public void setShoppingList(ShoppingList shoppingList) {
        this.shoppingList = shoppingList;
    }

    public String getIngredientId() {
        return ingredientId;
    }

    public void setIngredientId(String ingredientId) {
        this.ingredientId = ingredientId;
    }

    public BigDecimal getRequiredQuantity() {
        return requiredQuantity;
    }

    public void setRequiredQuantity(BigDecimal requiredQuantity) {
        this.requiredQuantity = requiredQuantity;
        recalculate(this.allocatedQuantity);
    }

    public BigDecimal getAllocatedQuantity() {
        return allocatedQuantity;
    }

    public BigDecimal getPurchaseQuantity() {
        return purchaseQuantity;
    }

    /** 用户手动改采购量（F05）。不改 required/allocated，只覆盖 purchase。 */
    public void overridePurchaseQuantity(BigDecimal value) {
        this.purchaseQuantity = value == null ? BigDecimal.ZERO : value;
    }

    public Unit getUnit() {
        return unit;
    }

    public void setUnit(Unit unit) {
        this.unit = unit;
    }

    public boolean isUnitNeedsConfirm() {
        return unitNeedsConfirm;
    }

    public void setUnitNeedsConfirm(boolean unitNeedsConfirm) {
        this.unitNeedsConfirm = unitNeedsConfirm;
    }

    public PurchaseState getState() {
        return state;
    }

    public void setState(PurchaseState state) {
        this.state = state;
    }

    public BigDecimal getActualQuantity() {
        return actualQuantity;
    }

    public void setActualQuantity(BigDecimal actualQuantity) {
        this.actualQuantity = actualQuantity;
    }

    /** 是否为用户手动添加项（F06）。手动项在菜单变更联动（F07）时不被自动取消。 */
    public boolean isManual() {
        return manual;
    }

    public void setManual(boolean manual) {
        this.manual = manual;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public List<Allocation> getAllocations() {
        return allocations;
    }

    public void setAllocations(List<Allocation> allocations) {
        this.allocations = allocations == null ? new ArrayList<>() : allocations;
    }
}
