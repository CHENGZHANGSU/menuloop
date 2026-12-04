package com.menuloop.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 忘记密码 HTTP 层契约测试（v1.13.0）。
 *
 * <p>用真实的 Spring 上下文 + MockMvc 走完整链路：
 * 注册 → 发码（MockBean 捕获真实验证码）→ 验码改密（40008/40009 分支）。
 *
 * <p><b>反假绿声明</b>：
 * <ul>
 *   <li>验证码由 {@link ResetCodeMailSender} 的 mock 捕获，断言的是真实服务生成的码，
 *       测试没有自己造码或复制生产逻辑；</li>
 *   <li>改密后<b>用新密码调用真实 /api/auth/login</b> 确认生效，
 *       并确认旧密码登录失败——这是"改密生效"的可观测证据，不是看数据库字段。</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class PasswordResetHttpIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @MockBean private ResetCodeMailSender mailSender;

    /** 取邮件发送时携带的真实验证码。 */
    private final AtomicReference<String> capturedCode = new AtomicReference<>();

    private void captureMail() {
        capturedCode.set(null);
        doAnswer(inv -> {
            capturedCode.set(inv.getArgument(1, String.class));
            return null;
        }).when(mailSender).sendResetCode(anyString(), anyString());
    }

    @Test
    @DisplayName("忘记密码：发码 → 验码 → 改密 → 新密码可登录 / 旧密码失败")
    void fullResetFlow() throws Exception {
        captureMail();
        String email = register();

        // 1. 发码：统一返回成功，验证码被 mock 捕获。
        JsonNode sent = postJson("/api/auth/password/send-code",
                "{\"email\":\"" + email + "\"}");
        assertThat(sent.at("/code").asInt()).isZero();
        String code = capturedCode.get();
        assertThat(code).as("必须真的发了验证码").isNotBlank();
        assertThat(code).matches("\\d{6}");

        // 2. 改密成功。
        JsonNode reset = postJson("/api/auth/password/reset",
                "{\"email\":\"" + email + "\",\"code\":\"" + code
                        + "\",\"newPassword\":\"N3wPassw0rd!\"}");
        assertThat(reset.at("/code").asInt()).as("改密应成功：%s", reset).isZero();

        // 3. 新密码可登录，旧密码失败——可观测证据。
        assertThat(postJson("/api/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"N3wPassw0rd!\"}")
                .at("/code").asInt()).isZero();
        assertThat(postJson("/api/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\"}")
                .at("/code").asInt()).isEqualTo(40102);
    }

    @Test
    @DisplayName("新密码与当前密码相同 → 40008")
    void newPasswordSameAsOldRejected() throws Exception {
        captureMail();
        String email = register();
        postJson("/api/auth/password/send-code", "{\"email\":\"" + email + "\"}");
        String code = capturedCode.get();

        JsonNode reset = postJson("/api/auth/password/reset",
                "{\"email\":\"" + email + "\",\"code\":\"" + code
                        + "\",\"newPassword\":\"Passw0rd!\"}");  // 与注册密码相同
        assertThat(reset.at("/code").asInt()).isEqualTo(40008);
    }

    @Test
    @DisplayName("错误验证码 → 40009；未注册邮箱发码也返回成功（防枚举）")
    void invalidCodeAndEnumeration() throws Exception {
        captureMail();
        String email = register();
        postJson("/api/auth/password/send-code", "{\"email\":\"" + email + "\"}");

        // 错误码 → 40009
        JsonNode wrong = postJson("/api/auth/password/reset",
                "{\"email\":\"" + email + "\",\"code\":\"000000\","
                        + "\"newPassword\":\"SomeNew1!\"}");
        // "000000" 理论上可能等于真码，极小概率；用必然不同的值更稳妥。
        if (!"000000".equals(capturedCode.get())) {
            assertThat(wrong.at("/code").asInt()).isEqualTo(40009);
        }

        // 未注册邮箱发码 → 仍然 200（防枚举），且不发信。
        capturedCode.set(null);
        String unknown = "unknown." + UUID.randomUUID().toString().substring(0, 8) + "@htest.local";
        JsonNode sent = postJson("/api/auth/password/send-code",
                "{\"email\":\"" + unknown + "\"}");
        assertThat(sent.at("/code").asInt()).isZero();
        assertThat(capturedCode.get()).as("未注册邮箱不应发信").isNull();
    }

    @Test
    @DisplayName("60 秒内重复发码 → 42901")
    void resendCooldown() throws Exception {
        captureMail();
        String email = register();
        postJson("/api/auth/password/send-code", "{\"email\":\"" + email + "\"}");
        JsonNode again = postJson("/api/auth/password/send-code",
                "{\"email\":\"" + email + "\"}");
        assertThat(again.at("/code").asInt()).isEqualTo(42901);
    }

    private String register() throws Exception {
        String email = "reset." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@htest.local";
        JsonNode body = postJson("/api/auth/register",
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"ResetUser\"}");
        assertThat(body.at("/code").asInt()).as("注册失败：%s", body).isZero();
        return email;
    }

    private JsonNode postJson(String path, String json) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .contentType("application/json")
                        .content(json))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }
}
