package com.menuloop.home;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.menuloop.domain.enums.BatchSource;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /api/home/dashboard} 端到端契约测试（契约 {@code 02} §B · v1.6.0，需求 B01–B04）。
 *
 * <h3>为什么必须是 MockMvc 集成测试</h3>
 *
 * 本接口的每一条验收点都在<b>跨层边界</b>上，单测覆盖不到：
 * <ul>
 *   <li>{@code 40301} / {@code 40101} 是「HTTP 状态 + 业务 code + 英文 message」三元组，
 *       只有走完整拦截器链才能验；</li>
 *   <li>{@code quantity} 必须是 <b>JSON 字符串</b>（铁律 5），这由全局
 *       {@code JacksonConfig} 决定，服务层单测看不到序列化结果；</li>
 *   <li>{@code serverTime} 必须是可解析的 ISO-8601 带偏移量字符串（B-b）；</li>
 *   <li>跨家庭隔离要靠 {@code AuthInterceptor} 回库取 {@code familyId} 才成立。</li>
 * </ul>
 *
 * <h3>断言与「改哪一行会变红」的对应</h3>
 *
 * 每条断言上方都写明它守的是哪一处实现，避免落进
 * {@code 15-测试有效性守则} 所说的「假绿色」。
 * 所有日期判定都调真实的 {@code ExpiryCalculator}，测试内<b>不复制</b>任何业务公式。
 */
@SpringBootTest
@AutoConfigureMockMvc
class HomeDashboardIntegrationTest {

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
    // 1. 认证：无 token → 40101（不是 403，也不是 500）
    // ==================================================================

