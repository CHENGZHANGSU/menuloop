package com.menuloop.controller;

import com.menuloop.common.ApiResponse;
import com.menuloop.dto.UserView;
import com.menuloop.dto.request.LoginRequest;
import com.menuloop.dto.request.RegisterRequest;
import com.menuloop.security.CurrentUserContext;
import com.menuloop.service.AuthService;
import com.menuloop.service.PasswordResetService;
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
    private final PasswordResetService passwordResetService;

    public AuthController(AuthService authService, PasswordResetService passwordResetService) {
        this.authService = authService;
        this.passwordResetService = passwordResetService;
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

    // ---------------- 忘记密码（v1.13.0） ----------------
    // 三个端点全部在 WebConfig 白名单中（未登录场景）。
    // 「统一返回成功」的防枚举语义见 PasswordResetService.sendCode。

    /**
     * 发送验证码（{@code POST /api/auth/password/send-code} → {@code data: null}）。
     *
     * <p>无论邮箱是否存在都返回 200（防枚举）。60 秒内重复请求 → {@code 42901}。
     */
    @PostMapping("/password/send-code")
    public ApiResponse<Void> sendResetCode(@RequestBody PasswordResetService.SendCodeRequest request) {
        passwordResetService.sendCode(request);
        return ApiResponse.ok();
    }

    /**
     * 验证码 + 新密码改密（{@code POST /api/auth/password/reset} → {@code data: null}）。
     *
     * <p>成功后前端跳回登录页。错误码：
     * 码无效/过期 {@code 40009}；新密码与当前密码相同 {@code 40008}；过短 {@code 40003}。
     */
    @PostMapping("/password/reset")
    public ApiResponse<Void> resetPassword(@RequestBody PasswordResetService.ResetRequest request) {
        passwordResetService.reset(request);
        return ApiResponse.ok();
    }
}
