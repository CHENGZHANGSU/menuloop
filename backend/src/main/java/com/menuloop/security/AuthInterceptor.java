package com.menuloop.security;

import com.menuloop.common.ApiResponse;
import com.menuloop.common.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.menuloop.domain.model.User;
import com.menuloop.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * 认证拦截器（替代 Spring Security 过滤器链）。
 *
 * <p><b>为什么不用 spring-boot-starter-security</b>（契约 06 §4 + 契约 agent 批准）：
 * 引入过滤器链会与现有 {@code GlobalExceptionHandler} + {@code SpaForwardController}
 * 抢 401/404 处理权，统一响应信封极易被破坏。
 *
 * <p>本拦截器只做三件事：
 * <ol>
 *   <li>解析 {@code Authorization: Bearer <token>}</li>
 *   <li><b>回库查最新的 familyId / role</b>（token 里刻意不放这两项，见 {@link JwtService}）</li>
 *   <li>填充 {@link CurrentUserContext}，请求结束务必清理 ThreadLocal</li>
 * </ol>
 *
 * <p>401 必须走 {@link ApiResponse} 信封（{@code 40101}/{@code 40103}），
 * 不能返回 Spring 默认错误页。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    public AuthInterceptor(JwtService jwtService, UserRepository userRepository,
                           ObjectMapper objectMapper) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        // 预检请求直接放行，否则浏览器 CORS 预检会拿到 401
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String header = request.getHeader("Authorization");
        String token = extractToken(header);
        if (token == null) {
            return reject(response, ErrorCode.AUTHENTICATION_REQUIRED);
        }

        String userId = jwtService.parseUserId(token);
        if (userId == null) {
            // 签名无效 / 格式错误 → 未认证；能解出但过期 → 会话过期
            ErrorCode code = jwtService.isExpired(token)
                    ? ErrorCode.SESSION_EXPIRED
                    : ErrorCode.AUTHENTICATION_REQUIRED;
            return reject(response, code);
        }

        // 每次请求回库取最新授权信息：成员被移除后 token 立刻失效，不存在越权窗口
        Optional<User> userOpt = userRepository.findById(userId);
        if (userOpt.isEmpty()) {
            return reject(response, ErrorCode.AUTHENTICATION_REQUIRED);
        }
        User user = userOpt.get();

        CurrentUserContext.set(new CurrentUser(user.getId(), user.getFamilyId(), user.getRole()));
        request.setAttribute(CurrentUser.class.getName(),
                new CurrentUser(user.getId(), user.getFamilyId(), user.getRole()));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        // 必须清理：线程池复用线程，残留会导致下一个请求带着上一个用户的身份
        CurrentUserContext.clear();
    }

    private String extractToken(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        String trimmed = header.trim();
        if (!trimmed.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return null;
        }
        String token = trimmed.substring(BEARER_PREFIX.length()).trim();
        return token.isEmpty() ? null : token;
    }

    private boolean reject(HttpServletResponse response, ErrorCode code) throws IOException {
        response.setStatus(code.httpStatus());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(
                ApiResponse.error(code.code(), code.message())));
        return false;
    }
}
