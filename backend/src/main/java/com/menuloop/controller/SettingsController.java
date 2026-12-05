package com.menuloop.controller;

import com.menuloop.common.ApiResponse;
import com.menuloop.dto.FamilyView;
import com.menuloop.dto.UserView;
import com.menuloop.dto.request.UpdateAvatarRequest;
import com.menuloop.dto.request.UpdateFamilyNameRequest;
import com.menuloop.dto.request.UpdateUsernameRequest;
import com.menuloop.security.CurrentUserContext;
import com.menuloop.service.SettingsService;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 设置接口（2026-12 用户决策）。
 *
 * <p>改密码不在此控制器：复用 {@code AuthController} 的邮箱验证码流程
 * （{@code /auth/password/send-code} + {@code /auth/password/reset}）。
 * 这里只做 household 改名、username、头像。
 *
 * <p>所有 familyId / userId 来自 token（铁律 3）。
 */
@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final SettingsService settingsService;

    public SettingsController(SettingsService settingsService) {
        this.settingsService = settingsService;
    }

    /** 修改 household 名称（ADMIN only）。 */
    @PutMapping("/family-name")
    public ApiResponse<Map<String, FamilyView>> renameFamily(
            @RequestBody UpdateFamilyNameRequest request) {
        FamilyView family = settingsService.renameFamily(
                CurrentUserContext.requireUserId(),
                CurrentUserContext.requireFamilyId(),
                request.name());
        return ApiResponse.ok(Map.of("family", family));
    }

    /** 修改本人 username。返回更新后的 user，供前端同步 store。 */
    @PutMapping("/username")
    public ApiResponse<Map<String, UserView>> changeUsername(
            @RequestBody UpdateUsernameRequest request) {
        UserView user = settingsService.changeUsername(
                CurrentUserContext.requireUserId(), request.username());
        return ApiResponse.ok(Map.of("user", user));
    }

    /** 更新本人头像（data URL 或 null 清除）。 */
    @PutMapping("/avatar")
    public ApiResponse<Map<String, UserView>> updateAvatar(
            @RequestBody UpdateAvatarRequest request) {
        UserView user = settingsService.updateAvatar(
                CurrentUserContext.requireUserId(), request.avatarUrl());
        return ApiResponse.ok(Map.of("user", user));
    }
}
