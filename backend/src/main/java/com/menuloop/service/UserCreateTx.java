package com.menuloop.service;

import com.menuloop.domain.model.User;
import com.menuloop.domain.model.UserPreferences;
import com.menuloop.repository.UserPreferencesRepository;
import com.menuloop.repository.UserRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 「新建账号」的事务边界封装（A01 注册链路）。
 *
 * <h3>为什么必须独立成 bean</h3>
 *
 * 与 {@link IdempotencyRecordTx} 同一个理由的另一个变体，但动机不同：
 * <ol>
 *   <li><b>重试需要干净的事务</b>：{@code AuthService} 在
 *       「{@code existsByUsername} 检查」与「{@code save}」之间存在 TOCTOU 窗口。
 *       两个用户同时注册 {@code alice@a.com} / {@code alice@b.com} 会推导出同一个
 *       {@code username=alice}，后到者在唯一约束 {@code uk_user_username} 上撞车。
 *       要在撞车后换名<b>重试</b>，失败的插入必须整体回滚——
 *       而在同一个事务里 catch 掉 {@code DataIntegrityViolationException} 之后，
 *       Hibernate 的 session 已被标记 rollback-only，后续操作与最终 commit 都会失败。
 *       因此每次「插入尝试」都必须是自己的事务（{@code REQUIRES_NEW}），
 *       失败就把这一整个事务丢掉，主流程换一个候选名再来一次。</li>
 *   <li><b>用户行与偏好行必须同生共死</b>：它们是同一个「注册成功」的最小原子单元。
 *       两者放进同一个 {@code REQUIRES_NEW} 事务里，偏好写失败时用户行不会残留
 *       （否则会留下一个「有账号但读偏好 404」的半成品，且该邮箱永久无法再次注册）。</li>
 * </ol>
 *
 * <h3>为什么不沿用外层事务 + {@code NESTED}（savepoint）</h3>
 * savepoint 回滚后 Hibernate 不保证 persistence context 回到可用状态，
 * 失败实体可能仍被托管并在下次 flush 时重放同一条 INSERT。
 * {@code REQUIRES_NEW} 的行为是确定的：事务结束即丢弃连接与 session。
 *
 * <p>顺带的好处：注册请求全程只占用一个连接（外层不再开事务），
 * 对 {@code neondb}/{@code prod} profile 那个 {@code maximum-pool-size: 5} 的小池子更友好。
 */
@Component
public class UserCreateTx {

    private final UserRepository userRepository;
    private final UserPreferencesRepository preferencesRepository;

    public UserCreateTx(UserRepository userRepository,
                        UserPreferencesRepository preferencesRepository) {
        this.userRepository = userRepository;
        this.preferencesRepository = preferencesRepository;
    }

    /**
     * 在一个独立事务里创建「用户 + 空偏好记录」。
     *
     * <p>必须 {@code saveAndFlush}：唯一约束冲突要在这里、而不是在调用方
     * 已经返回之后才暴露出来——否则又回到「500 而不是干净的业务错误」。
     *
     * @param email 可为 {@code null}（username 通道的向后兼容路径）
     * @throws org.springframework.dao.DataIntegrityViolationException username 撞唯一约束
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public User create(String username, String passwordHash, String nickname, String email) {
        User user = new User(username, passwordHash, nickname);
        user.setEmail(email);
        user = userRepository.saveAndFlush(user);

        // 注册即创建空的偏好记录，避免后续「读偏好」需要判空分支
        preferencesRepository.save(new UserPreferences(user.getId()));

        return user;
    }
}
