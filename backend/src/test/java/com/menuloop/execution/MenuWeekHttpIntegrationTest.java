package com.menuloop.execution;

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

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 周视图 HTTP 层测试（2026-12，Meals 落地页 "This week"）。
 *
 * <p>反假绿：走真实 HTTP 链路 — 注册 → 建家庭 → 建菜 → 建周期 → 投票 →
 * 结算 → 确认（产生 Menu），再断言 {@code GET /api/menus/week} 的形状与内容。
 * 空槽必须显式 {@code null}，前端据此渲染 "No meal planned"。
 */
@SpringBootTest
@AutoConfigureMockMvc
class MenuWeekHttpIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    @Test
    @DisplayName("周视图：恒 7 天 × 3 餐；已确认菜单出现在对应槽位，空槽 menu=null")
    void weekShapeAndSlots() throws Exception {
        String admin = registerAdminToken("week");
        String memberId = userId(admin);

        // 建菜 → 建周期 → 发布 → 投票 → 结算 → 确认（确认会产生 Menu）。
        String recipeId = createRecipe(admin, "Week Dish", "i_egg", "2", "pc");
        String member2Token = createMemberInFamily(admin);
        String memberId2 = userId(member2Token);
        String cycleId = createCycle(admin, recipeId, java.util.List.of(memberId, memberId2));
        postJson("/api/decisions/" + cycleId + "/publish", admin, "{}");
        postJson("/api/decisions/" + cycleId + "/votes", admin,
                "{\"votes\":[{\"recipeId\":\"" + recipeId + "\",\"choice\":\"WANT\"}]}");
        postJson("/api/decisions/" + cycleId + "/votes", member2Token,
                "{\"votes\":[{\"recipeId\":\"" + recipeId + "\",\"choice\":\"WANT\"}]}");

        JsonNode settled = postJson("/api/decisions/" + cycleId + "/settle", admin, "{}");
        assertThat(settled.at("/code").asInt()).as("结算失败：%s", settled).isZero();
        JsonNode confirmed = postJson("/api/decisions/" + cycleId + "/confirm", admin,
                "{\"recipeIds\":[\"" + recipeId + "\"]}");
        assertThat(confirmed.at("/code").asInt()).as("确认失败：%s", confirmed).isZero();

        String start = LocalDate.now().toString();
        JsonNode week = getJson("/api/menus/week?startDate=" + start, admin).get("data");

        // 恒 7 天
        assertThat(week.at("/startDate").asText()).isEqualTo(start);
        assertThat(week.at("/endDate").asText()).isEqualTo(LocalDate.now().plusDays(6).toString());
        assertThat(week.get("days").size()).as("恒 7 天").isEqualTo(7);

        // 每天 3 行，顺序 BREAKFAST/LUNCH/DINNER
        for (JsonNode day : week.get("days")) {
            assertThat(day.get("meals").size()).as("每天 3 行").isEqualTo(3);
            assertThat(day.get("meals").get(0).get("mealType").asText()).isEqualTo("BREAKFAST");
            assertThat(day.get("meals").get(1).get("mealType").asText()).isEqualTo("LUNCH");
            assertThat(day.get("meals").get(2).get("mealType").asText()).isEqualTo("DINNER");
        }

        // 已确认菜单应出现在明天 DINNER 槽（targetDate=明天, DINNER）。
        {
            JsonNode tomorrow = week.get("days").get(1);
            JsonNode dinner = tomorrow.get("meals").get(2);
            assertThat(dinner.get("menu").isNull()).as("已确认菜单应出现在明天 DINNER 槽").isFalse();
            assertThat(dinner.at("/menu/targetDate").asText()).isEqualTo(LocalDate.now().plusDays(1).toString());
            assertThat(dinner.at("/menu/mealType").asText()).isEqualTo("DINNER");
            // 今天 BREAKFAST 槽应为空
            assertThat(week.get("days").get(0).get("meals").get(0).get("menu").isNull()).isTrue();
        }
    }

    @Test
    @DisplayName("非法 startDate → 40001")
    void invalidStartDateRejected() throws Exception {
        String admin = registerAdminToken("weekbad");
        JsonNode bad = getJsonAny("/api/menus/week?startDate=not-a-date", admin);
        assertThat(bad.at("/code").asInt()).isEqualTo(40001);
    }

    // ---------------------------- HTTP 辅助 ----------------------------

    private String registerAdminToken(String prefix) throws Exception {
        String email = prefix + "." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@wtest.local";
        JsonNode body = postJson("/api/auth/register", null,
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"" + prefix + "\"}");
        assertThat(body.at("/code").asInt()).as("注册失败：%s", body).isZero();
        String token = body.at("/data/token").asText();
        JsonNode family = postJson("/api/families", token, "{\"name\":\"" + prefix + " Family\"}");
        assertThat(family.at("/code").asInt()).as("建家失败：%s", family).isZero();
        return token;
    }

    private String createMemberInFamily(String adminToken) throws Exception {
        String inviteCode = getJson("/api/families/current", adminToken)
                .at("/data/family/inviteCode").asText();
        String email = "member." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@wtest.local";
        JsonNode registered = postJson("/api/auth/register", null,
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"Member\"}");
        assertThat(registered.at("/code").asInt()).isZero();
        String token = registered.at("/data/token").asText();
        assertThat(postJson("/api/families/join", token,
                "{\"inviteCode\":\"" + inviteCode + "\"}").at("/code").asInt()).isZero();
        return token;
    }

    private String userId(String token) throws Exception {
        return getJson("/api/auth/me", token).at("/data/user/id").asText();
    }

    private String createRecipe(String token, String name, String ingredientId,
                                String quantity, String unit) throws Exception {
        JsonNode body = postJson("/api/recipes", token, """
                {"name":"%s","ingredients":[{"ingredientId":"%s","quantity":"%s","unit":"%s"}]}
                """.formatted(name + " " + UUID.randomUUID().toString().substring(0, 6),
                ingredientId, quantity, unit));
        assertThat(body.at("/code").asInt()).as("建菜失败：%s", body).isZero();
        return body.at("/data/recipe/id").asText();
    }

    private String createCycle(String token, String recipeId, java.util.List<String> memberIds)
            throws Exception {
        String members = String.join("\",\"", memberIds);
        JsonNode body = postJson("/api/decisions", token, """
                {"recipeIds":["%s"],"memberIds":["%s"],"targetDate":"%s","mealType":"DINNER",
                 "deadline":"%s"}
                """.formatted(recipeId, members,
                LocalDate.now().plusDays(1), OffsetDateTime.now().plusHours(4)));
        assertThat(body.at("/code").asInt()).as("建周期失败：%s", body).isZero();
        return body.at("/data/cycle/id").asText();
    }

    private JsonNode getJson(String path, String token) throws Exception {
        MvcResult result = mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(result.getResponse().getStatus())
                .as("GET %s 期望 200，实际=%s", path, result.getResponse().getContentAsString())
                .isEqualTo(200);
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode getJsonAny(String path, String token) throws Exception {
        MvcResult result = mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode postJson(String path, String token, String json) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }
}
