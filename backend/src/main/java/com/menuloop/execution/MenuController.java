package com.menuloop.execution;

import com.menuloop.common.ApiException;
import com.menuloop.common.ApiResponse;
import com.menuloop.common.ErrorCode;
import com.menuloop.execution.dto.ExecutionRequests;
import com.menuloop.execution.dto.ExecutionViews;
import com.menuloop.security.CurrentUserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 菜单与餐食执行接口（契约 {@code 02} §F · v1.10.0，需求 F01/F08/F09/F10）。
 *
 * <h3>权限矩阵（<b>顺序敏感</b>，与 {@code DecisionController} 同一条规矩）</h3>
 * <ul>
 *   <li><b>只读</b>（menus/current、menus/{id}、menus/history）：全体家庭成员，
 *       只调 {@code requireFamilyId()}。</li>
 *   <li><b>写操作</b>（meals/complete、meals/cancel、tasks/claim）：
 *       {@code 02 §F} 的需求原文是「管理员<b>/负责人</b>将餐食标记为 COMPLETED 或 CANCELLED」
 *       （F08），{@code /tasks/{mealId}/claim} 的语义又是「认领人 = 调用者本人」（F10）。
 *       若一律要求 ADMIN，普通成员就永远无法认领与完成自己那份饭 —— 核心流程直接废掉。
 *       <b>判断</b>：按「家庭成员即可」实现（只调 {@code requireFamilyId()}）——
 *       这些动作的后果局限在本家庭内部，且既有 {@code PUT /api/shopping-lists/items/{id}}
 *       也是成员可改的勾选动作。此判断已在交付回报中提请 lead 确认。</li>
 * </ul>
 *
 * <p><b>铁律 3</b>：{@code familyId} 只从 {@link CurrentUserContext#requireFamilyId()} 取，
 * 请求体与路径里没有任何 {@code familyId}。
 */
@RestController
@RequestMapping("/api")
public class MenuController {

    private final MenuQueryService menuQueryService;
    private final MealExecutionService mealExecutionService;

    public MenuController(MenuQueryService menuQueryService,
                          MealExecutionService mealExecutionService) {
        this.menuQueryService = menuQueryService;
        this.mealExecutionService = mealExecutionService;
    }

    // ==================================================================
    // F01 · GET /api/menus/current
    // ==================================================================

    /**
     * 当前确认菜单 → {@code {menu}}。
     *
     * <p>无已确认菜单时 {@code menu} 为<b>显式 null</b>（不是 404）：
     * 前端靠 {@code menu === null} 渲染 EmptyState，与 B 的 {@code currentMenu} 同源同构。
     */
    @GetMapping("/menus/current")
    public ApiResponse<ExecutionViews.MenuEnvelope> current() {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(new ExecutionViews.MenuEnvelope(menuQueryService.current(familyId)));
    }

    /**
     * v1.10.0 新增（F-a）：指定菜单 → {@code {menu}}。
     *
     * <p>不属于本家庭 → {@code 40301}（不是 404，避免枚举探测）。
     *
     * <p><b>为什么必须补</b>：UI08 的路由是 {@code /menu/detail/:menuId}。
     * 没有本端点时，用户从历史列表点进 {@code mn_OLD} 只会看到「当前菜单」——
     * 页面内容与 URL 不符且无任何提示。
     */
    @GetMapping("/menus/{menuId}")
    public ApiResponse<ExecutionViews.MenuEnvelope> detail(@PathVariable("menuId") String menuId) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(new ExecutionViews.MenuEnvelope(
                menuQueryService.byId(familyId, menuId)));
    }

    /** F09：历史菜单（{@code targetDate} 降序 + 分页，每项带派生 {@code menuStatus}）。 */
    @GetMapping("/menus/history")
    public ApiResponse<ExecutionViews.MenuPage> history(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(menuQueryService.history(familyId, normalizePage(page), normalizeSize(size)));
    }

    /**
     * 周视图（2026-12，Meals 落地页 "This week"）→ {@code WeekView}。
     *
     * <p>{@code startDate} 缺省 = 今天；恒返回 7 天 × 3 餐，空槽 {@code menu=null}。
     * {@code voting} 只在该行菜单来源周期处于进行中投票时非空。
     */
    @GetMapping("/menus/week")
    public ApiResponse<ExecutionViews.WeekView> week(
            @RequestParam(name = "startDate", required = false) String startDate) {
        String familyId = CurrentUserContext.requireFamilyId();
        String userId = CurrentUserContext.requireUserId();
        java.time.LocalDate start = null;
        if (startDate != null && !startDate.isBlank()) {
            try {
                start = java.time.LocalDate.parse(startDate.trim());
            } catch (java.time.format.DateTimeParseException ex) {
                throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                        "startDate must be an ISO date (yyyy-MM-dd)");
            }
        }
        return ApiResponse.ok(menuQueryService.week(familyId, start, userId));
    }

    // ==================================================================
    // F08 · 餐食完成 / 取消
    // ==================================================================

    /**
     * 完成餐食 + 扣库存 → {@code {meal, consumptions, inventoryUpdates}}。
     *
     * <ul>
     *   <li>{@code consumptions} 可省略（F-b）→ 按配方推导，<b>不乘 {@code expectedDiners}</b>；</li>
     *   <li>任一食材不足 → {@code 40905}，<b>不做部分扣减</b>；</li>
     *   <li>重复调用只扣一次（{@code OP_MEAL_COMPLETE} + {@code status == PENDING}）；</li>
     *   <li>非 {@code PENDING} → {@code 40931}。</li>
     * </ul>
     */
    @PostMapping("/meals/{id}/complete")
    public ApiResponse<ExecutionViews.CompleteEnvelope> complete(
            @PathVariable("id") String mealId,
            @RequestBody(required = false) ExecutionRequests.Complete request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(mealExecutionService.complete(familyId, mealId, request, idemKey));
    }

    /**
     * 取消餐食 → {@code {meal, inventoryUpdates: []}}。
     *
     * <p>{@code CANCELLED} <b>不扣库存、不产生 {@code MealConsumption}、不开反馈入口</b>
     * （规则「餐食取消」；§16 #11 / §18 #20）。
     *
     * <p>非 {@code PENDING} 抛 {@code 40931}，<b>message 覆盖为 {@code "Meal already finished"}</b>
     * （v1.10.0 F-k）：码值不变，但沿用「already completed」会让「取消一个已取消的餐食」
     * 提示成「已完成」，误导排查。前端仍只看 {@code code}。
     */
    @PostMapping("/meals/{id}/cancel")
    public ApiResponse<ExecutionViews.CancelEnvelope> cancel(@PathVariable("id") String mealId) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(mealExecutionService.cancel(familyId, mealId));
    }

    // ==================================================================
    // F10 · POST /api/tasks/{mealId}/claim（P1）
    // ==================================================================

    /**
     * 认领做饭任务 → {@code {meal}}。认领人 = 调用者本人
     * （{@code familyId}/{@code userId} 均服务端取，请求体无参数）。
     *
     * <p>已认领给他人时再次 claim <b>覆盖</b>为当前调用者（原型 49 屏是抢单语义）。
     */
    @PostMapping("/tasks/{mealId}/claim")
    public ApiResponse<ExecutionViews.ClaimEnvelope> claim(@PathVariable("mealId") String mealId) {
        String familyId = CurrentUserContext.requireFamilyId();
        String userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(mealExecutionService.claim(familyId, userId, mealId));
    }

    // ---------------------------- 辅助 ----------------------------

    private static int normalizePage(int page) {
        return page < 1 ? 1 : page;
    }

    private static int normalizeSize(int size) {
        if (size < 1) {
            return 20;
        }
        return Math.min(size, 200);
    }
}
