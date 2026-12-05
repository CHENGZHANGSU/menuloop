package com.menuloop.service;

import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.model.Family;
import com.menuloop.domain.model.User;
import com.menuloop.domain.enums.Role;
import com.menuloop.dto.FamilyView;
import com.menuloop.dto.UserView;
import com.menuloop.repository.FamilyRepository;
import com.menuloop.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.regex.Pattern;

/**
 * 设置页写操作（2026-12，用户决策）。
 *
 * <p>覆盖：household 改名（ADMIN only）、本人 username、本人头像。
 * <b>改密码不在这里</b>：按用户决策，设置页的“更改密码”走与忘记密码完全一致的
 * 邮箱验证码流程（{@code AuthController /auth/password/send-code} +
 * {@code /auth/password/reset}），成功后前端登出跳登录页。这样验证码的
 * TTL/冷却/防枚举/单次消费等规则只有一处实现（共享单点铁律）。
 *
 * <p>所有写操作以 token 解析出的 userId / familyId 为准（铁律 3）。
 */
@Service
public class SettingsService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9_]{3,32}$");

    /** 头像 data URL 上限：前端压缩到 256px / JPEG 后约 10–40KB，200KB 是宽松上限。 */
    private static final int AVATAR_MAX_CHARS = 280_000;

    private static final int FAMILY_NAME_MAX_LENGTH = 64;

    private final FamilyRepository familyRepository;
    private final UserRepository userRepository;
    private final AuthService authService;

    public SettingsService(FamilyRepository familyRepository,
                           UserRepository userRepository,
                           AuthService authService) {
        this.familyRepository = familyRepository;
        this.userRepository = userRepository;
        this.authService = authService;
    }

    /**
     * 修改 household 名称。仅 ADMIN；familyId 必须来自 token。
     *
     * <p>非管理员抛 {@code 40302}（与邀请码重置、移除成员一致）。
     */
    @Transactional
    public FamilyView renameFamily(String userId, String familyId, String rawName) {
        User user = requireUser(userId);
        if (user.getRole() != Role.ADMIN) {
            throw new ApiException(ErrorCode.ADMIN_ONLY);
        }
        String name = rawName == null ? null : rawName.trim();
        if (name == null || name.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Family name is required");
        }
        if (name.length() > FAMILY_NAME_MAX_LENGTH) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                    "Family name must be at most " + FAMILY_NAME_MAX_LENGTH + " characters");
        }
        Family family = familyRepository.findById(familyId)
                .orElseThrow(() -> new ApiException(ErrorCode.FAMILY_ISOLATED));
        family.setName(name);
        return toFamilyView(familyRepository.save(family));
    }

    /**
     * 修改本人 username。JWT 只带 userId（subject），所以改名不影响当前 token。
     *
     * <p>格式非法 {@code 40010}；撞名 {@code 40913}（数据库唯一约束兜底并发）。
     */
    @Transactional
    public UserView changeUsername(String userId, String rawUsername) {
        User user = requireUser(userId);
        String username = rawUsername == null ? null : rawUsername.trim();
        if (username == null || !USERNAME_PATTERN.matcher(username).matches()) {
            throw new ApiException(ErrorCode.INVALID_USERNAME);
        }
        if (username.equals(user.getUsername())) {
            return authService.toView(user);
        }
        if (userRepository.existsByUsername(username)) {
            throw new ApiException(ErrorCode.USERNAME_TAKEN);
        }
        user.setUsername(username);
        return authService.toView(userRepository.save(user));
    }

    /**
     * 更新本人头像。传 null / 空串清除头像。
     *
     * <p>只接受 {@code data:image/jpeg;base64,...} 或 {@code data:image/png;base64,...}，
     * 长度上限 {@link #AVATAR_MAX_CHARS}；拒绝 SVG（脚本风险）与其他任意 data URL。
     */
    @Transactional
    public UserView updateAvatar(String userId, String avatarUrl) {
        User user = requireUser(userId);
        if (avatarUrl == null || avatarUrl.isBlank()) {
            user.setAvatarUrl(null);
            return authService.toView(userRepository.save(user));
        }
        String value = avatarUrl.trim();
        boolean jpeg = value.startsWith("data:image/jpeg;base64,");
        boolean png = value.startsWith("data:image/png;base64,");
        if ((!jpeg && !png) || value.length() > AVATAR_MAX_CHARS) {
            throw new ApiException(ErrorCode.INVALID_AVATAR);
        }
        user.setAvatarUrl(value);
        return authService.toView(userRepository.save(user));
    }

    private User requireUser(String userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.AUTHENTICATION_REQUIRED));
    }

    private static FamilyView toFamilyView(Family family) {
        return new FamilyView(
                family.getId(),
                family.getName(),
                family.getInviteCode(),
                family.isDemo(),
                family.getCurrentCycleId(),
                family.getCreatedAt()
        );
    }
}
