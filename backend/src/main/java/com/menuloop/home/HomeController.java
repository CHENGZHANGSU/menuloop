package com.menuloop.home;

import com.menuloop.common.ApiResponse;
import com.menuloop.home.dto.HomeDashboardView;
import com.menuloop.security.CurrentUserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 首页聚合接口（契约 {@code 02} §B · v1.6.0，需求 B01–B04）。
 *
 * <p><b>单端点返回四块数据</b>：当前菜单 / 临期食材 / 家庭待办 / 待投票 + {@code serverTime}。
 * 首页是本项目唯一的高频首屏，拆成四个请求会让弱网下的首屏出现
 * 「菜单已出、临期还在转」的拼接感，也让倒计时可能用了不同批次的服务器时间。
 *
 * <p><b>家庭隔离</b>：{@code familyId} 只从 {@link CurrentUserContext#requireFamilyId()} 取，
 * 不从任何请求参数取（铁律 3）。无家庭 → {@code 40301}；无 token → {@code 40101}
 * （由 {@code AuthInterceptor} 拦截，本路径不在白名单内）。
 */
@RestController
@RequestMapping("/api/home")
public class HomeController {

    private final HomeService homeService;

    public HomeController(HomeService homeService) {
        this.homeService = homeService;
    }

    /**
     * {@code GET /api/home/dashboard}。
     *
     * <p>响应 {@code data} 形如：
     * <pre>
     * {
     *   "currentMenu": { id, cycleId, targetDate, mealType, meals: [...], requiredIngredients: [...] } | null,
     *   "expiringIngredients": [ { batchId, ingredientName, quantity, unit,
     *                              expiryDate, remainingDays, storageStatus } ],
     *   "todo": { "pendingVotes": 1, "pendingPurchases": 3, "pendingFeedbacks": 2 },
     *   "pendingVote": { "decisionId": "c_09", "deadline": "...", "voted": false } | null,
     *   "serverTime": "2026-12-01T18:00:00+08:00"
     * }
     * </pre>
     *
     * <p>所有 {@code familyId} 限定在 {@link CurrentUserContext#requireFamilyId()}，
     * 因此换一个家庭调用看到的是另一份数据（跨家庭隔离由仓储查询条件保证，
     * 而不是靠调用方自觉）。
     */
    @GetMapping("/dashboard")
    public ApiResponse<HomeDashboardView> dashboard() {
        // requireFamilyId() 是家庭隔离的唯一入口；未加入家庭会在这里抛 40301。
        String familyId = CurrentUserContext.requireFamilyId();
        String userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(homeService.dashboard(familyId, userId));
    }
}
