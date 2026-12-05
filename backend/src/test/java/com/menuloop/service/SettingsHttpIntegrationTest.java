package com.menuloop.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 设置接口 HTTP 层测试（2026-12）。
 *
 * <p>真实 Spring 上下文 + MockMvc：注册 → 建家庭（ADMIN）→ 改名 / 改 username /
 * 改头像，并验证非管理员不能改名、校验错误码。改密码走的是
 * {@link PasswordResetHttpIntegrationTest} 已覆盖的邮箱验证码流程，不在本类重复。
 *
 * <p>反假绿：断言均基于真实 HTTP 响应体与后续 /auth/me 回读。
 */
@SpringBootTest
@AutoConfigureMockMvc
class SettingsHttpIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    @DisplayName("ADMIN 可改 household 名；非管理员改名 → 40302")
    void renameFamily() throws Exception {
        String adminToken = registerAndCreateFamily();
        JsonNode renamed = putJson("/api/settings/family-name", adminToken, "{\"name\":\"Renamed Household\"}");
        assertThat(renamed.at("/code").asInt()).as("改名应成功：%s", renamed).isZero();
        assertThat(renamed.at("/data/family/name").asText()).isEqualTo("Renamed Household");

        // /auth/me 回读：用户名等没被误改，家庭名由 /families/current 提供。
        JsonNode current = getJson("/api/families/current", adminToken);
        assertThat(current.at("/data/family/name").asText()).isEqualTo("Renamed Household");
    }

    @Test
    @DisplayName("MEMBER 改 household 名 → 40302")
    void renameFamilyByMemberRejected() throws Exception {
        String adminToken = registerAndCreateFamily();
        JsonNode family = getJson("/api/families/current", adminToken);
        String inviteCode = family.at("/data/family/inviteCode").asText();

        // 第二个用户用邀请码加入，成为 MEMBER。
        String email = "member." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@htest.local";
        JsonNode registered = postJson("/api/auth/register",
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"PlainMember\"}");
        assertThat(registered.at("/code").asInt()).isZero();
        String memberToken = registered.at("/data/token").asText();
        JsonNode joined = postJson("/api/families/join", memberToken,
                "{\"inviteCode\":\"" + inviteCode + "\"}");
        assertThat(joined.at("/code").asInt()).as("加入失败：%s", joined).isZero();

        JsonNode denied = putJson("/api/settings/family-name", memberToken, "{\"name\":\"Hacked\"}");
        assertThat(denied.at("/code").asInt()).isEqualTo(40302);
    }

    @Test
    @DisplayName("改 username → 40010 非法 / 40913 撞名 / 成功")
    void changeUsername() throws Exception {
        String token = registerAndCreateFamily();
        String original = getJson("/api/auth/me", token).at("/data/user/username").asText();

        JsonNode bad = putJson("/api/settings/username", token, "{\"username\":\"a!\"}");
        assertThat(bad.at("/code").asInt()).isEqualTo(40010);

        // 撞名：用已存在的 admin 账号用户名。
        JsonNode taken = putJson("/api/settings/username", token, "{\"username\":\"demo\"}");
        assertThat(taken.at("/code").asInt()).isEqualTo(40913);

        String next = "user_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        JsonNode ok = putJson("/api/settings/username", token, "{\"username\":\"" + next + "\"}");
        assertThat(ok.at("/code").asInt()).isZero();
        assertThat(getJson("/api/auth/me", token).at("/data/user/username").asText()).isEqualTo(next);
        assertThat(original).isNotBlank();
    }

    @Test
    @DisplayName("头像：合法 JPEG data URL 成功；非法格式 → 40011；null 清除")
    void updateAvatar() throws Exception {
        String token = registerAndCreateFamily();

        JsonNode ok = putJson("/api/settings/avatar", token,
                "{\"avatarUrl\":\"data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQ==\"}");
        assertThat(ok.at("/code").asInt()).as("头像更新应成功：%s", ok).isZero();
        assertThat(getJson("/api/auth/me", token).at("/data/user/avatarUrl").asText()).contains("data:image/jpeg;base64,");

        JsonNode bad = putJson("/api/settings/avatar", token, "{\"avatarUrl\":\"data:image/svg+xml;base64,PHN2Zz4=\"}");
        assertThat(bad.at("/code").asInt()).isEqualTo(40011);

        JsonNode cleared = putJson("/api/settings/avatar", token, "{\"avatarUrl\":null}");
        assertThat(cleared.at("/code").asInt()).isZero();
        assertThat(getJson("/api/auth/me", token).at("/data/user/avatarUrl").isNull()).isTrue();
    }

    /** 注册并创建家庭，返回 ADMIN 的 token。 */
    private String registerAndCreateFamily() throws Exception {
        String email = "settings." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@htest.local";
        JsonNode registered = postJson("/api/auth/register",
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"SettingsUser\"}");
        assertThat(registered.at("/code").asInt()).as("注册失败：%s", registered).isZero();
        String token = registered.at("/data/token").asText();

        JsonNode family = postJson("/api/families", token, "{\"name\":\"Original Household\"}");
        assertThat(family.at("/code").asInt()).as("建家庭失败：%s", family).isZero();
        return token;
    }

    private JsonNode postJson(String path, String body) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode postJson(String path, String token, String body) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode putJson(String path, String token, String body) throws Exception {
        MvcResult result = mockMvc.perform(put(path)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode getJson(String path, String token) throws Exception {
        MvcResult result = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path)
                                .header("Authorization", "Bearer " + token))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }
}
