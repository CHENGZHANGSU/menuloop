package com.menuloop.shopping.dto;

/**
 * 采购模块的请求体（契约 {@code 02} §F · v1.10.0）。
 *
 * <p><b>铁律 3</b>：这里<b>没有</b>任何 {@code familyId} 字段 ——
 * 家庭维度由服务端从 token 解析（{@code CurrentUserContext.requireFamilyId()}）。
 */
public final class ShoppingRequests {

    private ShoppingRequests() {
    }

    /** {@code POST /api/shopping-lists/generate}：{@code {menuId}}。 */
    public record Generate(String menuId) {
    }

    /**
     * {@code PUT /api/shopping-lists/items/{itemId}}：三个字段<b>全部可选</b>，只更新出现的。
     *
     * @param purchaseQuantity 用户覆盖的采购量；<b>不得</b>反向改 required/allocated
     *                         （那是服务端的事实，改写会在下次对账被静默冲掉）
     * @param state            只允许 {@code PENDING} / {@code PURCHASED} / {@code CANCELLED}。
     *                         置 {@code PURCHASED} 走本端点<b>不建批次</b>；
     *                         要入库必须走 {@code /purchase}
     * @param note             备注
     */
    public record UpdateItem(String purchaseQuantity, String state, String note) {
    }

    /**
     * {@code POST /api/shopping-lists/items}：手动添加一条采购项。
     *
     * <p>手动项的 {@code unit} 保留用户填的<b>原单位</b>，不换算到基准单位
     * （用户说「2 L」就该看到「2 L」，改成「2000 ml」是噪声），
     * 因此其 {@code unitNeedsConfirm} 恒为 {@code false}。
     */
    public record AddItem(String ingredientId,
                          String purchaseQuantity,
                          String unit,
                          String category,
                          String note) {
    }

    /**
     * {@code POST /api/shopping-lists/items/{itemId}/purchase}：确认购买入库。
     *
     * @param actualQuantity 缺省 = {@code item.purchaseQuantity}
     * @param expiryDate     {@code YYYY-MM-DD}，<b>可选</b>；缺省 {@code today + 7}
     *                       （契约 {@code 04} §13.1 F-c）。过去日期 → {@code 40006}
     */
    public record Purchase(String actualQuantity, String expiryDate) {
    }

    /** {@code POST /api/decisions/{id}/menu-changed}：{@code {menuId}} 可选。 */
    public record Reconcile(String menuId) {
    }
}
