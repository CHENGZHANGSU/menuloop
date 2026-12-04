package com.menuloop.shopping.dto;

import com.menuloop.domain.enums.IngredientCategory;
import com.menuloop.domain.enums.PurchaseState;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 采购模块的响应载体（契约 {@code 02} §F · v1.10.0，需求 F02–F06）。
 *
 * <h3>类型约定</h3>
 * <ul>
 *   <li>所有数量字段都是 {@link java.math.BigDecimal}：全局 {@code JacksonConfig}
 *       把它序列化成<b>十进制字符串</b>（铁律 6，{@code "500"} 而不是 {@code 500}）。
 *       <b>不要</b>在这里预先转成 String —— 那会让内部方法拿不到数值，
 *       也会绕开「忘加注解也安全」的默认方向。</li>
 *   <li>{@code unit} 是 {@code String}（{@code Unit#wire()} 的 {@code g/kg/ml/L/pc/...}），
 *       不是枚举名 {@code G}/{@code PC}。</li>
 *   <li>{@code category} / {@code ingredientName} 是<b>派生字段</b>（来自 {@code Ingredient}），
 *       不落库（契约 {@code 01} §2.9 v1.10.0 补充）。</li>
 *   <li>本模块没有 {@code avgScore}/{@code matchScore}/{@code rate}，因此
 *       <b>不需要</b> {@code ScoreSerializer}（契约 {@code 14} §2 明确禁止滥用它）。</li>
 * </ul>
 */
public final class ShoppingViews {

    private ShoppingViews() {
    }

    /** 库存分配明细（契约 {@code 01} §2.9；{@code quantity} 为<b>基准单位</b>）。 */
    public record AllocationView(String batchId, java.math.BigDecimal quantity, LocalDate expiryDate) {
    }

    /**
     * 采购项（契约 {@code 01} §2.9）。
     *
     * <p>不变式：{@code purchaseQuantity = max(requiredQuantity − allocatedQuantity, 0)}，
     * 由服务端算，前端不得减（铁律 4）。
     *
     * @param unitNeedsConfirm 该食材还有<b>其它维度</b>的需求未被合并进来 → 需用户确认
     *                         （v1.5.0 #11：跨维度时<b>两行都</b>为 true）
     * @param manual           用户手动添加项；F07 对账时永不被自动取消
     * @param actualQuantity   实际购买量（F06），未购买时显式 {@code null}
     */
    public record ShoppingItemView(
            String id,
            String ingredientId,
            String ingredientName,
            IngredientCategory category,
            java.math.BigDecimal requiredQuantity,
            java.math.BigDecimal allocatedQuantity,
            java.math.BigDecimal purchaseQuantity,
            String unit,
            boolean unitNeedsConfirm,
            PurchaseState state,
            boolean manual,
            String note,
            java.math.BigDecimal actualQuantity,
            List<AllocationView> allocations) {
    }

    /**
     * 清单主体（{@code GET /api/shopping-lists} 的嵌套形状）。
     *
     * <p>{@code groupedByCategory} 的 key 是 {@code IngredientCategory} 的枚举名
     * （{@code "VEGETABLE"} / {@code "DAIRY"} ...），无分类的项归入 {@code "OTHER"}。
     */
    public record ShoppingListBody(
            String id,
            String menuId,
            List<ShoppingItemView> items,
            Map<String, List<ShoppingItemView>> groupedByCategory) {
    }

    /**
     * {@code POST /api/shopping-lists/generate} 的响应。
     *
     * <p><b>刻意保留扁平外壳</b>（v1.10.0 F-g / b5）：已交付的
     * {@code stores/shopping.js} 按 {@code {listId, items}} 归一化，
     * 把它改成嵌套会破坏前端。字段补齐（{@code menuId} + {@code groupedByCategory}）
     * 已经消除了「同一份数据两种形状」的根因，无需再改外壳。
     */
    public record GenerateEnvelope(
            String listId,
            String menuId,
            List<ShoppingItemView> items,
            Map<String, List<ShoppingItemView>> groupedByCategory) {
    }

    /** {@code GET /api/shopping-lists}：无清单时 {@code list} 为显式 {@code null}。 */
    public record ListEnvelope(ShoppingListBody list) {
    }

    /** 单条采购项的响应信封（{@code PUT} / {@code POST} items 共用）。 */
    public record ItemEnvelope(ShoppingItemView item) {
    }

    /** {@code POST /api/shopping-lists/items/{itemId}/purchase} 的响应。 */
    public record PurchaseEnvelope(ShoppingItemView item, PurchaseBatch batch) {
    }

    /**
     * 入库后新建的批次（只回必要的四个字段）。
     *
     * <p>{@code expiryDate} <b>必须</b>回传：用户没填到期日时服务端按
     * {@code today + 7} 兜底（契约 {@code 04} §13.1 F-c），
     * 前端据此提示「已入库，7 天后到期」。不回传会让用户以为食材永久有效。
     */
    public record PurchaseBatch(
            String id,
            String ingredientId,
            java.math.BigDecimal quantity,
            String unit,
            LocalDate expiryDate,
            String source) {
    }

    /** 对账计数（契约 {@code 02} §F {@code changed{updated,added,cancelled,untouched}}）。 */
    public record Changed(int updated, int added, int cancelled, int untouched) {
    }

    /** {@code POST /api/decisions/{id}/menu-changed} 的响应（v1.10.0 F-d 对账语义）。 */
    public record ReconcileEnvelope(ShoppingListBody list, Changed changed) {
    }
}
