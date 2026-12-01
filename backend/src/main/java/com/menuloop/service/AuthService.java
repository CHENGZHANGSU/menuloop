package com.menuloop.service;

import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.model.User;
import com.menuloop.domain.model.UserPreferences;
import com.menuloop.dto.UserView;
import com.menuloop.dto.request.LoginRequest;
import com.menuloop.dto.request.RegisterRequest;
import com.menuloop.repository.UserPreferencesRepository;
import com.menuloop.repository.UserRepository;
import com.menuloop.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.regex.Pattern;

/**
 * 认证服务（需求 A01）。
 *
 * <p>关键约束：
 * <ul>
 *   <li>密码 BCrypt 加密存储，<b>绝不回传</b></li>
 *   <li>登录失败统一 {@code 40102 Invalid credentials}，<b>不区分</b>「用户不存在」与「密码错误」，
 *       避免账号枚举</li>
 *   <li>注册成功即签发 token，此时 {@code familyId}/{@code role} 均为 null</li>
 * </ul>
 */
@Service
public class AuthService {

    /** username：3–32 字符，字母数字下划线（契约 {@code 03} 校验表）。 */
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9_]{3,32}$");

    private static final int PASSWORD_MIN_LENGTH = 6;
    private static final int NICKNAME_MAX_LENGTH = 32;

    private final UserRepository userRepository;
    private final UserPreferencesRepository preferencesRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository,
                       UserPreferencesRepository preferencesRepository,
                       PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.preferencesRepository = preferencesRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    /** 登录结果：token + 用户视图。 */
    public record LoginResult(String token, UserView user) {
    }

    /**
     * 注册（A01）。
     *
     * <p>错误码：缺字段 {@code 40002}；密码过短 {@code 40003}；
     * 用户名格式非法 {@code 40001}；用户名已存在 {@code 40001}（契约未单列，复用通用参数错误）。
     */
    @Transactional
    public LoginResult register(RegisterRequest req) {
        String username = trimOrNull(req.username());
        String password = req.password();
        String nickname = trimOrNull(req.nickname());

        if (username == null || password == null || password.isEmpty()) {
            throw new ApiException(ErrorCode.CREDENTIALS_REQUIRED);
        }
        if (password.length() < PASSWORD_MIN_LENGTH) {
            throw new ApiException(ErrorCode.WEAK_PASSWORD);
        }
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                    "Username must be 3-32 characters, letters, digits or underscore");
        }
        if (nickname == null) {
            nickname = username;
        }
        if (nickname.length() > NICKNAME_MAX_LENGTH) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                    "Nickname must be 1-32 characters");
        }
        if (userRepository.existsByUsername(username)) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Username already exists");
        }

        User user = new User(username, passwordEncoder.encode(password), nickname);
        user = userRepository.save(user);

        // 注册即创建空的偏好记录，避免后续「读偏好」需要判空分支
        preferencesRepository.save(new UserPreferences(user.getId()));

        return new LoginResult(jwtService.issue(user.getId()), toView(user));
    }

    /**
     * 登录（A01）。
     *
     * <p>失败一律 {@code 40102}，不区分账号是否存在（防枚举）。
     */
    @Transactional(readOnly = true)
    public LoginResult login(LoginRequest req) {
        String username = trimOrNull(req.username());
        String password = req.password();

        if (username == null || password == null || password.isEmpty()) {
            throw new ApiException(ErrorCode.CREDENTIALS_REQUIRED);
        }

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CREDENTIALS));

        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
        }

        return new LoginResult(jwtService.issue(user.getId()), toView(user));
    }

    /** 当前用户资料（{@code GET /api/auth/me}）。 */
    @Transactional(readOnly = true)
    public UserView me(String userId) {
        return userRepository.findById(userId)
                .map(this::toView)
                // 能过拦截器说明 token 合法，但用户可能已被删除（如演示重置）
                .orElseThrow(() -> new ApiException(ErrorCode.AUTHENTICATION_REQUIRED));
    }

    /** 实体 → 对外视图。{@code passwordHash} 不在此列（安全边界）。 */
    public UserView toView(User user) {
        return new UserView(
                user.getId(),
                user.getUsername(),
                user.getNickname(),
                user.getEmail(),
                user.getFamilyId(),
                user.getRole() == null ? null : user.getRole().name(),
                user.getCreatedAt()
        );
    }

    /** 演示账号登录（A07）：与普通登录同一逻辑，仅用于固定入口。 */
    @Transactional(readOnly = true)
    public LoginResult demoLogin(String demoUsername, String demoPassword) {
        return login(new LoginRequest(demoUsername, demoPassword));
    }

    private static String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
