package com.menuloop.controller;

import com.menuloop.common.ApiResponse;
import com.menuloop.dto.UserView;
import com.menuloop.dto.request.LoginRequest;
import com.menuloop.dto.request.RegisterRequest;
import com.menuloop.security.CurrentUserContext;
import com.menuloop.service.AuthService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 认证接口（契约 {@code 02} §A，需求 A01）。
 *
 * <p>白名单接口：{@code /api/auth/register}、{@code /api/auth/login}。
 * {@code /api/auth/me} 与 {@code /api/auth/logout} 需要 token。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    /** 签发 token 的响应体（契约：{@code {token, user}}）。 */
    public record TokenResponse(String token, UserView user) {
    }

    @PostMapping("/register")
    public ApiResponse<TokenResponse> register(@RequestBody RegisterRequest request) {
        AuthService.LoginResult result = authService.register(request);
        return ApiResponse.ok(new TokenResponse(result.token(), result.user()));
    }

    @PostMapping("/login")
    public ApiResponse<TokenResponse> login(@RequestBody LoginRequest request) {
        AuthService.LoginResult result = authService.login(request);
        return ApiResponse.ok(new TokenResponse(result.token(), result.user()));
    }

    /**
     * 当前用户（{@code GET /api/auth/me} → {@code {user: {...}}}）。
     *
     * <p>必须显式输出 {@code familyId}/{@code role} 的 null 值，
     * 前端路由守卫依赖它判断是否跳 /setup（契约 {@code 05} §7）。
     */
    @GetMapping("/me")
    public ApiResponse<Map<String, UserView>> me() {
        UserView user = authService.me(CurrentUserContext.requireUserId());
        return ApiResponse.ok(Map.of("user", user));
    }

    /**
     * 登出（{@code POST /api/auth/logout} → {@code data: null}）。
     *
     * <p>JWT 是无状态的，服务端不维护会话表，因此这里只返回成功。
     * 真正的「登出」由前端清除 token 完成 —— 契约也是这么约定的
     * （{@code 05} §1 拦截器在 401 时 logout）。若将来需要服务端强制失效，
     * 可在 {@code User} 上引入 {@code tokenVersion} 字段。
     */
    @PostMapping("/logout")
    public ApiResponse<Void> logout() {
        return ApiResponse.ok();
    }
}
