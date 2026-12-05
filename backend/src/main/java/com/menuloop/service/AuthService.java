package com.menuloop.service;

import com.menuloop.common.ApiException;
import com.menuloop.common.EmailNormalizer;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.model.User;
import com.menuloop.dto.UserView;
import com.menuloop.dto.request.LoginRequest;
import com.menuloop.dto.request.RegisterRequest;
import com.menuloop.repository.UserRepository;
import com.menuloop.security.JwtService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.ThreadLocalRandom;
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

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** username：3–32 字符，字母数字下划线（契约 {@code 03} 校验表）。 */
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9_]{3,32}$");

    /** 自动取名撞车后的重试上限（与 {@code deriveUsernameFrom} 内的后缀循环互相独立）。 */
    private static final int USERNAME_CONFLICT_MAX_ATTEMPTS = 8;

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
    private final UserCreateTx userCreateTx;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository,
                       UserCreateTx userCreateTx,
                       PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.userCreateTx = userCreateTx;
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
     *
     * <p><b>刻意不加 {@code @Transactional}</b>：本方法只做校验与一次原子写入。
     * 写入走 {@link UserCreateTx}（{@code REQUIRES_NEW}），这样唯一约束冲突可以
     * 干净地回滚并<b>换名重试</b>——外层事务一旦把 session 标成 rollback-only，
     * 同一事务里就再也无法重试。详见 {@link UserCreateTx} 的类注释。
     */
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

        String passwordHash = passwordEncoder.encode(password);
        try {
            User user = userCreateTx.create(username, passwordHash, nickname, null);
            return new LoginResult(jwtService.issue(user.getId()), toView(user));
        } catch (DataIntegrityViolationException | ConcurrencyFailureException ex) {
            // TOCTOU：existsByUsername 与插入之间被他人抢先。
            // 这里是**显式**用户名，不能悄悄换名（用户以为自己叫 a，实际叫 a_1234），
            // 因此忠于契约返回 40001，而不是 500。
            // 一并拦 ConcurrencyFailureException：并发插入同一唯一键时，
            // H2/PostgreSQL 可能报锁等待失败而不是约束冲突，对外语义相同。
            log.debug("Username conflict on explicit register for '{}'", username);
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Username already exists");
        }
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
     *
     * <p><b>并发安全（v1.5.1 修复）</b>：
     * {@code existsByUsername} 与插入之间天然存在 TOCTOU 窗口。
     * 两个用户同时注册 {@code alice@a.com} / {@code alice@b.com} 都会推导出
     * {@code username=alice}，后到者会撞唯一约束。
     * 修复前该窗口表现为 <b>HTTP 500</b>（契约外的错误）。
     * 现在两层防护：
     * <ol>
     *   <li>{@code existsByUsername} 预检（快路径，通常是唯一的判断）</li>
     *   <li>插入走独立事务 {@link UserCreateTx}，捕获 {@link DataIntegrityViolationException}
     *       后<b>换一个候选名重试</b>，最多 {@value #USERNAME_CONFLICT_MAX_ATTEMPTS} 次</li>
     * </ol>
     * 因为 username 对用户不可见，自动换名对使用者无感；
     * 重试全部失败才返回 {@code 40001}，绝不把 500 抛给注册用户。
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

        // 查重与写入必须用同一个键：库里存的是归一化后的值，
        // 拿原始串去 existsByEmail 会漏掉 a+tag@x.com ↔ a@x.com 这类同一信箱，
        // 于是预检放行、插入时才被 uk_user_email 拦（或更糟：唯一约束也没拦住）。
        String normalizedEmail = EmailNormalizer.normalize(email);

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            // 与登录失败信息不同：注册必须明确告诉用户「这个邮箱已注册」，
            // 否则用户会反复重试。此处不构成账号枚举风险——注册本来就是公开探测面，
            // 且返回的是「已存在」而非密码信息。
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "This email is already registered");
        }

        // 显式传了 username：该名字是用户的意图，不能悄悄改（会与「已存在」的报错自相矛盾）
        String explicitUsername = trimOrNull(req.username());
        if (explicitUsername != null) {
            if (!USERNAME_PATTERN.matcher(explicitUsername).matches()) {
                throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                        "Username must be 3-32 characters, letters, digits or underscore");
            }
            if (userRepository.existsByUsername(explicitUsername)) {
                throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Username already exists");
            }
        }

        if (nickname == null) {
            nickname = localPartOf(email);
        }
        if (nickname.length() > NICKNAME_MAX_LENGTH) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                    "Nickname must be 1-32 characters");
        }

        String passwordHash = passwordEncoder.encode(password);

        if (explicitUsername != null) {
            try {
                User user = userCreateTx.create(explicitUsername, passwordHash, nickname, normalizedEmail);
                return new LoginResult(jwtService.issue(user.getId()), toView(user));
            } catch (DataIntegrityViolationException | ConcurrencyFailureException ex) {
                if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
                    throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                            "This email is already registered");
                }
                log.debug("Username conflict on explicit email register for '{}'", explicitUsername);
                throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Username already exists");
            }
        }

        // 自动取名路径：撞名就换一个候选名重试（用户名对用户不可见，换名无感）
        String candidate = deriveUsernameFrom(email);
        for (int attempt = 0; attempt < USERNAME_CONFLICT_MAX_ATTEMPTS; attempt++) {
            try {
                User user = userCreateTx.create(candidate, passwordHash, nickname, normalizedEmail);
                if (attempt > 0) {
                    log.debug("Registered {} with generated username '{}' after {} conflict(s)",
                            email, candidate, attempt);
                }
                return new LoginResult(jwtService.issue(user.getId()), toView(user));
            } catch (DataIntegrityViolationException | ConcurrencyFailureException ex) {
                // 两种可能：username 撞了，或邮箱被别人抢先注册（并发同邮箱）。
                // 后者要如实报告「已注册」，不能靠换名掩盖掉。
                if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
                    throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                            "This email is already registered");
                }
                log.debug("Auto-generated username '{}' collided, retrying ({}/{})",
                        candidate, attempt + 1, USERNAME_CONFLICT_MAX_ATTEMPTS);
                candidate = randomUsernameSuffix(localPartOf(email));
            }
        }

        // 连续多次撞名：这是数据异常（唯一约束空间被占满或并发极端激烈），
        // 返回可读的业务错误而不是 500。
        log.warn("Failed to allocate a unique username for {} after {} attempts",
                email, USERNAME_CONFLICT_MAX_ATTEMPTS);
        throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                "Username already exists, please try again");
    }

    /**
     * 由邮箱推导一个合法且唯一的 username。
     *
     * <p>{@code mia.park@example.com} → {@code mia_park}（非字母数字下划线一律折成下划线），
     * 不足 3 位补足，超 32 位截断；撞名则追加 4 位随机后缀重试。
     *
     * <p><b>这里的 {@code existsByUsername} 只是快路径，不是并发保证</b>：
     * 真正防止「两个并发注册拿到同名」的是插入时的唯一约束
     * 加 {@link #registerWithEmail} 里的冲突重试。此处做预检是为了让常见情况
     * 一次插入就成功，少一次回滚。
     *
     * <p>后缀用 {@link ThreadLocalRandom} 而不是 {@code Math.random()}：
     * 后者在热点路径上争用同一个 {@code Random} 实例，且种子冲突在这种
     * 「同一毫秒内多个线程取名」的场景里恰恰更容易撞。
     */
    private String deriveUsernameFrom(String email) {
        String base = baseUsernameFrom(email);
        if (!userRepository.existsByUsername(base)) {
            return base;
        }
        for (int i = 0; i < 20; i++) {
            String candidate = randomUsernameSuffix(localPartOf(email));
            if (!userRepository.existsByUsername(candidate)) {
                return candidate;
            }
        }
        // 极端情况下（连续 20 次撞名）退化为完整时间戳，保证注册不因取名失败而失败。
        return base + "_" + System.currentTimeMillis();
    }

    /**
     * 由邮箱本地部分生成合法的 username 基名。
     *
     * <p>非字母数字下划线折成下划线；不足 3 位补足；超 28 位截断
     * （留出 5 位给 {@code _NNNN} 后缀，避免超 32 字符上限）。
     */
    private static String baseUsernameFrom(String email) {
        return usernameBaseFromLocalPart(localPartOf(email));
    }

    /** 见 {@link #baseUsernameFrom}，输入已是本地部分。 */
    private static String usernameBaseFromLocalPart(String local) {
        String base = local.replaceAll("[^A-Za-z0-9_]", "_");
        if (base.length() < 3) {
            base = (base + "___").substring(0, 3);
        }
        if (base.length() > 28) {
            base = base.substring(0, 28);
        }
        return base;
    }

    /**
     * 生成 {@code <base>_<4位随机数字>} 形式的候选用户名。
     *
     * <p>基名先截到 28 位再拼后缀，保证结果不超过 {@code User.username} 的 32 字符上限
     * （否则插入会因长度溢出失败，又是一个 500）。
     */
    private static String randomUsernameSuffix(String localPart) {
        String base = usernameBaseFromLocalPart(localPart);
        String suffix = String.format("%04d", ThreadLocalRandom.current().nextInt(10_000));
        // 28 + 1 + 4 = 33 > 32，拼完再兜底截断一次
        String candidate = base + "_" + suffix;
        return candidate.length() <= 32 ? candidate : candidate.substring(0, 32);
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
        //
        // email 通道必须先归一化：库里存的是 EmailNormalizer 折叠后的值
        // （去 plus 标签、去域名末尾点），用户输入 a+tag@x.com 时若拿原始串去查，
        // 会查不到自己刚注册的账号。username 通道不能归一化，用户名不是邮箱。
        User user = req.viaEmail()
                ? userRepository.findByEmailIgnoreCase(EmailNormalizer.normalize(account))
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
                user.getAvatarUrl(),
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
