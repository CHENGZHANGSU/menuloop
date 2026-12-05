package com.menuloop.recommend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.menuloop.service.DemoService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 模块 D 的 HTTP 层契约测试（契约 {@code 02} §D · v1.8.0，{@code 04} §16 #14）。
 *
 * <p>覆盖 8 个端点的真实 HTTP 行为：响应信封、分页、字段形状、40301/40302/40904、
 * AI 降级 42201、D07 手工加入过敏菜必被剔除。
 */
@SpringBootTest
@AutoConfigureMockMvc
class RecommendationHttpIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;

    // ==================================================================
    // D01 · 菜品库
    // ==================================================================

    @Test
    @DisplayName("D01：GET /api/recipes 返回家庭∪预置，字段逐项对齐 01 §2.5")
    void recipesListHasFullShape() throws Exception {
        String token = loginDemoAdmin();
        JsonNode data = getJson("/api/recipes", token).get("data");

        assertThat(data.at("/page").asInt()).isEqualTo(1);
        assertThat(data.at("/size").asInt()).isEqualTo(20);
        assertThat(data.get("items").isArray()).isTrue();
        assertThat(data.get("items")).isNotEmpty();
        for (JsonNode item : data.get("items")) {
            for (String field : List.of("id", "name", "imageUrl", "description", "cookingMinutes", "tags", "ingredients")) {
                assertThat(item.has(field)).as("Recipe 必须含字段 %s", field).isTrue();
            }
            assertThat(item.get("ingredients").isArray()).isTrue();
            for (JsonNode ing : item.get("ingredients")) {
                assertThat(ing.get("quantity").isTextual())
                        .as("quantity 必须是十进制字符串（铁律 6）").isTrue();
                assertThat(ing.has("ingredientId")).isTrue();
                assertThat(ing.has("ingredientName")).isTrue();
                assertThat(ing.has("unit")).isTrue();
            }
        }
    }

    @Test
    @DisplayName("D01：预置菜不可编辑 → 40301；非管理员 POST/PUT → 40302")
    void adminOnlyAndPresetIsImmutable() throws Exception {
        String admin = loginDemoAdmin();
        // 从列表里找一道预置菜（familyId=null → 目前列表里 DemoService 的菜都是预置菜）
        JsonNode items = getJson("/api/recipes", admin).get("data").get("items");
        String presetId = items.get(0).get("id").asText();

        JsonNode put = requestJson(put("/api/recipes/" + presetId), admin,
                "{\"name\":\"Hacked\"}");
        assertThat(put.at("/code").asInt()).as("预置菜禁止编辑 → 40301").isEqualTo(40301);

        // 非管理员：用 demo_member1 登录
        String member = login("mia@menuloop.app", DemoService.DEMO_PASSWORD);
        JsonNode memberPost = postJson("/api/recipes", member, "{\"name\":\"Nope\"}");
        assertThat(memberPost.at("/code").asInt()).as("非管理员 → 40302").isEqualTo(40302);
    }

    @Test
    @DisplayName("D01：ADMIN 创建家庭菜 → 200 + imageUrl/cookingMinutes 持久化")
    void createRecipeWithOptionalFields() throws Exception {
        String token = loginDemoAdmin();
        String name = "Dish " + UUID.randomUUID().toString().substring(0, 6);
        JsonNode created = postJson("/api/recipes", token, """
                {"name":"%s","description":"desc","tags":["MILD"],
                 "imageUrl":"https://example.com/x.png","cookingMinutes":12,
                 "ingredients":[{"ingredientId":"i_egg","quantity":"2","unit":"pc"}]}
                """.formatted(name));
        assertThat(created.at("/code").asInt()).isZero();
        JsonNode recipe = created.get("data").get("recipe");
        assertThat(recipe.get("name").asText()).isEqualTo(name);
        // v2026-12：RecipeView 现在输出 cookingMinutes（周视图菜品卡需要 "25 min"）。
        assertThat(recipe.get("cookingMinutes").asInt()).isEqualTo(12);
        assertThat(recipe.get("ingredients").get(0).get("quantity").asText()).isEqualTo("2");
    }

    @Test
    @DisplayName("D08：GET /api/recipes/history 返回历史菜品（去重、本家庭）")
    void historyReturnsDedupedRecipes() throws Exception {
        String token = loginDemoAdmin();
        JsonNode data = getJson("/api/recipes/history", token).get("data");
        assertThat(data.get("items").isArray()).isTrue();
        // 演示家庭有历史菜单（Broccoli + TomatoEgg 两道 COMPLETED）
        assertThat(data.get("items")).hasSize(2);
        assertThat(data.get("items")).extracting(n -> n.get("name").asText())
                .contains("Broccoli with Pork", "Tomato Egg Stir-fry");
    }

    // ==================================================================
    // D02–D06 · 生成候选
    // ==================================================================

    @Test
    @DisplayName("D02–D06：generate 返回 candidates/generatedAt/usedAi=false，matchScore 是 number 2dp")
    void generateCandidatesShape() throws Exception {
        String token = loginDemoAdmin();
        String target = LocalDate.now().plusDays(1).toString();
        JsonNode body = postJson("/api/recommendations/generate", token, """
                {"targetDate":"%s","mealType":"DINNER",
                 "memberIds":["u_demo","u_mia","u_ken"],"scene":"CLEARANCE"}
                """.formatted(target));
        // memberIds 是演示家庭的真实 ID，先从 /api/families/members 取
        JsonNode members = getJson("/api/families/members", token).get("data").get("items");
        String ids = members.toString();
        // 用真实成员 ID 重发
        StringBuilder arr = new StringBuilder("[");
        for (int i = 0; i < members.size(); i++) {
            if (i > 0) arr.append(',');
            arr.append('"').append(members.get(i).get("id").asText()).append('"');
        }
        arr.append(']');
        body = postJson("/api/recommendations/generate", token, """
                {"targetDate":"%s","mealType":"DINNER","memberIds":%s,"scene":"CLEARANCE"}
                """.formatted(target, arr));

        assertThat(body.at("/code").asInt()).as("生成失败：%s", body).isZero();
        JsonNode data = body.get("data");
        assertThat(data.has("generatedAt")).isTrue();
        assertThat(data.at("/usedAi").asBoolean()).isFalse();
        assertThat(data.get("candidates").isArray()).isTrue();
        assertThat(data.get("candidates")).hasSize(3);

        JsonNode first = data.get("candidates").get(0);
        for (String field : List.of("recipeId", "name", "imageUrl", "matchScore", "reasons",
                "usableIngredients", "missingIngredients", "memoryHints")) {
            assertThat(first.has(field)).as("Candidate 必须含 %s", field).isTrue();
        }
        JsonNode score = first.get("matchScore");
        assertThat(score.isNumber()).as("matchScore 必须是 JSON number").isTrue();
        // 用原始 JSON 字符串断言两位小数（JsonNode.asText() 会归一化掉尾零）
        MvcResult raw = mockMvc.perform(post("/api/recommendations/generate")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"targetDate":"%s","mealType":"DINNER","memberIds":%s,"scene":"CLEARANCE"}
                                """.formatted(target, arr)))
                .andReturn();
        assertThat(raw.getResponse().getContentAsString()).containsPattern("\"matchScore\":\\d+\\.\\d{2}");

        // 含花生的 Kung Pao 不得出现（演示家庭 mia 对花生过敏）
        assertThat(data.get("candidates")).noneSatisfy(c ->
                assertThat(c.get("name").asText()).contains("Kung Pao"));
    }

    @Test
    @DisplayName("excluded.reason 必须用可读食材名，不得退化成原始 ID")
    void excludedReasonUsesReadableIngredientName() throws Exception {
        String token = loginDemoAdmin();
        JsonNode members = getJson("/api/families/members", token).get("data").get("items");
        StringBuilder arr = new StringBuilder("[");
        for (int i = 0; i < members.size(); i++) {
            if (i > 0) arr.append(',');
            arr.append('"').append(members.get(i).get("id").asText()).append('"');
        }
        arr.append(']');

        JsonNode body = postJson("/api/recommendations/generate", token, """
                {"targetDate":"%s","mealType":"DINNER","memberIds":%s,"scene":"NORMAL"}
                """.formatted(LocalDate.now().plusDays(1), arr));
        assertThat(body.at("/code").asInt()).as("生成失败：%s", body).isZero();

        JsonNode excluded = body.at("/data/excluded");
        assertThat(excluded.isArray()).as("excluded 必须是数组").isTrue();
        assertThat(excluded).isNotEmpty();

        for (JsonNode item : excluded) {
            String reason = item.get("reason").asText();
            // 回归点：此前 ingredientNames 只从库存批次构建，过敏食材
            // （Peanut 不在任何批次里）退化成 "Allergy: i_01M90..."，
            // 前端会把它原样展示给用户（契约 01 §2.8 示例是 "Allergy: peanut"）。
            assertThat(reason)
                    .as("excluded.reason 不得含原始 ID：%s", reason)
                    .doesNotMatch(".*i_[0-9A-Z]{20,}.*");
            assertThat(reason).matches("(Allergy|Avoided ingredient|Unsafe ingredient).+");
        }
        // 演示种子：mia 对花生过敏，Kung Pao Chicken 必被硬过滤且理由可读
        assertThat(excluded).anySatisfy(item ->
                assertThat(item.get("reason").asText()).isEqualTo("Allergy: Peanut"));
    }

    @Test
    @DisplayName("未知 scene 降级 NORMAL：generate 仍 200 且返回候选")
    void unknownSceneDoesNotFail() throws Exception {
        String token = loginDemoAdmin();
        JsonNode members = getJson("/api/families/members", token).get("data").get("items");
        StringBuilder arr = new StringBuilder("[");
        for (int i = 0; i < members.size(); i++) {
            if (i > 0) arr.append(',');
            arr.append('"').append(members.get(i).get("id").asText()).append('"');
        }
        arr.append(']');

        JsonNode body = postJson("/api/recommendations/generate", token, """
                {"targetDate":"%s","mealType":"DINNER","memberIds":%s,"scene":"BANANA"}
                """.formatted(LocalDate.now().plusDays(1), arr));
        assertThat(body.at("/code").asInt()).isZero();
        assertThat(body.get("data").get("candidates")).isNotEmpty();
    }

    // ==================================================================
    // D07 · 手工调整
    // ==================================================================

    @Test
    @DisplayName("D07：手工加入含过敏菜必被剔除（excluded 含 Allergy）")
    void manualAdjustExcludesAllergyRecipe() throws Exception {
        String token = loginDemoAdmin();
        // 从菜品库找到 Kung Pao Chicken（含花生）
        JsonNode recipes = getJson("/api/recipes", token).get("data").get("items");
        String peanutId = null;
        for (JsonNode r : recipes) {
            if (r.get("name").asText().contains("Kung Pao")) {
                peanutId = r.get("id").asText();
                break;
            }
        }
        assertThat(peanutId).as("演示菜品库必须含 Kung Pao Chicken").isNotNull();

        JsonNode body = requestJson(put("/api/recommendations/candidates"), token, """
                {"recipeIds":["%s"]}
                """.formatted(peanutId));
        assertThat(body.at("/code").asInt()).as("全被剔除 → 40904").isEqualTo(40904);
    }

    @Test
    @DisplayName("D07：正常菜品调整返回 candidates + excluded")
    void manualAdjustKeepsSafeRecipes() throws Exception {
        String token = loginDemoAdmin();
        JsonNode recipes = getJson("/api/recipes", token).get("data").get("items");
        String safeId = recipes.get(0).get("id").asText(); // Tomato Egg Stir-fry（安全）
        JsonNode body = requestJson(put("/api/recommendations/candidates"), token, """
                {"recipeIds":["%s"]}
                """.formatted(safeId));
        assertThat(body.at("/code").asInt()).isZero();
        assertThat(body.get("data").get("candidates")).hasSize(1);
        assertThat(body.get("data").get("excluded").isArray()).isTrue();
    }

    @Test
    @DisplayName("04 §16 #14：跨家庭 recipeId → 40301")
    void crossFamilyRecipeReturns40301() throws Exception {
        String foreign = registerAdminToken("foreignD");
        // 演示菜品库全是预置菜（familyId=null），对所有家庭可访问，不能用来验证跨家庭。
        // 因此在 foreign 家庭自建一道菜，再用 demo 家庭的 token 去引用它 → 40301。
        String foreignRecipeId = postJson("/api/recipes", foreign, """
                {"name":"Foreign Private Dish","ingredients":[{"ingredientId":"i_egg","quantity":"1","unit":"pc"}]}
                """).at("/data/recipe/id").asText();

        JsonNode body = requestJson(put("/api/recommendations/candidates"), loginDemoAdmin(), """
                {"recipeIds":["%s"]}
                """.formatted(foreignRecipeId));
        assertThat(body.at("/code").asInt()).as("跨家庭 → 40301").isEqualTo(40301);
    }

    // ==================================================================
    // D09 / D10 · AI 降级
    // ==================================================================

    @Test
    @DisplayName("D09/D10：AI 关闭 → 42201（HTTP 422）")
    void aiEndpointsReturn42201() throws Exception {
        String token = loginDemoAdmin();
        for (String path : List.of("/api/ai/recipe-generate", "/api/ai/substitute")) {
            mockMvc.perform(post(path).header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value(42201))
                    .andExpect(jsonPath("$.message").value("AI service unavailable, fallback applied"));
        }
    }

    @Test
    @DisplayName("无 token → 40101（所有 D 端点）")
    void allEndpointsRequireToken() throws Exception {
        mockMvc.perform(get("/api/recipes"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
        mockMvc.perform(get("/api/recipes/history"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
        mockMvc.perform(post("/api/recommendations/generate")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
        mockMvc.perform(put("/api/recommendations/candidates")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    // ==================================================================
    // 辅助
    // ==================================================================

    private String loginDemoAdmin() throws Exception {
        return login(DemoService.DEMO_EMAIL, DemoService.DEMO_PASSWORD);
    }

    private String login(String email, String password) throws Exception {
        JsonNode body = postJson("/api/auth/login", null,
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
        assertThat(body.at("/code").asInt()).as("登录失败：%s", body).isZero();
        return body.at("/data/token").asText();
    }

    private String registerAdminToken(String prefix) throws Exception {
        String email = prefix + "." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@dtest.local";
        JsonNode body = postJson("/api/auth/register", null,
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"" + prefix + "\"}");
        assertThat(body.at("/code").asInt()).isZero();
        String token = body.at("/data/token").asText();
        JsonNode family = postJson("/api/families", token, "{\"name\":\"" + prefix + " Family\"}");
        assertThat(family.at("/code").asInt()).isZero();
        return token;
    }

    private JsonNode getJson(String path, String token) throws Exception {
        MvcResult result = mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(result.getResponse().getStatus())
                .as("GET %s 期望 200，实际=%s", path, result.getResponse().getContentAsString())
                .isEqualTo(200);
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode postJson(String path, String token, String json) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(json);
        if (token != null) request = request.header("Authorization", "Bearer " + token);
        MvcResult result = mockMvc.perform(request).andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode requestJson(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder,
                                 String token, String json) throws Exception {
        MvcResult result = mockMvc.perform(builder.header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }
}
