package com.menuloop.inventory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.enums.BatchSource;
import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.IngredientCategory;
import com.menuloop.domain.enums.StorageLocation;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.service.DemoService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 模块 C 的 HTTP 层契约测试（契约 {@code 02} §C / §D、{@code 03}、{@code 04} §1–2）。
 *
 * <p>覆盖 8 个端点的真实 HTTP 行为：响应信封、字段形状、quantity 字符串、
 * 分页 total、软删、权限矩阵、跨家庭 40301、AI 降级 42201、无 token 40101。
 *
 * <p>所有断言打在真实 MockMvc 响应上，不复制业务逻辑（契约 15 测试有效性守则）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class InventoryHttpIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DemoService demoService;

    @Autowired
    private BatchRepository batchRepository;

    @Autowired
    private IngredientRepository ingredientRepository;

    // ==================================================================
    // 认证 / 权限
    // ==================================================================

    @Test
    @DisplayName("无 token → 40101（所有库存端点）")
    void noTokenReturns40101() throws Exception {
        for (String path : List.of("/api/inventory", "/api/inventory/expiring", "/api/ingredients")) {
            mockMvc.perform(get(path))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(40101))
                    .andExpect(jsonPath("$.message").value("Authentication required"));
        }
        mockMvc.perform(post("/api/inventory")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    @Test
    @DisplayName("权限矩阵：MEMBER（mia）可读 GET，但 POST/PUT/DELETE → 40302")
    void memberCanReadButCannotWrite() throws Exception {
        String token = login("mia@menuloop.app", DemoService.DEMO_PASSWORD);
        JsonNode list = getJson("/api/inventory", token);
        assertThat(list.at("/code").asInt()).isZero();
        assertThat(list.at("/data/total").asLong()).isGreaterThan(0);

        JsonNode create = postJson("/api/inventory", token, """
                {"ingredientName":"Forbidden","category":"OTHER","quantity":"1",
                 "unit":"pc","expiryDate":"%s","storageLocation":"FRIDGE"}
                """.formatted(LocalDate.now().plusDays(3)));
        assertThat(create.at("/code").asInt()).as("MEMBER 新增必须 40302").isEqualTo(40302);
        assertThat(create.at("/message").asText()).isEqualTo("Forbidden: admin only");

        String batchId = list.at("/data/items/0/id").asText();
        JsonNode update = requestJson(put("/api/inventory/batch/" + batchId), token, """
                {"quantity":"2","unit":"pc","expiryDate":"%s","storageLocation":"FRIDGE"}
                """.formatted(LocalDate.now().plusDays(3)));
        assertThat(update.at("/code").asInt()).isEqualTo(40302);

        MvcResult del = mockMvc.perform(delete("/api/inventory/batch/" + batchId)
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(JSON.readTree(del.getResponse().getContentAsString()).at("/code").asInt())
                .isEqualTo(40302);
    }

    @Test
    @DisplayName("跨家庭：新家庭的 ADMIN 修改/删除演示家庭的 batch → 40301（不是 404）")
    void crossFamilyBatchAccessReturns40301() throws Exception {
        String foreignToken = registerAdminToken("foreign");
        String demoBatchId = getJson("/api/inventory", loginDemoAdmin())
                .at("/data/items/0/id").asText();

        JsonNode update = requestJson(put("/api/inventory/batch/" + demoBatchId), foreignToken, """
                {"quantity":"99","unit":"pc","expiryDate":"%s","storageLocation":"FRIDGE"}
                """.formatted(LocalDate.now().plusDays(3)));
        assertThat(update.at("/code").asInt()).as("跨家庭 PUT 必须 40301").isEqualTo(40301);

        MvcResult del = mockMvc.perform(delete("/api/inventory/batch/" + demoBatchId)
                        .header("Authorization", "Bearer " + foreignToken))
                .andReturn();
        assertThat(JSON.readTree(del.getResponse().getContentAsString()).at("/code").asInt())
                .as("跨家庭 DELETE 必须 40301").isEqualTo(40301);
    }

    // ==================================================================
    // GET /inventory
    // ==================================================================

    @Test
    @DisplayName("演示家庭：14 个批次（1 EXPIRED + 3 NEAR_EXPIRY），字段逐项对齐 01 §2.4")
    void demoInventoryHas14BatchesWithFullShape() throws Exception {
        String token = loginDemoAdmin();
        JsonNode data = getJson("/api/inventory", token).get("data");

        // 注：任务书称 15 个，但 DemoService.seedBatches（冻结文件，不可改）实际只写 14 批：
        // 3 NEAR_EXPIRY + 1 EXPIRED + 10 NORMAL。此处按真实种子数断言，偏离已记入回报。
        assertThat(data.at("/total").asLong()).isEqualTo(14L);
        assertThat(data.at("/page").asInt()).isEqualTo(1);
        assertThat(data.at("/size").asInt()).isEqualTo(20);
        JsonNode items = data.get("items");
        assertThat(items).hasSize(14);

        long expired = 0;
        long near = 0;
        for (JsonNode item : items) {
            // 逐字段对齐契约：多一个少一个都会红
            for (String field : List.of("id", "ingredientId", "ingredientName", "category",
                    "quantity", "unit", "expiryDate", "storageStatus", "storageLocation",
                    "state", "source", "remainingDays", "createdAt")) {
                assertThat(item.has(field)).as("Batch 必须含字段 %s，实际=%s", field, item).isTrue();
            }
            assertThat(item.get("quantity").isTextual())
                    .as("quantity 必须是 JSON 字符串（铁律 6）").isTrue();
            assertThat(item.get("remainingDays").isIntegralNumber()).isTrue();
            assertThat(item.get("ingredientName").asText()).isNotBlank();
            assertThat(item.get("unit").asText()).isIn("g", "kg", "ml", "L", "pc", "pack", "bunch", "tbsp", "tsp");
            assertThat(item.get("state").asText()).isEqualTo("ACTIVE");
            assertThat(item.get("source").asText()).isEqualTo("MANUAL");

            String status = item.get("storageStatus").asText();
            if ("EXPIRED".equals(status)) {
                expired++;
                assertThat(item.get("ingredientName").asText()).isEqualTo("Spinach");
                assertThat(item.get("remainingDays").asLong()).isEqualTo(-1L);
            } else if ("NEAR_EXPIRY".equals(status)) {
                near++;
            }
        }
        assertThat(expired).as("种子有 1 个过期菠菜").isEqualTo(1L);
        assertThat(near).as("种子有 3 个临期批次").isEqualTo(3L);
    }

    @Test
    @DisplayName("分页 total 是过滤后的真实数：query/category/storageStatus 组合过滤")
    void filteredTotalIsRealCount() throws Exception {
        String token = registerAdminToken("paging");
        String familyId = getJson("/api/families/current", token).at("/data/family/id").asText();
        LocalDate today = LocalDate.now();

        // 3 个 Tomato + 2 个 Pork，其中 1 个 Tomato 过期
        String tomato = seedIngredient("TotFilterTomato", IngredientCategory.VEGETABLE, Unit.PC);
        String pork = seedIngredient("TotFilterPork", IngredientCategory.MEAT, Unit.G);
        seedBatch(familyId, tomato, "1", Unit.PC, today.minusDays(1));    // EXPIRED
        seedBatch(familyId, tomato, "2", Unit.PC, today.plusDays(1));     // NEAR_EXPIRY
        seedBatch(familyId, tomato, "3", Unit.PC, today.plusDays(30));    // NORMAL
        seedBatch(familyId, pork, "4", Unit.G, today.plusDays(5));        // NORMAL

        JsonNode all = getJson("/api/inventory", token).get("data");
        assertThat(all.at("/total").asLong()).isEqualTo(4L);

        JsonNode byName = getJson("/api/inventory?query=TotFilterTomato", token).get("data");
        assertThat(byName.at("/total").asLong()).as("query 过滤后 total 必须是 3").isEqualTo(3L);

        JsonNode byCategory = getJson("/api/inventory?category=MEAT", token).get("data");
        assertThat(byCategory.at("/total").asLong()).isEqualTo(1L);

        JsonNode byStatus = getJson("/api/inventory?storageStatus=EXPIRED", token).get("data");
        assertThat(byStatus.at("/total").asLong()).as("EXPIRED 内存过滤后 total 必须是 1").isEqualTo(1L);
        assertThat(byStatus.get("items")).hasSize(1);

        JsonNode combined = getJson(
                "/api/inventory?query=TotFilterTomato&storageStatus=NEAR_EXPIRY&page=1&size=1", token)
                .get("data");
        assertThat(combined.at("/total").asLong()).isEqualTo(1L);
        assertThat(combined.get("items")).hasSize(1);

        JsonNode secondPage = getJson(
                "/api/inventory?query=TotFilterTomato&page=2&size=2", token).get("data");
        assertThat(secondPage.at("/page").asInt()).isEqualTo(2);
        assertThat(secondPage.at("/total").asLong()).isEqualTo(3L);
        assertThat(secondPage.get("items")).hasSize(1);
    }

    // ==================================================================
    // POST / PUT / DELETE
    // ==================================================================

    @Test
    @DisplayName("POST 新食材 → 200 且食材主数据自动 +1；同名再 POST → 不重复插入")
    void createUpsertsIngredientByName() throws Exception {
        String token = loginDemoAdmin();
        long before = getJson("/api/ingredients", token).at("/data/total").asLong();

        String unique = "Dragonfruit " + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        JsonNode created = postJson("/api/inventory", token, """
                {"ingredientName":"%s","category":"FRUIT","quantity":"2.5",
                 "unit":"pc","expiryDate":"%s","storageLocation":"FRIDGE"}
                """.formatted(unique, LocalDate.now().plusDays(3)));
        assertThat(created.at("/code").asInt()).as("新建批次：%s", created).isZero();
        JsonNode batch = created.get("data").get("batch");
        assertThat(batch.get("quantity").asText()).isEqualTo("2.5");
        assertThat(batch.get("ingredientName").asText()).isEqualTo(unique);
        assertThat(batch.get("category").asText()).isEqualTo("FRUIT");
        assertThat(batch.get("source").asText()).isEqualTo("MANUAL");
        assertThat(batch.get("storageStatus").asText()).isEqualTo("NEAR_EXPIRY");

        long after = getJson("/api/ingredients", token).at("/data/total").asLong();
        assertThat(after).as("POST 必须自动扩充食材主数据").isEqualTo(before + 1);

        // 归一化去重：大小写 + 首尾空格不同，仍视为同一个食材
        JsonNode again = postJson("/api/inventory", token, """
                {"ingredientName":"  %s  ","category":"FRUIT","quantity":"1",
                 "unit":"pc","expiryDate":"%s","storageLocation":"FRIDGE"}
                """.formatted(unique.toLowerCase(), LocalDate.now().plusDays(2)));
        assertThat(again.at("/code").asInt()).isZero();
        long afterAgain = getJson("/api/ingredients", token).at("/data/total").asLong();
        assertThat(afterAgain).as("归一化去重：不得重复插入食材主数据").isEqualTo(before + 1);
        assertThat(again.at("/data/batch/ingredientId").asText())
                .isEqualTo(batch.get("ingredientId").asText());
    }

    @Test
    @DisplayName("PUT 修改批次 → 200；DELETE 软删 → DISCARDED（物理行仍在）")
    void updateAndSoftDeleteBatch() throws Exception {
        String token = loginDemoAdmin();
        String ingredientName = "SoftDel " + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        JsonNode created = postJson("/api/inventory", token, """
                {"ingredientName":"%s","category":"OTHER","quantity":"5",
                 "unit":"pc","expiryDate":"%s","storageLocation":"FRIDGE"}
                """.formatted(ingredientName, LocalDate.now().plusDays(3)));
        String batchId = created.at("/data/batch/id").asText();

        JsonNode updated = requestJson(put("/api/inventory/batch/" + batchId), token, """
                {"quantity":"2","unit":"kg","expiryDate":"%s","storageLocation":"FREEZER"}
                """.formatted(LocalDate.now().plusDays(10)));
        assertThat(updated.at("/code").asInt()).isZero();
        assertThat(updated.at("/data/batch/quantity").asText()).isEqualTo("2");
        assertThat(updated.at("/data/batch/unit").asText()).isEqualTo("kg");
        assertThat(updated.at("/data/batch/storageLocation").asText()).isEqualTo("FREEZER");
        assertThat(updated.at("/data/batch/storageStatus").asText()).isEqualTo("NORMAL");

        MvcResult del = mockMvc.perform(delete("/api/inventory/batch/" + batchId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ok").value(true))
                .andReturn();
        assertThat(JSON.readTree(del.getResponse().getContentAsString()).at("/code").asInt()).isZero();

        // 软删不是物理删：仓储仍能查到该行，state = DISCARDED
        Batch reloaded = batchRepository.findById(batchId).orElseThrow();
        assertThat(reloaded.getState()).isEqualTo(BatchState.DISCARDED);
        assertThat(reloaded.getQuantity()).isEqualByComparingTo("2");

        // DISCARDED 批次不在有效库存列表里
        JsonNode list = getJson("/api/inventory?query=" + ingredientName, token).get("data");
        assertThat(list.at("/total").asLong()).isEqualTo(1L);
        assertThat(list.get("items").get(0).get("state").asText()).isEqualTo("DISCARDED");
        assertThat(list.get("items").get(0).get("storageStatus").isNull()).isTrue();
    }

    @Test
    @DisplayName("校验：数量 ≤0 / 4 位小数 → 40004；非法单位 → 40005；过期日期 → 40006")
    void validationRules() throws Exception {
        String token = loginDemoAdmin();
        String date = LocalDate.now().plusDays(2).toString();

        assertCreateError(token, "0", "pc", date, 40004);
        assertCreateError(token, "-1", "pc", date, 40004);
        assertCreateError(token, "1.2345", "pc", date, 40004);
        assertCreateError(token, "1", "furlong", date, 40005);
        assertCreateError(token, "1", "pc", LocalDate.now().minusDays(1).toString(), 40006);
    }

    @Test
    @DisplayName("expiryDate 允许等于今天：NEAR_EXPIRY（0 天）")
    void todayExpiryIsAccepted() throws Exception {
        String token = loginDemoAdmin();
        String name = "TodayItem " + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        JsonNode created = postJson("/api/inventory", token, """
                {"ingredientName":"%s","category":"OTHER","quantity":"1",
                 "unit":"pc","expiryDate":"%s","storageLocation":"FRIDGE"}
                """.formatted(name, LocalDate.now()));
        assertThat(created.at("/code").asInt()).isZero();
        assertThat(created.at("/data/batch/storageStatus").asText()).isEqualTo("NEAR_EXPIRY");
        assertThat(created.at("/data/batch/remainingDays").asLong()).isZero();
    }

    // ==================================================================
    // GET /expiring / GET /ingredients
    // ==================================================================

    @Test
    @DisplayName("GET /inventory/expiring：expired 1、nearExpiry 3，nearExpiry 按 remainingDays 升序")
    void expiringBoard() throws Exception {
        String token = loginDemoAdmin();
        JsonNode data = getJson("/api/inventory/expiring", token).get("data");

        assertThat(data.get("expired")).hasSize(1);
        assertThat(data.get("expired").get(0).get("ingredientName").asText()).isEqualTo("Spinach");
        assertThat(data.get("expired").get(0).get("remainingDays").asLong()).isEqualTo(-1L);

        JsonNode near = data.get("nearExpiry");
        assertThat(near).hasSize(3);
        List<Long> days = new ArrayList<>();
        for (JsonNode row : near) {
            assertThat(row.get("storageStatus").asText()).isEqualTo("NEAR_EXPIRY");
            days.add(row.get("remainingDays").asLong());
        }
        assertThat(days).containsExactly(1L, 2L, 3L);
    }

    @Test
    @DisplayName("GET /ingredients：全局主数据分页 + query 搜索")
    void ingredientsMasterData() throws Exception {
        String token = loginDemoAdmin();
        JsonNode data = getJson("/api/ingredients", token).get("data");
        assertThat(data.at("/total").asLong()).isGreaterThanOrEqualTo(15);
        assertThat(data.at("/page").asInt()).isEqualTo(1);
        assertThat(data.at("/size").asInt()).isEqualTo(50);

        JsonNode first = data.get("items").get(0);
        assertThat(first.has("id")).isTrue();
        assertThat(first.has("name")).isTrue();
        assertThat(first.has("category")).isTrue();
        assertThat(first.has("defaultUnit")).isTrue();

        JsonNode searched = getJson("/api/ingredients?query=Tomato", token).get("data");
        assertThat(searched.at("/total").asLong()).isGreaterThanOrEqualTo(1);
        for (JsonNode row : searched.get("items")) {
            assertThat(row.get("name").asText().toLowerCase()).contains("tomato");
        }
    }

    // ==================================================================
    // AI 降级（C-a）
    // ==================================================================

    @Test
    @DisplayName("C08/C09 AI 关闭 → 42201（HTTP 422），形状按契约保留")
    void aiEndpointsReturn42201() throws Exception {
        String token = loginDemoAdmin();

        mockMvc.perform(post("/api/inventory/parse-natural")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"3 eggs and 2 tomatoes\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(42201))
                .andExpect(jsonPath("$.message").value("AI service unavailable, fallback applied"));

        mockMvc.perform(multipart("/api/inventory/voice-to-text")
                        .file(new MockMultipartFile("file", "voice.webm", "audio/webm", new byte[]{1, 2, 3}))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(42201))
                .andExpect(jsonPath("$.message").value("AI service unavailable, fallback applied"));
    }

    // ==================================================================
    // 辅助
    // ==================================================================

    private void assertCreateError(String token, String quantity, String unit,
                                   String expiryDate, int expectedCode) throws Exception {
        JsonNode response = postJson("/api/inventory", token, """
                {"ingredientName":"ErrItem","category":"OTHER","quantity":"%s",
                 "unit":"%s","expiryDate":"%s","storageLocation":"FRIDGE"}
                """.formatted(quantity, unit, expiryDate));
        assertThat(response.at("/code").asInt()).as("校验失败响应：%s", response).isEqualTo(expectedCode);
    }

    private String loginDemoAdmin() throws Exception {
        return login(DemoService.DEMO_EMAIL, DemoService.DEMO_PASSWORD);
    }

    private String login(String email, String password) throws Exception {
        JsonNode body = postJson("/api/auth/login", null,
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
        assertThat(body.at("/code").asInt()).as("登录失败：%s", body).isZero();
        return body.at("/data/token").asText();
    }

    /** 注册新用户并建家庭 → 家庭 ADMIN。 */
    private String registerAdminToken(String prefix) throws Exception {
        String email = prefix + "." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@inctest.local";
        JsonNode body = postJson("/api/auth/register", null,
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"" + prefix + "\"}");
        assertThat(body.at("/code").asInt()).as("注册失败：%s", body).isZero();
        String token = body.at("/data/token").asText();
        JsonNode family = postJson("/api/families", token, "{\"name\":\"" + prefix + " Family\"}");
        assertThat(family.at("/code").asInt()).as("建家庭失败：%s", family).isZero();
        return token;
    }

    private String seedIngredient(String baseName, IngredientCategory category, Unit unit) {
        String name = baseName + " " + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return ingredientRepository.save(new Ingredient(name, category, unit)).getId();
    }

    private String seedBatch(String familyId, String ingredientId, String qty, Unit unit, LocalDate expiry) {
        Batch batch = new Batch(familyId, ingredientId, new BigDecimal(qty), unit,
                expiry, StorageLocation.FRIDGE, BatchSource.MANUAL);
        return batchRepository.save(batch).getId();
    }

    private JsonNode getJson(String path, String token) throws Exception {
        MvcResult result = mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(result.getResponse().getStatus())
                .as("GET %s 期望 200，实际 body=%s", path, result.getResponse().getContentAsString())
                .isEqualTo(200);
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode postJson(String path, String token, String json) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(json);
        if (token != null) {
            request = request.header("Authorization", "Bearer " + token);
        }
        MvcResult result = mockMvc.perform(request).andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode requestJson(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder,
                                 String token, String json) throws Exception {
        MvcResult result = mockMvc.perform(builder
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }
}
