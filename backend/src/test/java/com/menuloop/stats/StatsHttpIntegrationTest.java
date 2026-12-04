package com.menuloop.stats;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 模块 H 的 HTTP 层契约测试（{@code 02 §H} · v1.12.0）。
 *
 * <p>验证三个端点在真实 Spring 上下文下能返回正确形状：
 * <ul>
 *   <li>信封 {@code {code,message,data}}；</li>
 *   <li>未登录 → 40101（AuthInterceptor 生效）；</li>
 *   <li>所有 rate 字段是 JSON number（不被全局 BigDecimal 字符串化污染）。</li>
 * </ul>
 *
 * <p><b>反假绿声明</b>：断言读真实 HTTP 响应，不复制生产逻辑。
 */
@SpringBootTest
@AutoConfigureMockMvc
class StatsHttpIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    /**
     * {@code 02 §H}：三个端点返回完整字段，rate 为 JSON number。
     *
     * <p><b>改哪一行会变红</b>：把 {@link com.menuloop.stats.dto.StatsViews} 中
     * 任一 rate 字段的 {@code @JsonSerialize(ScoreSerializer.class)} 去掉，isNumber() 断言红。
     */
    @Test
    @DisplayName("H01-H03：三个端点返回完整形状 + rate 为 JSON number")
    void statsEndpointsHaveFullShape() throws Exception {
        String token = registerFamily();

        JsonNode util = getJson("/api/stats/ingredient-utilization", token);
        assertThat(util.at("/code").asInt()).isZero();
        JsonNode d1 = util.get("data");
        for (String field : new String[]{"periodDays", "totalExpiringBatches",
                "consumedExpiringBatches", "utilizationRate", "byCategory"}) {
            assertThat(d1.has(field)).as("H01 必须含 %s", field).isTrue();
        }
        assertThat(d1.get("utilizationRate").isNumber()).isTrue();
        assertThat(d1.get("periodDays").asInt()).isEqualTo(30);

        JsonNode pref = getJson("/api/stats/recipe-preference", token);
        assertThat(pref.at("/code").asInt()).isZero();
        JsonNode d2 = pref.get("data");
        assertThat(d2.has("topLoved")).isTrue();
        assertThat(d2.has("disputed")).isTrue();

        JsonNode completion = getJson("/api/stats/decision-completion", token);
        assertThat(completion.at("/code").asInt()).isZero();
        JsonNode d3 = completion.get("data");
        for (String field : new String[]{"totalCycles", "confirmedCycles", "restartedCycles",
                "averageParticipationRate", "highConsensusRate"}) {
            assertThat(d3.has(field)).as("H03 必须含 %s", field).isTrue();
        }
        assertThat(d3.get("averageParticipationRate").isNumber()).isTrue();
        assertThat(d3.get("highConsensusRate").isNumber()).isTrue();
    }

    /** 未登录访问统计端点 → 40101。 */
    @Test
    @DisplayName("H：未登录访问 /api/stats/* → 40101")
    void statsRequireAuth() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/stats/decision-completion")).andReturn();
        JsonNode body = JSON.readTree(result.getResponse().getContentAsString());
        assertThat(body.at("/code").asInt()).isEqualTo(40101);
    }

    private String registerFamily() throws Exception {
        String email = "stats." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@htest.local";
        MvcResult reg = mockMvc.perform(post("/api/auth/register")
                        .contentType("application/json")
                        .content("{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"HStats\"}"))
                .andReturn();
        JsonNode body = JSON.readTree(reg.getResponse().getContentAsString());
        assertThat(body.at("/code").asInt()).as("注册失败：%s", body).isZero();
        String token = body.at("/data/token").asText();
        MvcResult fam = mockMvc.perform(post("/api/families")
                        .header("Authorization", "Bearer " + token)
                        .contentType("application/json")
                        .content("{\"name\":\"H Stats Family\"}"))
                .andReturn();
        assertThat(JSON.readTree(fam.getResponse().getContentAsString()).at("/code").asInt()).isZero();
        return token;
    }

    private JsonNode getJson(String path, String token) throws Exception {
        MvcResult result = mockMvc.perform(get(path)
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }
}