    @Test
    @DisplayName("无 token → 40101 Authentication required（本路径不在白名单内）")
    void dashboardRequiresToken() throws Exception {
        mockMvc.perform(get("/api/home/dashboard"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101))
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    // ==================================================================
    // 2. 无家庭 → 40301
    // ==================================================================

    @Test
    @DisplayName("已登录但未加入家庭 → 40301 Forbidden: family data isolated")
    void dashboardWithoutFamilyIsForbidden() throws Exception {
        String token = registerAndGetToken("nofamily");

        mockMvc.perform(get("/api/home/dashboard")
                        .header("Authorization", "Bearer " + token))
                // 若把 requireFamilyId() 换成 require()，这里会变成 200 + 空数据，断言立刻红
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301))
                .andExpect(jsonPath("$.message").value("Forbidden: family data isolated"));
    }

    // ==================================================================
    // 3. 演示家庭：真实种子数据的完整断言
    // ==================================================================

    @Test
    @DisplayName("演示家庭：currentMenu 非空且为 §F 的 menu 形状（B-a）")
    void demoDashboardExposesCurrentMenuInMenuShape() throws Exception {
        JsonNode data = demoDashboard();

        JsonNode menu = data.get("currentMenu");
        assertThat(menu).as("种子数据有历史菜单，首页必须能读到（B01）").isNotNull();
        assertThat(menu.isObject())
                .as("B01：演示家庭有已确认菜单，不能输出 null；实际=%s", menu)
                .isTrue();

        // B-a：字段名必须是 §F 的 id/targetDate/meals[].recipeName，
        // 而不是旧示例的 menuId/date/recipes[].name。
        // 若有人改回旧形状，这一组断言会同时红。
        assertThat(menu.has("id")).as("B-a：用 id 而不是 menuId").isTrue();
        assertThat(menu.has("targetDate")).as("B-a：用 targetDate 而不是 date").isTrue();
        assertThat(menu.has("menuId")).as("旧形状的 menuId 不得残留").isFalse();
        assertThat(menu.has("date")).as("旧形状的 date 不得残留").isFalse();
        assertThat(menu.has("recipes")).as("旧形状的 recipes 不得残留").isFalse();

        assertThat(menu.get("id").asText()).startsWith("mn_");
        assertThat(menu.get("mealType").asText()).isEqualTo("DINNER");
        assertThat(menu.get("targetDate").asText()).matches("\\d{4}-\\d{2}-\\d{2}");

        JsonNode meals = menu.get("meals");
        assertThat(meals.isArray()).isTrue();
        assertThat(meals).as("种子菜单含 2 道菜的餐食").hasSize(2);
        for (JsonNode meal : meals) {
            assertThat(meal.get("id").asText()).startsWith("m_");
            assertThat(meal.has("recipeId")).isTrue();
            // 若把批量查名字的 Map 用错（key 对不上），recipeName 会变 null
            assertThat(meal.get("recipeName").asText())
                    .as("菜品名必须由 findAllById 批量查出（禁止 N+1，契约 14 §8.1 #18）")
                    .isNotBlank();
            assertThat(meal.get("status").asText()).isEqualTo("COMPLETED");
            assertThat(meal.get("expectedDiners").asInt()).isEqualTo(3);
        }

        JsonNode required = menu.get("requiredIngredients");
        assertThat(required.isArray()).isTrue();
        assertThat(required).as("两道菜共 5 种配方项，互不重复 → 5 行").hasSize(5);
        for (JsonNode row : required) {
            assertThat(row.get("ingredientId").asText()).startsWith("i_");
            // 铁律 5：quantity 必须是 JSON 字符串，不是 number。
            // 若有人给数量字段加了 ScoreSerializer 或全局改回 number，这里会红。
            assertThat(row.get("quantity").isTextual())
                    .as("quantity 必须是十进制字符串（铁律 5），实际类型=%s", row.get("quantity"))
                    .isTrue();
            // unit 必须是 wire 形式（pc/g/ml/L），不是枚举名 PC/G
            assertThat(row.get("unit").asText()).isIn("g", "kg", "ml", "L", "pc", "pack", "bunch", "tbsp", "tsp");
        }
    }

    @Test
    @DisplayName("演示家庭：EXPIRED 的 Baby Spinach 排最前且 remainingDays = -1（B-c，负数不截断）")
    void demoDashboardListsExpiredBatchFirstWithNegativeRemainingDays() throws Exception {
        JsonNode expiring = demoDashboard().get("expiringIngredients");

        assertThat(expiring.isArray()).isTrue();
        assertThat(expiring).as("种子数据有 4 个临期/过期批次").hasSize(4);

        JsonNode first = expiring.get(0);
        // 若排序改成按 remainingDays 升序（不分组），或把 EXPIRED 过滤掉，这条立刻红
        assertThat(first.get("storageStatus").asText())
                .as("B-c：EXPIRED 必须排在 NEAR_EXPIRY 之前")
                .isEqualTo("EXPIRED");
        assertThat(first.get("ingredientName").asText())
                .as("种子数据第 476 行：spinach 的到期日是 today.minusDays(1)")
                .isEqualTo("Spinach");
        assertThat(first.get("remainingDays").asLong())
                .as("已过期为负数且不截断到 0（否则前端分不清 -1 与 0）")
                .isEqualTo(-1L);
        assertThat(first.get("expiryDate").asText())
                .isEqualTo(LocalDate.now().minusDays(1).toString());
        assertThat(first.get("unit").asText()).isEqualTo("g");
        assertThat(first.get("quantity").isTextual()).as("quantity 仍为字符串（铁律 5）").isTrue();
    }

    @Test
    @DisplayName("演示家庭：3 个 NEAR_EXPIRY 按 remainingDays 升序（milk +1 / egg +2 / tomato +3）")
    void demoDashboardListsNearExpirySortedByRemainingDays() throws Exception {
        JsonNode expiring = demoDashboard().get("expiringIngredients");

        List<String> names = new ArrayList<>();
        List<Long> days = new ArrayList<>();
        for (JsonNode row : expiring) {
            if ("NEAR_EXPIRY".equals(row.get("storageStatus").asText())) {
                names.add(row.get("ingredientName").asText());
                days.add(row.get("remainingDays").asLong());
            }
        }

        assertThat(names).as("种子数据：tomato +3 / egg +2 / milk +1").hasSize(3);
        assertThat(days).as("同组内 remainingDays 必须升序（B-c）").containsExactly(1L, 2L, 3L);
        assertThat(names).containsExactly("Milk", "Egg", "Tomato");
    }

    @Test
    @DisplayName("演示家庭：todo.pendingVotes = 1，pendingVote 非 null 且 voted=false（demo 管理员未投票）")
    void demoDashboardReportsPendingVoteForDemoAdmin() throws Exception {
        JsonNode data = demoDashboard();

        assertThat(data.at("/todo/pendingVotes").asLong())
                .as("种子数据有一个 VOTING 周期（截止在未来）→ 1 个待投票")
                .isEqualTo(1L);

        JsonNode pendingVote = data.get("pendingVote");
        assertThat(pendingVote).as("demo 管理员尚未投票，必须输出卡片").isNotNull();
        assertThat(pendingVote.isObject())
                .as("demo 管理员未投票，pendingVote 不能是 null；实际=%s", pendingVote)
                .isTrue();
        assertThat(pendingVote.get("decisionId").asText()).startsWith("c_");
        assertThat(pendingVote.get("voted").asBoolean())
                .as("member1/member2 已投、admin 未投 → voted 必须是成员级状态（B）")
                .isFalse();
        assertThat(pendingVote.get("deadline").isTextual()).isTrue();
        // deadline 必须是带偏移量的 ISO-8601，否则前端无法与 serverTime 相减
        assertThat(OffsetDateTime.parse(pendingVote.get("deadline").asText())).isNotNull();

        // todo 三项是服务端计数（铁律 4），这里只断言类型与存在，不重算业务值
        assertThat(data.at("/todo/pendingPurchases").isIntegralNumber()).isTrue();
        assertThat(data.at("/todo/pendingFeedbacks").isIntegralNumber()).isTrue();
    }

    @Test
    @DisplayName("演示家庭：serverTime 存在、可解析、且与 deadline 同口径（B-b 倒计时基准）")
    void demoDashboardExposesParseableServerTime() throws Exception {
        JsonNode data = demoDashboard();

        JsonNode serverTime = data.get("serverTime");
        assertThat(serverTime).as("B-b：serverTime 是倒计时唯一合法基准，必须存在").isNotNull();
        assertThat(serverTime.isTextual()).as("必须是 ISO-8601 字符串而不是时间戳数字").isTrue();

        // 可解析 + 带偏移量：若有人用 LocalDateTime（无偏移量）序列化，parse 会抛异常
        OffsetDateTime parsed = OffsetDateTime.parse(serverTime.asText());
        assertThat(parsed.getOffset()).as("必须带时区偏移量，前端才能与 deadline 相减").isNotNull();
        // 同一次响应内的 serverTime 与 deadline 必须能直接比较（同一 OffsetDateTime 口径）
        assertThat(OffsetDateTime.parse(data.at("/pendingVote/deadline").asText())).isNotNull();
    }

    // ==================================================================
    // 4. 跨家庭隔离
    // ==================================================================

    @Test
    @DisplayName("换一个新家庭：currentMenu 为 null、expiringIngredients 为空、todo 全 0（铁律 3 隔离）")
    void freshFamilySeesNoDemoData() throws Exception {
        String token = registerAndGetToken("fresh");
        JsonNode created = postJson("/api/families", token, "{\"name\":\"Fresh Family\"}");
        assertThat(created.at("/code").asInt()).isZero();

        JsonNode envelope = getJson("/api/home/dashboard", token);
        assertThat(envelope.at("/code").asInt()).isZero();
        // 信封解包：业务字段在 data 下，断言必须打在 data 上
        JsonNode data = envelope.get("data");

        // 若 familyId 来自请求参数或被硬编码成演示家庭，这里会读到 demo 的菜单/临期数据。
        // 注意 JsonNode.get() 对 JSON null 返回 NullNode（不是 Java null），
        // 所以要用 isNull() 而不是 assertThat(node).isNull()——后者恒失败。
        assertThat(data.has("currentMenu")).as("字段必须存在（显式 null），不能被省略").isTrue();
        assertThat(data.get("currentMenu").isNull()).as("新家庭没有已确认菜单").isTrue();

        assertThat(data.get("expiringIngredients").isArray()).isTrue();
        assertThat(data.get("expiringIngredients")).as("新家庭没有库存批次").isEmpty();

        assertThat(data.at("/todo/pendingVotes").asLong()).isZero();
        assertThat(data.at("/todo/pendingPurchases").asLong()).isZero();
        assertThat(data.at("/todo/pendingFeedbacks").asLong()).isZero();

        assertThat(data.has("pendingVote")).as("字段必须存在（显式 null）").isTrue();
        assertThat(data.get("pendingVote").isNull()).as("新家庭没有待投票周期").isTrue();
        assertThat(data.get("serverTime").isTextual()).isTrue();
    }

    // ==================================================================
    // 5. 上限 5 条 + 过期在前（自建夹具，不依赖演示数据量）
    // ==================================================================

    @Test
    @DisplayName("临期区上限 5 条：6 个候选只返回前 5，且 2 个 EXPIRED 按剩余天数升序占前两位")
    void expiringListIsCappedAtFiveWithExpiredFirst() throws Exception {
        String token = registerAndGetToken("cap");
        JsonNode created = postJson("/api/families", token, "{\"name\":\"Cap Family\"}");
        String familyId = created.at("/data/family/id").asText();
        assertThat(familyId).startsWith("f_");

        LocalDate today = LocalDate.now();
        // 2 个已过期（-3 / -1）+ 4 个临期（0 / +1 / +2 / +3）= 6 个候选 → 必须被截到 5
        String expiredMinus3 = seedBatch(familyId, "CapItem", Unit.G, "100", today.minusDays(3));
        String expiredMinus1 = seedBatch(familyId, "CapItem", Unit.G, "200", today.minusDays(1));
        seedBatch(familyId, "CapItem", Unit.G, "300", today);              // 今天到期 → NEAR_EXPIRY
        seedBatch(familyId, "CapItem", Unit.G, "400", today.plusDays(1));
        seedBatch(familyId, "CapItem", Unit.G, "500", today.plusDays(2));
        seedBatch(familyId, "CapItem", Unit.G, "600", today.plusDays(3));  // 第 6 条，应被截掉
        // 3 个 NORMAL 永远不该出现在临期区
        seedBatch(familyId, "CapItem", Unit.G, "700", today.plusDays(4));
        seedBatch(familyId, "CapItem", Unit.G, "800", today.plusDays(30));
        seedBatch(familyId, "CapItem", Unit.G, "900", today.plusDays(60));

        JsonNode envelope = getJson("/api/home/dashboard", token);
        assertThat(envelope.at("/code").asInt()).isZero();
        JsonNode expiring = envelope.at("/data/expiringIngredients");

        // 6 个候选只留 5 个：若把 EXPIRING_LIMIT 改大或删掉 subList，这里会得到 6 → 红
        assertThat(expiring)
                .as("B-c：上限 5 条（首页只做引导，完整列表在 /fridge）")
                .hasSize(5);

        // 两个过期批次必须排在最前，且它们之间按 remainingDays 升序（-3 再 -1）
        assertThat(expiring.get(0).get("batchId").asText()).as("-3 天的最先").isEqualTo(expiredMinus3);
        assertThat(expiring.get(0).get("storageStatus").asText()).isEqualTo("EXPIRED");
        assertThat(expiring.get(0).get("remainingDays").asLong()).isEqualTo(-3L);
        assertThat(expiring.get(1).get("batchId").asText()).isEqualTo(expiredMinus1);
        assertThat(expiring.get(1).get("remainingDays").asLong()).isEqualTo(-1L);

        // 剩余 3 条都是 NEAR_EXPIRY，按 0 / +1 / +2 升序（+3 那条被上限截掉）
        List<Long> restDays = new ArrayList<>();
        for (int i = 2; i < 5; i++) {
            JsonNode row = expiring.get(i);
            assertThat(row.get("storageStatus").asText()).isEqualTo("NEAR_EXPIRY");
            restDays.add(row.get("remainingDays").asLong());
        }
        assertThat(restDays).containsExactly(0L, 1L, 2L);

        // NORMAL（+4 / +30 / +60）一个都不能出现
        for (JsonNode row : expiring) {
            assertThat(row.get("remainingDays").asLong())
                    .as("NORMAL 批次不得出现在临期区，且同名食材不影响判定")
                    .isLessThanOrEqualTo(3L);
        }
    }

    // ==================================================================
    // 辅助
    // ==================================================================

    private JsonNode demoDashboard() throws Exception {
        // 直接复用演示账号登录，拿到的是种子数据所在家庭
        JsonNode login = postJson("/api/auth/login", null,
                "{\"email\":\"" + DemoService.DEMO_EMAIL + "\","
                        + "\"password\":\"" + DemoService.DEMO_PASSWORD + "\"}");
        assertThat(login.at("/code").asInt()).as("演示账号必须可登录：%s", login).isZero();
        String token = login.at("/data/token").asText();

        JsonNode data = getJson("/api/home/dashboard", token);
        assertThat(data.at("/code").asInt()).as("dashboard 必须成功：%s", data).isZero();
        return data.get("data");
    }

    private static String uniqueEmail(String prefix) {
        return prefix + "." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@hometest.local";
    }

    private String registerAndGetToken(String prefix) throws Exception {
        String email = uniqueEmail(prefix);
        JsonNode body = postJson("/api/auth/register", null,
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"Home "
                        + prefix + "\"}");
        assertThat(body.at("/code").asInt()).as("前置注册必须成功：%s", body).isZero();
        return body.at("/data/token").asText();
    }

    /**
     * 直接写仓储造批次夹具。
     *
     * <p>契约 {@code 03} 明确：{@code expiryDate} 通过 API 不允许是过去日期（{@code 40006}），
     * 但「种子器/测试夹具需构造已过期批次时，绕过 API 直接写仓储，不走校验」。
     */
    private String seedBatch(String familyId, String ingredientBaseName, Unit unit,
                             String quantity, LocalDate expiryDate) {
        String name = ingredientBaseName + " " + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Ingredient ingredient = ingredientRepository.save(
                new Ingredient(name, IngredientCategory.VEGETABLE, unit));
        Batch batch = new Batch(familyId, ingredient.getId(), new BigDecimal(quantity),
                unit, expiryDate, StorageLocation.FRIDGE, BatchSource.MANUAL);
        return batchRepository.save(batch).getId();
    }

    private JsonNode postJson(String path, String token, String json) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(json);
        if (token != null) {
            request = request.header("Authorization", "Bearer " + token);
        }
        MvcResult result = mockMvc.perform(request).andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode getJson(String path, String token) throws Exception {
        MvcResult result = mockMvc.perform(get(path)
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(result.getResponse().getStatus())
                .as("期望 200，实际 body=%s", result.getResponse().getContentAsString())
                .isEqualTo(200);
        return JSON.readTree(result.getResponse().getContentAsString());
    }
}
