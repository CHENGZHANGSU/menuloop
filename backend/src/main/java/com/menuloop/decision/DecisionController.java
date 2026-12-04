package com.menuloop.decision;

import com.menuloop.common.ApiException;
import com.menuloop.common.ApiResponse;
import com.menuloop.common.ErrorCode;
import com.menuloop.decision.dto.DecisionRequests;
import com.menuloop.decision.dto.DecisionViews;
import com.menuloop.security.CurrentUserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 共识决策接口（契约 {@code 02} §E · v1.9.0，需求 E01–E10）。
 *
 * <h3>权限矩阵（<b>顺序敏感</b>）</h3>
 * <ul>
 *   <li>写操作（create / publish / settle / confirm / restart）一律 {@code ADMIN}：
 *       {@link CurrentUserContext#requireAdmin()} 必须<b>先于</b>
 *       {@code requireFamilyId()} 执行 —— 非管理员调用时必须得到 {@code 40302}
 *       （{@code Forbidden: admin only}），而不是先被家庭校验拦成 {@code 40301}。
 *       反过来写会让「普通成员点确认」被提示成「无权访问家庭数据」，误导排查。</li>
 *   <li>投票是<b>所有家庭成员</b>（含 MEMBER）的能力：只调 {@code requireFamilyId()}，
 *       绝不要 {@code requireAdmin()}（否则普通成员永远投不了票，核心流程直接废掉）。</li>
 *   <li>读端点（detail / progress / results）对所有家庭成员开放。</li>
 *   <li>跨家庭一律 {@code 40301}（由服务层的 {@code requireCycle} 保证）。</li>
 * </ul>
 *
 * <p><b>铁律 3</b>：{@code familyId} 只从 {@link CurrentUserContext#requireFamilyId()} 取，
 * 请求体与路径里没有任何 {@code familyId}。
 */
@RestController
@RequestMapping("/api/decisions")
public class DecisionController {

    private final DecisionService decisionService;

    public DecisionController(DecisionService decisionService) {
        this.decisionService = decisionService;
    }

    // ==================================================================
    // 写操作（ADMIN 优先校验）
    // ==================================================================

    /** E01：创建周期 → {@code {cycle}}。已有非终态周期 {@code 40911}；deadline 过期 {@code 40007}。 */
    @PostMapping
    public ApiResponse<DecisionViews.CycleEnvelope> create(
            @RequestBody(required = false) DecisionRequests.Create request) {
        String familyId = requireAdminFamily();
        return ApiResponse.ok(new DecisionViews.CycleEnvelope(
                decisionService.create(familyId, request)));
    }

    /** E02：{@code DRAFT → VOTING} → {@code {cycle}}。 */
    @PostMapping("/{id}/publish")
    public ApiResponse<DecisionViews.CycleEnvelope> publish(@PathVariable("id") String cycleId) {
        String familyId = requireAdminFamily();
        return ApiResponse.ok(new DecisionViews.CycleEnvelope(
                decisionService.publish(familyId, cycleId)));
    }

    /**
     * E08：结算 → {@code {cycle, results}}。
     *
     * <p>门槛不足 {@code 40903}，全被排除/无可推荐 {@code 40904}（<b>顺序不可颠倒</b>）。
     * 已 {@code SETTLED} 时幂等返回当前结果。
     */
    @PostMapping("/{id}/settle")
    public ApiResponse<DecisionViews.SettleEnvelope> settle(@PathVariable("id") String cycleId) {
        String familyId = requireAdminFamily();
        return ApiResponse.ok(decisionService.settle(familyId, cycleId));
    }

    /** E09：确认菜单 → {@code {menu, cycle}}。须 SETTLED，否则 {@code 40904}。 */
    @PostMapping("/{id}/confirm")
    public ApiResponse<DecisionViews.ConfirmEnvelope> confirm(
            @PathVariable("id") String cycleId,
            @RequestBody(required = false) DecisionRequests.Confirm request) {
        String familyId = requireAdminFamily();
        return ApiResponse.ok(decisionService.confirm(familyId, cycleId, request));
    }

    /** E10：重新发起 → {@code {cycle, newCycleId}}。 */
    @PostMapping("/{id}/restart")
    public ApiResponse<DecisionViews.RestartEnvelope> restart(@PathVariable("id") String cycleId) {
        String familyId = requireAdminFamily();
        return ApiResponse.ok(decisionService.restart(familyId, cycleId));
    }

    // ==================================================================
    // 投票（全体家庭成员，非 ADMIN）
    // ==================================================================

    /**
     * E03/E06：提交或修改本人的票 → {@code {progress}}。
     *
     * <p>截止后 {@code 40902}；重复提交 = 更新（upsert，策略 A）。
     */
    @PostMapping("/{id}/votes")
    public ApiResponse<DecisionViews.ProgressEnvelope> vote(
            @PathVariable("id") String cycleId,
            @RequestBody(required = false) DecisionRequests.SubmitVotes request) {
        CurrentUserContext.require();
        String familyId = CurrentUserContext.requireFamilyId();
        String userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(new DecisionViews.ProgressEnvelope(
                decisionService.submitVotes(familyId, cycleId, userId, request)));
    }

    // ==================================================================
    // 读操作（全体家庭成员）
    // ==================================================================

    /**
     * E06：投票进度 → {@code {progress}}。
     *
     * <p>契约上的响应体是<b>扁平</b>的 {@code ProgressView}
     * （{@code memberCount/participantCount/votedMembers/notVoted/deadline/serverTime/myVotes}），
     * 不是 {@code {progress:{...}}} 信封 —— 与 {@code POST /votes} 的
     * {@code {progress:{...}}} 刻意不同，前端两处都按契约取值。
     */
    @GetMapping("/{id}/progress")
    public ApiResponse<DecisionViews.ProgressView> progress(@PathVariable("id") String cycleId) {
        String familyId = CurrentUserContext.requireFamilyId();
        String userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(decisionService.progress(familyId, cycleId, userId));
    }

    /**
     * {@code GET /api/decisions/{id}}：周期元信息 + 候选（含 {@code name/imageUrl/ingredients}）。
     *
     * <p>UI06 渲染投票卡片靠这个端点：{@code /progress} 契约上不带候选数组。
     */
    @GetMapping("/{id}")
    public ApiResponse<DecisionViews.CycleEnvelope> detail(@PathVariable("id") String cycleId) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(new DecisionViews.CycleEnvelope(
                decisionService.detail(familyId, cycleId)));
    }

    /**
     * E07：共识统计 → {@code VoteResult}。
     *
     * <p><b>永不抛 {@code 40904}</b>：全部候选被排除时照常返回 items，
     * 由前端渲染「为什么全被排除」（契约 02 §E v1.5.0 裁定）。
     */
    @GetMapping("/{id}/results")
    public ApiResponse<VoteResult> results(@PathVariable("id") String cycleId) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(decisionService.results(familyId, cycleId));
    }

    // ==================================================================
    // 辅助
    // ==================================================================

    /**
     * 先校验 ADMIN，再取 familyId。
     *
     * <p>顺序不可对调：非管理员调用管理端点必须拿到 {@code 40302}。
     */
    private static String requireAdminFamily() {
        CurrentUserContext.requireAdmin();
        String familyId = CurrentUserContext.requireFamilyId();
        if (familyId == null || familyId.isBlank()) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        return familyId;
    }
}
