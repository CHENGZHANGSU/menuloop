package com.menuloop.service;

import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.common.IdGenerator;
import com.menuloop.domain.enums.Role;
import com.menuloop.domain.model.Family;
import com.menuloop.domain.model.User;
import com.menuloop.domain.model.UserPreferences;
import com.menuloop.dto.FamilyView;
import com.menuloop.dto.PreferencesView;
import com.menuloop.dto.request.UpdatePreferencesRequest;
import com.menuloop.repository.FamilyRepository;
import com.menuloop.repository.UserPreferencesRepository;
import com.menuloop.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 家庭与成员管理服务（需求 A02–A06）。
 *
 * <p>核心规则：
 * <ul>
 *   <li><b>规则「家庭范围」</b>：每个用户首版只加入一个家庭 —— 创建/加入前校验当前无家庭 {@code 40910}</li>
 *   <li><b>规则「家庭权限」</b>：成员管理归 ADMIN，非管理员 {@code 40302}</li>
 *   <li><b>规则「邀请码管理」</b>：重新生成后旧码立即失效</li>
 *   <li><b>数据隔离</b>：所有操作以 token 解析出的 familyId 为准，跨家庭 {@code 40301}（不用 404）</li>
 * </ul>
 */
@Service
public class FamilyService {

    /** 邀请码冲突时的重试上限（6 位 32 进制空间极大，实际不会触发）。 */
    private static final int INVITE_CODE_MAX_ATTEMPTS = 10;

    private static final int FAMILY_NAME_MAX_LENGTH = 64;

    private final FamilyRepository familyRepository;
    private final UserRepository userRepository;
    private final UserPreferencesRepository preferencesRepository;

    public FamilyService(FamilyRepository familyRepository, UserRepository userRepository,
                         UserPreferencesRepository preferencesRepository) {
        this.familyRepository = familyRepository;
        this.userRepository = userRepository;
        this.preferencesRepository = preferencesRepository;
    }

    /** 创建家庭结果：家庭 + 更新后的用户视图。 */
    public record JoinResult(FamilyView family, com.menuloop.dto.UserView user) {
    }

