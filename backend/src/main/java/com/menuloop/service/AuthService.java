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

    /**
     * 邮箱格式（v1.5.0 新增）。
     *
     * <p>刻意<b>宽松</b>：`RFC 5322` 的完整正则不可读且常年误伤（比如 {@code +} 别名）。
     * 这里只拦明显不是邮箱的输入，真正的证明是「能不能收到信」——当前阶段不发信，
     * 所以校验只用于挡住把用户名填进邮箱框的情况。
     */
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$");

    private static final int PASSWORD_MIN_LENGTH = 6;
    private static final int NICKNAME_MAX_LENGTH = 32;
    private static final int EMAIL_MAX_LENGTH = 128;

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
        String password = req.password();
        String nickname = trimOrNull(req.nickname());

        if (req.viaEmail()) {
            return registerWithEmail(req, password, nickname);
        }

        String username = trimOrNull(req.username());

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
     * 以邮箱为主标识注册（v1.5.0，对齐原型第 2 屏）。
     *
     * <p>与用户名注册的差异：
     * <ul>
     *   <li>{@code email} 必填、格式校验、全库唯一（忽略大小写）；</li>
     *   <li>{@code username} 改为<b>可选</b>——前端不再采集它。
     *       缺省时由邮箱本地部分生成，因为 {@code User.username} 是 NOT NULL 列且受唯一约束。</li>
     *   <li>{@code nickname}（原型 Display name）仍必填，缺失时退化为邮箱本地部分。</li>
     * </ul>
     *
     * <p><b>为什么要自动生成 username 而不是改表</b>：
     * {@code uk_user_username} 是既有唯一约束，改列属性需要迁移；
     * 而用户名对用户已不可见，只作为内部稳定标识存在。
     * 这样老数据、老接口、老测试全部不受影响。
     */
    private LoginResult registerWithEmail(RegisterRequest req, String password, String nickname) {
        String email = trimOrNull(req.email());
        if (email == null || password == null || password.isEmpty()) {
            throw new ApiException(ErrorCode.CREDENTIALS_REQUIRED);
        }
        if (password.length() < PASSWORD_MIN_LENGTH) {
            throw new ApiException(ErrorCode.WEAK_PASSWORD);
        }
        if (email.length() > EMAIL_MAX_LENGTH || !EMAIL_PATTERN.matcher(email).matches()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                    "Please enter a valid email address");
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            // 与登录失败信息不同：注册必须明确告诉用户「这个邮箱已注册」，
            // 否则用户会反复重试。此处不构成账号枚举风险——注册本来就是公开探测面，
            // 且返回的是「已存在」而非密码信息。
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "This email is already registered");
        }

        String username = trimOrNull(req.username());
        if (username == null) {
            username = deriveUsernameFrom(email);
        } else if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                    "Username must be 3-32 characters, letters, digits or underscore");
        } else if (userRepository.existsByUsername(username)) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Username already exists");
        }

        if (nickname == null) {
            nickname = localPartOf(email);
        }
        if (nickname.length() > NICKNAME_MAX_LENGTH) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                    "Nickname must be 1-32 characters");
        }

        User user = new User(username, passwordEncoder.encode(password), nickname);
        user.setEmail(email);
        user = userRepository.save(user);

        preferencesRepository.save(new UserPreferences(user.getId()));

        return new LoginResult(jwtService.issue(user.getId()), toView(user));
    }

    /**
     * 由邮箱推导一个合法且唯一的 username。
     *
     * <p>{@code mia.park@example.com} → {@code mia_park}（非字母数字下划线一律折成下划线），
     * 不足 3 位补足，超 32 位截断；撞名则追加 4 位随机后缀重试。
     */
    private String deriveUsernameFrom(String email) {
        String base = localPartOf(email).replaceAll("[^A-Za-z0-9_]", "_");
        if (base.length() < 3) {
            base = (base + "___").substring(0, 3);
        }
        if (base.length() > 28) {
            base = base.substring(0, 28);
        }
        if (!userRepository.existsByUsername(base)) {
            return base;
        }
        for (int i = 0; i < 20; i++) {
            String candidate = base + "_" + String.format("%04d", (int) (Math.random() * 10_000));
            if (!userRepository.existsByUsername(candidate)) {
                return candidate;
            }
        }
        // 极端情况下（连续 20 次撞名）退化为完整时间戳，保证注册不因取名失败而失败。
        return base + "_" + System.currentTimeMillis();
    }

    private static String localPartOf(String email) {
        int at = email.indexOf('@');
        return at > 0 ? email.substring(0, at) : email;
    }

    /**
     * 登录（A01）。
     *
     * <p>失败一律 {@code 40102}，不区分账号是否存在（防枚举）。
     */
    @Transactional(readOnly = true)
    public LoginResult login(LoginRequest req) {
        String account = trimOrNull(req.account());
        String password = req.password();

        if (account == null || password == null || password.isEmpty()) {
            throw new ApiException(ErrorCode.CREDENTIALS_REQUIRED);
        }

        // v1.5.0：email 通道按邮箱查（忽略大小写），username 通道保持原行为。
        // 两条路径的失败都归一到 40102，不暴露账号是否存在。
        User user = req.viaEmail()
                ? userRepository.findByEmailIgnoreCase(account)
                        .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CREDENTIALS))
                : userRepository.findByUsername(account)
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
