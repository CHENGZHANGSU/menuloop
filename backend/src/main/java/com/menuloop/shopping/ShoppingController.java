package com.menuloop.shopping;

import com.menuloop.common.ApiResponse;
import com.menuloop.security.CurrentUserContext;
import com.menuloop.shopping.dto.ShoppingRequests;
import com.menuloop.shopping.dto.ShoppingViews;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 采购清单与菜单对账接口（契约 {@code 02} §F · v1.10.0，需求 F02–F07）。
 *
 * <h3>权限矩阵</h3>
 *
 * <p>全部端点<b>只要求家庭成员</b>（{@code requireFamilyId()}），不含 {@code requireAdmin()}：
 * 采购是全家人的线下动作（原型 47/48 屏的勾选与「Mark bought」对所有成员可见），
 * 而 {@code 02 §F} 没有给任何一个采购端点标 ADMIN
 * （对比之下 {@code §C} 的库存写操作与 {@code §E} 的 confirm 都明确标了）。
 * 未标即不要求 —— 这是与 C/E 一致的判读口径。
 *
 * <h3>幂等</h3>
 *
 * <p>只有 {@code /purchase} 需要（{@code OP_PURCHASE_ITEM}，策略 A）：
 * 它会产生库存副作用。其余端点要么是纯读，要么是「覆盖式」写（重复执行结果相同），
 * 故不占用幂等键。
 *
 * <p><b>铁律 3</b>：{@code familyId} 只从 {@link CurrentUserContext#requireFamilyId()} 取。
 */
@RestController
@RequestMapping("/api")
public class ShoppingController {

    private final ShoppingService shoppingService;

    public ShoppingController(ShoppingService shoppingService) {
        this.shoppingService = shoppingService;
    }

    // ==================================================================
    // F02–F04 · POST /api/shopping-lists/generate
    // ==================================================================

    /**
     * 生成 / 重算采购清单 → {@code {listId, menuId, items, groupedByCategory}}。
     *
     * <p>服务端执行 F02–F04：按 {@code (ingredientId, dimension)} 合并、同维度换算到基准单位、
     * FIFO 库存抵扣（<b>不重复</b>）。{@code purchaseQuantity} 由服务端算，前端不得减。
     *
     * <p><b>幂等</b>：同一 {@code menuId} 重复 generate <b>不新建第二份清单</b>，
     * 复用并就地重算（与 F07 对账同一条代码路径）。否则用户点两次「生成」就会有两份清单，
     * {@code GET /api/shopping-lists} 只能取到一份，另一份变孤儿。
     */
    @PostMapping("/shopping-lists/generate")
    public ApiResponse<ShoppingViews.GenerateEnvelope> generate(
            @RequestBody(required = false) ShoppingRequests.Generate request) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(shoppingService.generate(familyId, request));
    }

    // ==================================================================
    // F05 · GET /api/shopping-lists?menuId=
    // ==================================================================

    /**
     * 采购清单详情 → {@code {list}}；无清单时 {@code list} 为显式 {@code null}。
     *
     * @param menuId <b>可选</b>（v1.10.0 F-h）：F11 多日菜单下必须能指定「哪一份」；
     *               缺省取家庭最新一份
     */
    @GetMapping("/shopping-lists")
    public ApiResponse<ShoppingViews.ListEnvelope> get(
            @RequestParam(required = false) String menuId) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(new ShoppingViews.ListEnvelope(shoppingService.get(familyId, menuId)));
    }

    // ==================================================================
    // F05 · PUT /api/shopping-lists/items/{itemId}
    // ==================================================================

    /**
     * 修改采购项（三个字段全部可选）→ {@code {item}}。
     *
     * <p>改 {@code purchaseQuantity} <b>不得</b>反向改 {@code required/allocated}：
     * 用户是在「我要买 3 个」这个层面覆盖，{@code required − allocated} 是服务端的事实。
     *
     * <p>置 {@code state = PURCHASED} 走本端点<b>不建批次</b>；
     * 要入库必须走 {@code /purchase}（本端点是「我在店里买了」的勾选）。
     */
    @PutMapping("/shopping-lists/items/{itemId}")
    public ApiResponse<ShoppingViews.ItemEnvelope> updateItem(
            @PathVariable("itemId") String itemId,
            @RequestBody(required = false) ShoppingRequests.UpdateItem request) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(new ShoppingViews.ItemEnvelope(
                shoppingService.updateItem(familyId, itemId, request)));
    }

    // ==================================================================
    // F05 · POST /api/shopping-lists/items（手动添加）
    // ==================================================================

    /**
     * 手动添加采购项 → {@code {item}}，带 {@code manual: true}。
     *
     * <p>手动项在对账（F07）时<b>不被自动取消、数量也不被覆盖</b>，
     * 其 {@code unit} 保留用户填的原单位（不换算到基准单位），
     * 因此 {@code unitNeedsConfirm} 恒为 {@code false}。
     */
    @PostMapping("/shopping-lists/items")
    public ApiResponse<ShoppingViews.ItemEnvelope> addItem(
            @RequestBody(required = false) ShoppingRequests.AddItem request) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(new ShoppingViews.ItemEnvelope(
                shoppingService.addItem(familyId, request)));
    }

    // ==================================================================
    // F06 · POST /api/shopping-lists/items/{itemId}/purchase
    // ==================================================================

    /**
     * 确认购买 → 入库 → {@code {item, batch}}。
     *
     * <ul>
     *   <li>{@code actualQuantity} 缺省 = {@code item.purchaseQuantity}；</li>
     *   <li>{@code expiryDate} 可选，缺省 {@code today + 7}（F-c）；过去日期 → {@code 40006}；</li>
     *   <li>以<b>实际数量</b>入库并回写 {@code actualQuantity}（需求 F06）；</li>
     *   <li>幂等：策略 A（{@code OP_PURCHASE_ITEM}），重复调用返回<b>首次结果</b>，不建第二个批次；</li>
     *   <li>非 {@code PENDING} 项 → {@code 40931}；</li>
     *   <li><b>必须调 {@code InventoryService.replenish(..., idemKey = null)}</b>（F-i）。</li>
     * </ul>
     *
     * <p>{@code 02 §F} 没有给本端点标 ADMIN —— 采购是家庭成员的动作。
     */
    @PostMapping("/shopping-lists/items/{itemId}/purchase")
    public ApiResponse<ShoppingViews.PurchaseEnvelope> purchase(
            @PathVariable("itemId") String itemId,
            @RequestBody(required = false) ShoppingRequests.Purchase request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(shoppingService.purchase(familyId, itemId, request, idemKey));
    }

    // ==================================================================
    // F07 · POST /api/decisions/{id}/menu-changed（v1.10.0 F-d：对账 refresh）
    // ==================================================================

    /**
     * 对账刷新 → {@code {list, changed{updated,added,cancelled,untouched}}}。
     *
     * <p><b>v1.10.0 F-d 重新定义</b>：不再是「菜单被改之后的联动」（系统里根本没有
     * 改菜单的接口，它<b>不可能</b>被调用），而是按<b>当前菜单 + 当前库存</b>重算，
     * 只收敛 {@code PENDING} 项。这恰好就是原型 48 屏 *Menu changed* 的真实动作。
     *
     * <p>四条不变式见 {@link ShoppingCalcEngine#planReconcile}：
     * ① {@code PURCHASED}/{@code CANCELLED} 零变化；② {@code manual} 项永不被取消；
     * ③ 同一批次不被重复计入；④ 连续两次第二次零差异。
     *
     * <p>路径挂在 {@code /decisions/{id}} 下是契约原文的位置，但归属仍是 F（清单侧）。
     */
    @PostMapping("/decisions/{id}/menu-changed")
    public ApiResponse<ShoppingViews.ReconcileEnvelope> menuChanged(
            @PathVariable("id") String cycleId,
            @RequestBody(required = false) ShoppingRequests.Reconcile request) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(shoppingService.reconcile(familyId, cycleId, request));
    }
}