    /**
     * 创建家庭（A02）。
     *
     * <p>创建者自动成为 {@code ADMIN}；生成唯一 6 位邀请码。
     */
    @Transactional
    public FamilyView create(String userId, String name) {
        String trimmed = name == null ? null : name.trim();
        if (trimmed == null || trimmed.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Family name is required");
        }
        if (trimmed.length() > FAMILY_NAME_MAX_LENGTH) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                    "Family name must be at most 64 characters");
        }

        User user = requireUser(userId);
        if (user.hasFamily()) {
            throw new ApiException(ErrorCode.ALREADY_IN_FAMILY);
        }

        Family family = new Family(trimmed, generateUniqueInviteCode(), false);
        family = familyRepository.save(family);

        user.setFamilyId(family.getId());
        user.setRole(Role.ADMIN);
        userRepository.save(user);

        preferencesRepository.findByMemberId(userId)
                .orElseGet(() -> preferencesRepository.save(new UserPreferences(userId)));

        return toView(family);
    }

    /**
     * 通过邀请码加入家庭（A03）。
     *
     * <p>错误码：已在家庭 {@code 40910}；邀请码无效 {@code 40402}。
     *
     * <p><b>大小写不敏感</b>：邀请码生成时是 6 位大写 Crockford Base32
     * （{@code IdGenerator.inviteCode()}），但用户从微信里复制、手打、或让前端
     * 自动小写化之后都会得到小写形式。这里统一 {@code toUpperCase} 归一化，
     * 因此 {@code demo01} 与 {@code DEMO01} 等价（已实测两者都能加入）。
     *
     * <p>用 {@link Locale#ROOT} 而不是默认 locale：土耳其语等 locale 下
     * {@code "i".toUpperCase()} 会得到 {@code "İ"}（带点），
     * 使 {@code demo01} 归一化成查不到的怪值。邀请码字符集里虽然没有 {@code i}
     * （Crockford Base32 刻意去掉了 I/L/O/U），但用户可能输入任意字符，
     * 用 ROOT 是把这条路彻底封死。
     */
    @Transactional
    public JoinResult join(String userId, String inviteCode) {
        String code = normalizeInviteCode(inviteCode);
        if (code == null) {
            throw new ApiException(ErrorCode.INVALID_INVITE_CODE);
        }

        User user = requireUser(userId);
        if (user.hasFamily()) {
            throw new ApiException(ErrorCode.ALREADY_IN_FAMILY);
        }

        Family family = familyRepository.findByInviteCode(code)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_INVITE_CODE));

        user.setFamilyId(family.getId());
        user.setRole(Role.MEMBER);
        user = userRepository.save(user);

        preferencesRepository.findByMemberId(userId)
                .orElseGet(() -> preferencesRepository.save(new UserPreferences(userId)));

        return new JoinResult(toView(family), buildUserView(user));
    }

    /** 家庭成员列表（A04）。所有已登录成员均可查看。 */
    @Transactional(readOnly = true)
    public List<MemberView> members(String familyId) {
        return userRepository.findByFamilyIdOrderByCreatedAtAsc(familyId).stream()
                .map(MemberView::from)
                .collect(Collectors.toList());
    }

    /** 成员视图（契约 {@code 02} §A：id / nickname / role / joinedAt）。 */
    public record MemberView(String id, String nickname, String role,
                             java.time.OffsetDateTime joinedAt) {
        static MemberView from(User user) {
            return new MemberView(user.getId(), user.getNickname(),
                    user.getRole() == null ? null : user.getRole().name(), user.getCreatedAt());
        }
    }

    /**
     * 移除成员（A04，ADMIN only）。
     *
     * <p>契约 v1.1 错误码：
     * <ul>
     *   <li>非管理员 → {@code 40302}</li>
     *   <li>目标用户不属于本家庭 → {@code 40301}（<b>不返回 404</b>，防枚举探测）</li>
     *   <li>管理员移除自己 → {@code 40921}</li>
     *   <li>目标是家庭唯一管理员 → {@code 40920}</li>
     * </ul>
     */
    @Transactional
    public void removeMember(String adminUserId, String targetUserId) {
        User admin = requireUser(adminUserId);
        if (!admin.isAdmin()) {
            throw new ApiException(ErrorCode.ADMIN_ONLY);
        }

        User target = userRepository.findById(targetUserId)
                // 目标不属于本家庭（含根本不存在）一律 40301，不区分，避免枚举探测
                .filter(u -> admin.getFamilyId().equals(u.getFamilyId()))
                .orElseThrow(() -> new ApiException(ErrorCode.FAMILY_ISOLATED));

        if (target.getId().equals(admin.getId())) {
            throw new ApiException(ErrorCode.SELF_REMOVAL);
        }

        boolean targetIsAdmin = target.isAdmin();
        long adminCount = userRepository.countByFamilyIdAndRole(admin.getFamilyId(), Role.ADMIN);
        if (targetIsAdmin && adminCount <= 1) {
            throw new ApiException(ErrorCode.LAST_ADMIN);
        }

        // 移除后该用户恢复为无家庭状态（A04）
        target.setFamilyId(null);
        target.setRole(null);
        userRepository.save(target);
    }

    /**
     * 重新生成邀请码（A04，ADMIN only）。
     *
     * <p>规则「邀请码管理」：<b>旧邀请码立即失效</b> —— 直接覆盖同一行即可。
     */
    @Transactional
    public String refreshInviteCode(String adminUserId, String familyId) {
        User admin = requireUser(adminUserId);
        if (!admin.isAdmin()) {
            throw new ApiException(ErrorCode.ADMIN_ONLY);
        }
        Family family = familyRepository.findById(familyId)
                .orElseThrow(() -> new ApiException(ErrorCode.FAMILY_ISOLATED));

        family.setInviteCode(generateUniqueInviteCode());
        familyRepository.save(family);
        return family.getInviteCode();
    }

    /** 读取本人偏好（A06）。不存在则创建空记录，避免前端处理 404。 */
    @Transactional
    public PreferencesView getPreferences(String userId) {
        UserPreferences prefs = preferencesRepository.findByMemberId(userId)
                .orElseGet(() -> preferencesRepository.save(new UserPreferences(userId)));
        return toView(prefs);
    }

    /**
     * 更新本人偏好（A06）。
     *
     * <p>修改后<b>后续菜单生成立即生效，不追溯已确认菜单</b>。
     * {@code allergies} / {@code longTermAvoids} 是硬性过滤输入（D05 / E04）。
     */
    @Transactional
    public PreferencesView updatePreferences(String userId, UpdatePreferencesRequest req) {
        UserPreferences prefs = preferencesRepository.findByMemberId(userId)
                .orElseGet(() -> new UserPreferences(userId));

        if (req.tasteTags() != null) {
            prefs.setTasteTags(copyOf(req.tasteTags()));
        }
        if (req.favoriteIngredients() != null) {
            prefs.setFavoriteIngredients(copyOf(req.favoriteIngredients()));
        }
        if (req.allergies() != null) {
            prefs.setAllergies(copyOf(req.allergies()));
        }
        if (req.longTermAvoids() != null) {
            prefs.setLongTermAvoids(copyOf(req.longTermAvoids()));
        }

        return toView(preferencesRepository.save(prefs));
    }

    /** 取家庭；调用方已通过 {@code CurrentUserContext} 保证 familyId 来自 token。 */
    @Transactional(readOnly = true)
    public FamilyView current(String familyId) {
        Family family = familyRepository.findById(familyId)
                .orElseThrow(() -> new ApiException(ErrorCode.FAMILY_ISOLATED));
        return toView(family);
    }

    private User requireUser(String userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.AUTHENTICATION_REQUIRED));
    }

    /**
     * 邀请码归一化：去首尾空白、全角空格、转大写。
     *
     * <p>返回 {@code null} 表示「无效到不值得查库」，由调用方直接报 {@code 40402}。
     *
     * <p>除 {@link String#trim()} 之外还剥掉不换行空格（{@code U+00A0}）与
     * 全角空格（{@code U+3000}）：从网页/微信复制邀请码时常常带上这两种，
     * 而 {@code trim()} 只处理 {@code <= U+0020}，会让用户看到「Invalid invite code」
     * 却怎么也看不出哪里多了个字符。
     */
    private static String normalizeInviteCode(String inviteCode) {
        if (inviteCode == null) {
            return null;
        }
        String stripped = inviteCode
                .replace('\u00A0', ' ')
                .replace('\u3000', ' ')
                .trim()
                .toUpperCase(java.util.Locale.ROOT);
        return stripped.isEmpty() ? null : stripped;
    }

    /** 生成不冲突的邀请码。 */
    private String generateUniqueInviteCode() {
        for (int i = 0; i < INVITE_CODE_MAX_ATTEMPTS; i++) {
            String code = IdGenerator.inviteCode();
            if (!familyRepository.existsByInviteCode(code)) {
                return code;
            }
        }
        throw new ApiException(ErrorCode.INVITE_CODE_CONFLICT);
    }

    private static Set<String> copyOf(List<String> values) {
        return values.stream()
                .filter(v -> v != null && !v.isBlank())
                .map(String::trim)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static PreferencesView toView(UserPreferences prefs) {
        return new PreferencesView(
                prefs.getMemberId(),
                prefs.getTasteTags(),
                prefs.getFavoriteIngredients(),
                prefs.getAllergies(),
                prefs.getLongTermAvoids()
        );
    }

    private static FamilyView toView(Family family) {
        return new FamilyView(
                family.getId(),
                family.getName(),
                family.getInviteCode(),
                family.isDemo(),
                family.getCurrentCycleId(),
                family.getCreatedAt()
        );
    }

    private static com.menuloop.dto.UserView buildUserView(User user) {
        return new com.menuloop.dto.UserView(
                user.getId(), user.getUsername(), user.getNickname(), user.getEmail(),
                user.getAvatarUrl(),
                user.getFamilyId(), user.getRole() == null ? null : user.getRole().name(),
                user.getCreatedAt());
    }
}
