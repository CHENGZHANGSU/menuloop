package com.menuloop.controller;

import com.menuloop.common.ApiResponse;
import com.menuloop.dto.FamilyView;
import com.menuloop.dto.PreferencesView;
import com.menuloop.dto.UserView;
import com.menuloop.dto.request.CreateFamilyRequest;
import com.menuloop.dto.request.JoinFamilyRequest;
import com.menuloop.dto.request.UpdatePreferencesRequest;
import com.menuloop.security.CurrentUserContext;
import com.menuloop.service.FamilyService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 家庭与偏好接口（契约 {@code 02} §A，需求 A02–A06）。
 *
 * <p><b>所有 familyId 均来自 token</b>（{@link CurrentUserContext#requireFamilyId()}），
 * 不接受任何请求参数传入的 familyId —— 铁律 3。
 */
@RestController
@RequestMapping("/api")
public class FamilyController {

    private final FamilyService familyService;

    public FamilyController(FamilyService familyService) {
        this.familyService = familyService;
    }

    /** 创建家庭（A02）。创建者自动成为 ADMIN。 */
    @PostMapping("/families")
    public ApiResponse<Map<String, FamilyView>> create(@RequestBody CreateFamilyRequest request) {
        FamilyView family = familyService.create(CurrentUserContext.requireUserId(), request.name());
        return ApiResponse.ok(Map.of("family", family));
    }

    /** 通过邀请码加入家庭（A03）。已在家庭 {@code 40910}；码无效 {@code 40402}。 */
    @PostMapping("/families/join")
    public ApiResponse<JoinResponse> join(@RequestBody JoinFamilyRequest request) {
        FamilyService.JoinResult result =
                familyService.join(CurrentUserContext.requireUserId(), request.inviteCode());
        return ApiResponse.ok(new JoinResponse(result.family(), result.user()));
    }

    /** 加入结果：{@code {family, user}}。 */
    public record JoinResponse(FamilyView family, UserView user) {
    }

    /** 当前家庭信息。 */
    @GetMapping("/families/current")
    public ApiResponse<Map<String, FamilyView>> current() {
        return ApiResponse.ok(Map.of("family", familyService.current(CurrentUserContext.requireFamilyId())));
    }

    /** 成员列表（A04）。 */
    @GetMapping("/families/members")
    public ApiResponse<Map<String, List<FamilyService.MemberView>>> members() {
        List<FamilyService.MemberView> items =
                familyService.members(CurrentUserContext.requireFamilyId());
        return ApiResponse.ok(Map.of("items", items));
    }

    /**
     * 移除成员（A04，ADMIN only）。
     *
     * <p>契约 v1.1：非管理员 {@code 40302}；唯一管理员 {@code 40920}；自移除 {@code 40921}；
     * 非本家庭成员 {@code 40301}。
     *
     * <p><b>必须写显式路径变量名</b>（{@code ("userId")}）：省略时 Spring MVC 靠反射读
     * 编译期参数名绑定，一旦字节码没有 {@code -parameters} 就会在<b>运行期</b>抛
     * {@code IllegalArgumentException: Name for argument ... not specified}，
     * 表现为「编译通过、启动正常、一调用就 500」。此处不依赖编译配置。
     */
    @DeleteMapping("/families/members/{userId}")
    public ApiResponse<Void> removeMember(@PathVariable("userId") String userId) {
        familyService.removeMember(CurrentUserContext.requireUserId(), userId);
        return ApiResponse.ok();
    }

    /** 重置邀请码（A04，ADMIN only）。旧码立即失效。 */
    @PostMapping("/families/invite-code/refresh")
    public ApiResponse<Map<String, String>> refreshInviteCode() {
        String code = familyService.refreshInviteCode(
                CurrentUserContext.requireUserId(), CurrentUserContext.requireFamilyId());
        return ApiResponse.ok(Map.of("inviteCode", code));
    }

    /** 读取本人饮食偏好（A06）。 */
    @GetMapping("/users/me/preferences")
    public ApiResponse<Map<String, PreferencesView>> getPreferences() {
        PreferencesView prefs = familyService.getPreferences(CurrentUserContext.requireUserId());
        return ApiResponse.ok(Map.of("preferences", prefs));
    }

    /** 更新本人饮食偏好（A06）。修改后立即影响后续推荐。 */
    @PutMapping("/users/me/preferences")
    public ApiResponse<Map<String, PreferencesView>> updatePreferences(
            @RequestBody UpdatePreferencesRequest request) {
        PreferencesView prefs =
                familyService.updatePreferences(CurrentUserContext.requireUserId(), request);
        return ApiResponse.ok(Map.of("preferences", prefs));
    }
}
