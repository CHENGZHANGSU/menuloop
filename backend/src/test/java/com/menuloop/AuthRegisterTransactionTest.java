package com.menuloop;

import com.menuloop.domain.model.UserPreferences;
import com.menuloop.repository.UserPreferencesRepository;
import com.menuloop.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 注册的<b>事务边界</b>回归测试（疑点 2c）。
 *
 * <h3>要守的是什么</h3>
 *
 * {@code registerWithEmail} 里先 {@code userRepository.save(user)}、后
 * {@code preferencesRepository.save(new UserPreferences(...))}。
 * 如果这两步不在同一个事务里，偏好写失败会留下一个<b>半成品账号</b>：
 * 用户行已落库、偏好行没有，于是该邮箱永久无法再注册（撞「已注册」），
 * 而该用户每次读偏好都会走「不存在则创建」的分支。
 *
 * <h3>为什么要单独一个类</h3>
 *
 * 这里要 {@code @SpyBean} 掉 {@code UserPreferencesRepository} 来注入故障。
 * {@code @SpyBean} 会让 Spring 缓存出一个<b>不同的 ApplicationContext</b>
 * （缓存键不同），因此如果把它和其他用例写在同一个类里，
 * 那个类里所有用例都会被迫重建上下文，测试时间凭空翻倍。
 * 拆开之后：主链路的类保持「无 mock」的干净上下文，
 * 本类单独付一次上下文启动成本。
 *
 * <p><b>不写 {@code @Transactional}</b>：本用例要验证的正是「真实提交是否发生」，
 * 在外层事务里跑会看不到落库结果。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthRegisterTransactionTest {

    private static final String PASSWORD = "Passw0rd!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @SpyBean
    private UserPreferencesRepository preferencesRepository;

    @Test
    @DisplayName("偏好记录写失败时，用户行必须一并回滚（不留半成品账号）")
    void preferencesFailureRollsBackUserRow() throws Exception {
        String email = "atomic." + UUID.randomUUID().toString().replace("-", "")
                .substring(0, 12) + "@flowtest.local";

        reset(preferencesRepository);
        doThrow(new IllegalStateException("simulated preference write failure"))
                .when(preferencesRepository).save(any(UserPreferences.class));

        int status;
        try {
            status = mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + email + "\","
                                    + "\"password\":\"" + PASSWORD + "\","
                                    + "\"nickname\":\"Atomic\"}"))
                    .andReturn().getResponse().getStatus();
        } finally {
            // 必须还原，否则同一个上下文里后续用例全都会炸
            reset(preferencesRepository);
        }

        // 非业务异常走 GlobalExceptionHandler 兜底 → 500 / 50001。这不是本用例的重点，
        // 重点在下面那条：用户行不能残留。
        assertThat(status).isEqualTo(500);

        long rowsLeft = userRepository.findAll().stream()
                .filter(u -> email.equalsIgnoreCase(u.getEmail()))
                .count();
        assertThat(rowsLeft)
                .as("偏好写失败却留下用户行 → 半成品账号，且该邮箱永久无法再注册")
                .isZero();
    }

    @Test
    @DisplayName("偏好写入成功时用户行与偏好行必须同时存在（正向对照）")
    void successfulRegisterPersistsBothRows() throws Exception {
        String email = "atomicok." + UUID.randomUUID().toString().replace("-", "")
                .substring(0, 12) + "@flowtest.local";

        reset(preferencesRepository);

        int status = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\","
                                + "\"password\":\"" + PASSWORD + "\","
                                + "\"nickname\":\"Atomic OK\"}"))
                .andReturn().getResponse().getStatus();

        assertThat(status).isEqualTo(200);

        String userId = userRepository.findAll().stream()
                .filter(u -> email.equalsIgnoreCase(u.getEmail()))
                .map(com.menuloop.domain.model.User::getId)
                .findFirst()
                .orElseThrow(() -> new AssertionError("注册成功后必须能查到用户行"));
        assertThat(preferencesRepository.findByMemberId(userId))
                .as("注册必须顺带创建空偏好记录")
                .isPresent();
    }
}
