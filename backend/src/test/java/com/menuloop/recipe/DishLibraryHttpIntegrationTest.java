package com.menuloop.recipe;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.BatchSource;
import com.menuloop.domain.enums.StorageLocation;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Batch;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.IngredientRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Dish library 分区数据测试（2026-12）。
 *
 * <p><b>反假绿</b>：
 * <ul>
 *   <li>本地区：走真实链路（注册 → 建菜 → 建周期 → 投票 → 结算 → 确认 → 完成餐食），
 *       断言 {@code /recipes/history} 只含做过的菜；</li>
 *   <li>在线区：服务通过测试属性指向不可达地址，{@code /recipes/online} 必须降级为
 *       {@code online:false, items:[]}（HTTP 200，绝不 5xx）——降级路径由此<b>确定性</b>验证，
 *       不依赖 CI 是否有外网。</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "menuloop.online-recipes.search-url=http://127.0.0.1:9/v1/{key}/search.php?s={query}",
})
class DishLibraryHttpIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private BatchRepository batchRepository;
    @Autowired private IngredientRepository ingredientRepository;

    @Test
    @DisplayName("本地区：history 只含做过的菜（COMPLETED 餐食）；未烹饪的自建菜不出现")
    void historyContainsOnlyCookedDishes() throws Exception {
        String admin = registerAdminToken("lib");
        String adminId = userId(admin);
        String memberToken = createMemberInFamily(admin);
        String memberId = userId(memberToken);

        // 做过的菜：建菜 → 投票 → 确认 → 完成餐食前先入库（库存不足 40905）。
        String cookedId = createRecipe(admin, "Cooked Dish", "i_egg", "2", "pc");
        seedBatch(adminFamilyId(admin), "i_egg", "10", Unit.PC, 5);
        String cycleId = createCycle(admin, cookedId, java.util.List.of(adminId, memberId));
        postJson("/api/decisions/" + cycleId + "/publish", admin, "{}");
        postJson("/api/decisions/" + cycleId + "/votes", admin,
                "{\"votes\":[{\"recipeId\":\"" + cookedId + "\",\"choice\":\"WANT\"}]}");
        postJson("/api/decisions/" + cycleId + "/votes", memberToken,
                "{\"votes\":[{\"recipeId\":\"" + cookedId + "\",\"choice\":\"WANT\"}]}");
        assertThat(postJson("/api/decisions/" + cycleId + "/settle", admin, "{}").at("/code").asInt()).isZero();
        JsonNode confirmed = postJson("/api/decisions/" + cycleId + "/confirm", admin,
                "{\"recipeIds\":[\"" + cookedId + "\"]}");
        assertThat(confirmed.at("/code").asInt()).as("确认失败：%s", confirmed).isZero();
        String mealId = confirmed.at("/data/menu/meals/0/id").asText();
        assertThat(postJson("/api/meals/" + mealId + "/complete", admin, "{}").at("/code").asInt()).isZero();

        // 没做过的自建菜：只创建，不进任何菜单。
        String plannedOnlyId = createRecipe(admin, "Planned Only Dish", "i_tomato", "1", "pc");

        JsonNode items = getJson("/api/recipes/history", admin).get("data").get("items");
        assertThat(items.isArray()).isTrue();
        // createRecipe 给菜名拼了随机后缀，用 ID 断言更精确。
        assertThat(items).extracting(n -> n.get("id").asText())
                .as("history 只应含做过的菜").contains(cookedId);
        assertThat(items).extracting(n -> n.get("id").asText())
                .as("未烹饪的自建菜不应出现在 history").doesNotContain(plannedOnlyId);
        assertThat(cookedId).isNotBlank();
    }

    @Test
    @DisplayName("在线区：外部源不可达时降级为 online:false + 空列表，HTTP 200")
    void onlineEndpointDegradesGracefully() throws Exception {
        String admin = registerAdminToken("libon");
        JsonNode result = getJson("/api/recipes/online?query=pie", admin);
        assertThat(result.at("/code").asInt())
                .as("在线搜索失败也必须 200：%s", result).isZero();
        assertThat(result.get("data").get("online").asBoolean())
                .as("无外网的测试环境应降级为 online:false").isFalse();
        assertThat(result.get("data").get("items").isArray()).isTrue();
        assertThat(result.get("data").get("items")).isEmpty();

        // 空 query：在线语义下合法，返回空结果（online 值取决于可达性，只断言 items）。
        JsonNode empty = getJson("/api/recipes/online", admin);
        assertThat(empty.at("/code").asInt()).isZero();
        assertThat(empty.get("data").get("items").isArray()).isTrue();
    }

    @Test
    @DisplayName("在线区：未登录 → 40101；数据隔离遵循统一拦截器")
    void onlineEndpointRequiresAuth() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/recipes/online?query=pie")).andReturn();
        JsonNode body = JSON.readTree(result.getResponse().getContentAsString());
        assertThat(body.at("/code").asInt()).isEqualTo(40101);
    }

    // ---------------------------- HTTP 辅助 ----------------------------

    private String registerAdminToken(String prefix) throws Exception {
        String email = prefix + "." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@ltest.local";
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
                + "@ltest.local";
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

    /** 从 /auth/me 读 familyId（注册建家后必有）。 */
    private String adminFamilyId(String token) throws Exception {
        return getJson("/api/auth/me", token).at("/data/user/familyId").asText();
    }

    /** 直接插一条 ACTIVE 批次，跳过采购链路（完成餐食的库存前置）。 */
    private void seedBatch(String familyId, String ingredientId, String qty, Unit unit,
                           int expiryOffsetDays) {
        Batch batch = new Batch(familyId, ingredientId, new BigDecimal(qty), unit,
                LocalDate.now().plusDays(expiryOffsetDays), StorageLocation.FRIDGE,
                BatchSource.MANUAL);
        batch.setState(BatchState.ACTIVE);
        batchRepository.save(batch);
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
                java.time.LocalDate.now().plusDays(1), java.time.OffsetDateTime.now().plusHours(4)));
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

    private JsonNode postJson(String path, String token, String json) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .header("Authorization", "Bearer " + token)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(json))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }
}
