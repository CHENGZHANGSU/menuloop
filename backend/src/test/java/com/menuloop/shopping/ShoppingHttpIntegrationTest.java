package com.menuloop.shopping;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.menuloop.domain.enums.BatchSource;
import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.PurchaseState;
import com.menuloop.domain.enums.StorageLocation;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.ShoppingItem;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.ShoppingItemRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 采购清单的 HTTP 契约测试（契约 {@code 02} §F · v1.10.0，需求 F02–F07）。
 *
 * <h3>为什么必须是 HTTP 层</h3>
 *
 * <p>下面这些断言只有走真实的拦截器 → 服务 → 仓储 → 消息转换器才能观察到：
 * <ul>
 *   <li>{@code quantity} 是 JSON <b>字符串</b>（铁律 6 由全局 {@code JacksonConfig} 强制，
 *       契约 {@code 15} §2.4 要求做类型断言）；</li>
 *   <li>跨家庭 {@code 40301} 与不存在<b>同码</b>；</li>
 *   <li>幂等键真的落库、真的阻止第二次入库（{@code OP_PURCHASE_ITEM}）；</li>
 *   <li>{@code generate} 同 {@code menuId} 复用同一份清单（{@code listId} 不变）。</li>
 * </ul>
 *
 * <h3>测试隔离</h3>
 *
 * <p>每个用例都<b>新建一个独立家庭</b>（随机邮箱注册），因此互不干扰，
 * 也不动演示家庭的数据（{@code DecisionHttpIntegrationTest} 踩过共享演示周期被改坏的坑）。
 * 库存批次由用例<b>直接写仓储</b>准备 —— 契约 {@code 03} 明确允许
 * 「种子器/测试夹具绕过 API 直接写仓储」来构造过期批次。
 */
@SpringBootTest
@AutoConfigureMockMvc
class ShoppingHttpIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private IngredientRepository ingredientRepository;
    @Autowired private BatchRepository batchRepository;
    @Autowired private ShoppingItemRepository shoppingItemRepository;

    // ==================================================================
    // 认证
    // ==================================================================

    @Test
    @DisplayName("无 token → 40101（所有 F 端点）")
    void allEndpointsRequireToken() throws Exception {
        for (String path : List.of("/api/shopping-lists", "/api/menus/current",
                "/api/menus/history", "/api/menus/mn_x")) {
            mockMvc.perform(get(path))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.code").value(40101));
        }
        for (String path : List.of("/api/shopping-lists/generate",
                "/api/shopping-lists/items", "/api/shopping-lists/items/it_1/purchase",
                "/api/shopping-lists/items/it_1", "/api/decisions/c_1/menu-changed",
                "/api/meals/m_1/complete", "/api/meals/m_1/cancel", "/api/tasks/m_1/claim")) {
            MockHttpServletRequestBuilder request = post(path)
                    .contentType(MediaType.APPLICATION_JSON).content("{}");
            if (path.endsWith("it_1")) {
                request = put(path).contentType(MediaType.APPLICATION_JSON).content("{}");
            }
            mockMvc.perform(request).andExpect(
                    org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.code").value(40101));
        }
    }

    // ==================================================================
    // F02–F04 · generate
    // ==================================================================

    @Test
    @DisplayName("F02–F04：generate 返回 listId/menuId/items/groupedByCategory，quantity 是字符串")
    void generateReturnsContractShapeWithStringQuantities() throws Exception {
        Fixture fx = newFixture("gen");
        seedBatch(fx.familyId, fx.eggId, "1", Unit.PC, 3);

        JsonNode body = postJson("/api/shopping-lists/generate", fx.admin,
                "{\"menuId\":\"" + fx.menuId + "\"}");
        assertThat(body.at("/code").asInt()).as("generate 失败：%s", body).isZero();

        JsonNode data = body.get("data");
        assertThat(data.get("listId").asText()).isNotBlank();
        assertThat(data.get("menuId").asText()).isEqualTo(fx.menuId);
        assertThat(data.get("items").isArray()).isTrue();
        assertThat(data.get("groupedByCategory").isObject())
                .as("v1.10.0 F-g：generate 必须补 groupedByCategory").isTrue();

        JsonNode item = findItem(data.get("items"), fx.eggId);
        assertThat(item).as("蛋必须有采购行").isNotNull();

        // 契约 15 §2.4：类型断言，编译通过不代表类型对
        assertThat(item.get("purchaseQuantity").isTextual())
                .as("quantity 必须是 JSON 字符串（铁律 6），不能是 number").isTrue();
        assertThat(item.get("requiredQuantity").isTextual()).isTrue();
        assertThat(item.get("allocatedQuantity").isTextual()).isTrue();

        // 契约 04 §10 不变式：purchase = max(required − allocated, 0)
        BigDecimal required = new BigDecimal(item.get("requiredQuantity").asText());
        BigDecimal allocated = new BigDecimal(item.get("allocatedQuantity").asText());
        BigDecimal purchase = new BigDecimal(item.get("purchaseQuantity").asText());
        assertThat(purchase).isEqualByComparingTo(
                required.subtract(allocated).max(BigDecimal.ZERO));

        // 配方 2 pc，库存 1 pc → 需买 1 pc
        assertThat(required).isEqualByComparingTo("2");
        assertThat(allocated).isEqualByComparingTo("1");
        assertThat(purchase).isEqualByComparingTo("1");
        assertThat(item.get("unit").asText()).as("unit 用 wire() 形式").isEqualTo("pc");
        assertThat(item.get("unitNeedsConfirm").isBoolean()).isTrue();
        assertThat(item.get("manual").asBoolean()).isFalse();
        assertThat(item.get("state").asText()).isEqualTo("PENDING");
        assertThat(item.get("allocations").isArray()).isTrue();

        // groupedByCategory 里必须能找到同一行（否则前端按类别渲染会缺行）
        boolean foundInGroup = false;
        int groupedTotal = 0;
        for (JsonNode group : data.get("groupedByCategory")) {
            for (JsonNode member : group) {
                groupedTotal++;
                if (fx.eggId.equals(member.get("ingredientId").asText())) {
                    foundInGroup = true;
                    // 同一行在两种视图里的 id 必须一致（前端靠它做 key 与后续 PUT）
                    assertThat(member.get("id").asText())
                            .as("分组视图不得给同一行另一个 id")
                            .isEqualTo(item.get("id").asText());
                }
            }
        }
        assertThat(foundInGroup).as("分组视图必须包含与 items 相同的行").isTrue();
        assertThat(groupedTotal)
                .as("分组视图的行数必须等于 items 的行数（不重不漏）")
                .isEqualTo(data.get("items").size());
        assertThat(item.get("id").asText())
                .as("采购项必须有 id（缺了前端无法 PUT /purchase）").isNotBlank();
    }

    /**
     * 同一 {@code menuId} 重复 generate <b>复用同一份清单</b>（v1.10.0 F-g 幂等）。
     *
     * <p><b>改哪一行会变红</b>：把 {@code ShoppingService.generate} 里
     * {@code findFirstByFamilyIdAndMenuIdOrderByCreatedAtDesc(...).orElseGet(new ShoppingList(...))}
     * 改成无条件 {@code new ShoppingList(...)}，两次 {@code listId} 会不同。
     */
    @Test
    @DisplayName("F-g：同 menuId 重复 generate 复用同一份清单（不新建第二份）")
    void generateIsIdempotentPerMenu() throws Exception {
        Fixture fx = newFixture("genidem");

        String firstListId = postJson("/api/shopping-lists/generate", fx.admin,
                "{\"menuId\":\"" + fx.menuId + "\"}").at("/data/listId").asText();
        String secondListId = postJson("/api/shopping-lists/generate", fx.admin,
                "{\"menuId\":\"" + fx.menuId + "\"}").at("/data/listId").asText();

        assertThat(secondListId)
                .as("重复 generate 必须复用同一份清单，否则孤儿清单会让 GET 只能取到一份")
                .isEqualTo(firstListId);

        // 数据库里该菜单只有一份清单
        JsonNode list = getJson("/api/shopping-lists?menuId=" + fx.menuId, fx.admin).at("/data/list");
        assertThat(list.get("id").asText()).isEqualTo(firstListId);
    }

    /**
     * v1.14.0（04 §10 / §16 不变式 4a）：餐食完成后不应再产生采购需求。
     *
     * <p><b>改哪一行会变红</b>：删掉 {@code ShoppingService.calculate} 里
     * {@code if (!meal.isPending()) continue}，完成后再 generate 仍会产出蛋的待购项。
     */
    @Test
    @DisplayName("v1.14.0：COMPLETED 餐食的食材不再进入采购清单")
    void completedMealDoesNotGenerateDemand() throws Exception {
        Fixture fx = newFixture("completedmeal");
        // complete 会按 FIFO 扣库存，先备足 2 pc（配方用量）。
        seedBatch(fx.familyId, fx.eggId, "2", Unit.PC, 5);

        JsonNode completed = postJson("/api/meals/" + fx.mealId + "/complete", fx.admin, "{}");
        assertThat(completed.at("/code").asInt()).as("完成餐食失败：%s", completed).isZero();

        // 用户的真实路径：餐食已完成 → 打开采购页 → 生成清单。
        JsonNode after = postJson("/api/shopping-lists/generate", fx.admin,
                "{\"menuId\":\"" + fx.menuId + "\"}").at("/data/items");
        JsonNode egg = findItem(after, fx.eggId);
        assertThat(egg == null)
                .as("已完成餐食不得再产生待购项：%s", after).isTrue();
    }

    @Test
    @DisplayName("v1.14.0：CANCELLED 餐食的食材不再进入采购清单")
    void cancelledMealDoesNotGenerateDemand() throws Exception {
        Fixture fx = newFixture("cancelledmeal");
        JsonNode cancelled = postJson("/api/meals/" + fx.mealId + "/cancel", fx.admin, "{}");
        assertThat(cancelled.at("/code").asInt()).as("取消餐食失败：%s", cancelled).isZero();

        JsonNode after = postJson("/api/shopping-lists/generate", fx.admin,
                "{\"menuId\":\"" + fx.menuId + "\"}").at("/data/items");
        JsonNode egg = findItem(after, fx.eggId);
        assertThat(egg == null)
                .as("已取消餐食不得再产生待购项：%s", after).isTrue();
    }

    /**
     * {@code 04 §16 #2} 的 F 侧落点（{@code §18 #15}）：{@code EXPIRED} 批次不进抵扣 ——
     * 端到端证明生产路径（{@code findAvailablePool} 的 SQL + 纯函数第二道防线）都生效。
     *
     * <p><b>改哪一行会变红</b>：把 {@code ShoppingService.calculate} 里的
     * {@code batchRepository.findAvailablePool(familyId, today)} 换成
     * {@code findByFamilyIdOrderByExpiryDateAsc(familyId)}（不过滤过期），
     * {@code allocatedQuantity} 会变成 5、{@code purchaseQuantity} 变成 0。
     */
    @Test
    @DisplayName("§18 #15：EXPIRED 批次不参与抵扣（端到端）")
    void expiredBatchNotAllocatedEndToEnd() throws Exception {
        Fixture fx = newFixture("expired");
        // 配方要 2 pc 蛋：放一批过期的 5 pc（最早到期，若被选中会抵扣掉）
        seedBatch(fx.familyId, fx.eggId, "5", Unit.PC, -1);

        JsonNode item = findItem(postJson("/api/shopping-lists/generate", fx.admin,
                "{\"menuId\":\"" + fx.menuId + "\"}").at("/data/items"), fx.eggId);

        assertThat(item).isNotNull();
        assertThat(new BigDecimal(item.get("allocatedQuantity").asText()))
                .as("过期批次绝不能被拿来抵扣").isEqualByComparingTo("0");
        assertThat(new BigDecimal(item.get("purchaseQuantity").asText()))
                .isEqualByComparingTo("2");
    }

    @Test
    @DisplayName("F07：跨家庭 generate → 40301（不是 404，避免枚举探测）")
    void crossFamilyGenerateReturns40301() throws Exception {
        Fixture fx = newFixture("gensec");
        Fixture other = newFixture("gensec2");

        assertThat(postJson("/api/shopping-lists/generate", other.admin,
                "{\"menuId\":\"" + fx.menuId + "\"}").at("/code").asInt())
                .isEqualTo(40301);
        // 完全不存在的 menuId 也是 40301
        assertThat(postJson("/api/shopping-lists/generate", other.admin,
                "{\"menuId\":\"mn_does_not_exist\"}").at("/code").asInt())
                .isEqualTo(40301);
        // 指定别人的 menuId 读清单同样 40301
        assertThat(getJsonAny("/api/shopping-lists?menuId=" + fx.menuId, other.admin)
                .at("/code").asInt()).isEqualTo(40301);
    }

    @Test
    @DisplayName("F05：无清单时 list 为显式 null（不是空对象、不是 404）")
    void getWithoutListReturnsExplicitNull() throws Exception {
        Fixture fx = newFixture("nolist");
        JsonNode data = getJson("/api/shopping-lists", fx.admin).get("data");
        assertThat(data.has("list")).isTrue();
        assertThat(data.get("list").isNull()).as("无清单必须显式输出 null").isTrue();
    }

    // ==================================================================
    // F05 · PUT / 手动添加
    // ==================================================================

    @Test
    @DisplayName("F05：PUT 只改 purchaseQuantity，不动 required/allocated")
    void updateItemOverridesPurchaseOnly() throws Exception {
        Fixture fx = newFixture("put");
        seedBatch(fx.familyId, fx.eggId, "1", Unit.PC, 5);
        JsonNode items = postJson("/api/shopping-lists/generate", fx.admin,
                "{\"menuId\":\"" + fx.menuId + "\"}").at("/data/items");
        String itemId = findItem(items, fx.eggId).get("id").asText();

        JsonNode updated = putJson("/api/shopping-lists/items/" + itemId, fx.admin,
                "{\"purchaseQuantity\":\"7\",\"note\":\"get the free-range one\"}")
                .at("/data/item");

        assertThat(new BigDecimal(updated.get("purchaseQuantity").asText()))
                .isEqualByComparingTo("7");
        assertThat(new BigDecimal(updated.get("requiredQuantity").asText()))
                .as("用户覆盖采购量不得反向改 required（那是服务端的事实）")
                .isEqualByComparingTo("2");
        assertThat(new BigDecimal(updated.get("allocatedQuantity").asText()))
                .isEqualByComparingTo("1");
        assertThat(updated.get("note").asText()).isEqualTo("get the free-range one");
    }

    @Test
    @DisplayName("F05：手动添加项 manual=true、unit 保留原单位、unitNeedsConfirm=false")
    void manualItemKeepsOriginalUnit() throws Exception {
        Fixture fx = newFixture("manual");
        postJson("/api/shopping-lists/generate", fx.admin,
                "{\"menuId\":\"" + fx.menuId + "\"}");

        JsonNode item = postJson("/api/shopping-lists/items", fx.admin, """
                {"ingredientId":"%s","purchaseQuantity":"2","unit":"kg","note":"for breakfast"}
                """.formatted(fx.eggId)).at("/data/item");

        assertThat(item.get("manual").asBoolean()).isTrue();
        assertThat(item.get("unit").asText())
                .as("用户说 2 kg 就该看到 2 kg，不能改成 2000 g").isEqualTo("kg");
        assertThat(new BigDecimal(item.get("purchaseQuantity").asText()))
                .isEqualByComparingTo("2");
        assertThat(item.get("unitNeedsConfirm").asBoolean())
                .as("手动项不来自配方合并，不存在跨维度歧义").isFalse();
        assertThat(item.get("note").asText()).isEqualTo("for breakfast");
        assertThat(item.get("state").asText()).isEqualTo("PENDING");
    }

    // ==================================================================
    // F06 · purchase
    // ==================================================================

    @Test
    @DisplayName("F06：purchase 建 PURCHASE 批次、缺省到期 today+7、同幂等键只入一次库")
    void purchaseCreatesBatchOnceAndDefaultsExpiry() throws Exception {
        Fixture fx = newFixture("purchase");
        seedBatch(fx.familyId, fx.eggId, "1", Unit.PC, 5);
        JsonNode items = postJson("/api/shopping-lists/generate", fx.admin,
                "{\"menuId\":\"" + fx.menuId + "\"}").at("/data/items");
        String itemId = findItem(items, fx.eggId).get("id").asText();

        String idemKey = "idem-purchase-" + UUID.randomUUID();
        JsonNode first = postJsonWithKey("/api/shopping-lists/items/" + itemId + "/purchase",
                fx.admin, "{}", idemKey);
        assertThat(first.at("/code").asInt()).as("入库失败：%s", first).isZero();

        JsonNode batch = first.at("/data/batch");
        assertThat(batch.get("source").asText()).as("必须走 replenish → PURCHASE").isEqualTo("PURCHASE");
        assertThat(batch.get("expiryDate").asText())
                .as("缺省到期日必须回传（04 §13.1 F-c）")
                .isEqualTo(LocalDate.now().plusDays(ShoppingService.DEFAULT_PURCHASE_SHELF_LIFE_DAYS).toString());
        assertThat(new BigDecimal(batch.get("quantity").asText()))
                .as("以实际购买量入库").isEqualByComparingTo("1");
        assertThat(first.at("/data/item/state").asText()).isEqualTo("PURCHASED");
        assertThat(new BigDecimal(first.at("/data/item/actualQuantity").asText()))
                .isEqualByComparingTo("1");

        long batchCountBefore = countBatches(fx.familyId, fx.eggId);

        // 同 key 重试 → 返回首次结果，不建第二个批次
        JsonNode second = postJsonWithKey("/api/shopping-lists/items/" + itemId + "/purchase",
                fx.admin, "{}", idemKey);
        assertThat(second.at("/code").asInt()).isZero();
        assertThat(second.at("/data/batch/id").asText())
                .as("幂等键必须阻止第二次入库").isEqualTo(batch.get("id").asText());
        assertThat(countBatches(fx.familyId, fx.eggId))
                .as("重试不得新建批次").isEqualTo(batchCountBefore);

        // 非 PENDING → 40931
        JsonNode third = postJson("/api/shopping-lists/items/" + itemId + "/purchase",
                fx.admin, "{}");
        assertThat(third.at("/code").asInt())
                .as("已购买的项再次 purchase 必须 40931").isEqualTo(40931);
    }

    @Test
    @DisplayName("F06：purchase 接受显式数量与到期日；过去日期 → 40006")
    void purchaseValidatesExpiryDate() throws Exception {
        Fixture fx = newFixture("purchaseexp");
        postJson("/api/shopping-lists/generate", fx.admin,
                "{\"menuId\":\"" + fx.menuId + "\"}");
        JsonNode items = getJson("/api/shopping-lists?menuId=" + fx.menuId, fx.admin)
                .at("/data/list/items");
        String itemId = findItem(items, fx.eggId).get("id").asText();

        JsonNode past = postJson("/api/shopping-lists/items/" + itemId + "/purchase", fx.admin,
                "{\"actualQuantity\":\"3\",\"expiryDate\":\"" + LocalDate.now().minusDays(1) + "\"}");
        assertThat(past.at("/code").asInt()).as("过去日期必须 40006").isEqualTo(40006);

        JsonNode ok = postJson("/api/shopping-lists/items/" + itemId + "/purchase", fx.admin,
                "{\"actualQuantity\":\"3\",\"expiryDate\":\"" + LocalDate.now().plusDays(2) + "\"}");
        assertThat(ok.at("/code").asInt()).isZero();
        assertThat(ok.at("/data/batch/expiryDate").asText())
                .isEqualTo(LocalDate.now().plusDays(2).toString());
        assertThat(new BigDecimal(ok.at("/data/batch/quantity").asText()))
                .as("以用户给的实际数量入库，而不是清单量").isEqualByComparingTo("3");
    }

    // ==================================================================
    // F07 · menu-changed 对账（§18 #18 四条不变式，HTTP 侧）
    // ==================================================================

    @Test
    @DisplayName("§18 #18 不变式 1：对账不改 PURCHASED / manual 项（PENDING 专项计变化）")
    void reconcileKeepsPurchasedAndManualUntouched() throws Exception {
        Fixture fx = newFixture("recon1");
        seedBatch(fx.familyId, fx.eggId, "1", Unit.PC, 5);
        JsonNode items = postJson("/api/shopping-lists/generate", fx.admin,
                "{\"menuId\":\"" + fx.menuId + "\"}").at("/data/items");
        String eggItemId = findItem(items, fx.eggId).get("id").asText();

        // ① 买掉蛋（PURCHASED）
        assertThat(postJson("/api/shopping-lists/items/" + eggItemId + "/purchase", fx.admin, "{}")
                .at("/code").asInt()).isZero();
        // ② 加一条手动项
        String manualId = postJson("/api/shopping-lists/items", fx.admin, """
                {"ingredientId":"%s","purchaseQuantity":"9","unit":"pc"}
                """.formatted(fx.eggId)).at("/data/item/id").asText();

        BigDecimal purchasedBefore = amountOf(eggItemId, "purchaseQuantity");
        BigDecimal manualBefore = amountOf(manualId, "purchaseQuantity");

        JsonNode result = postJson("/api/decisions/" + fx.cycleId + "/menu-changed", fx.admin, "{}");
        assertThat(result.at("/code").asInt()).as("对账失败：%s", result).isZero();

        ShoppingItem purchased = shoppingItemRepository.findById(eggItemId).orElseThrow();
        ShoppingItem manual = shoppingItemRepository.findById(manualId).orElseThrow();

        assertThat(purchased.getState()).as("已购买项不得被改回待买")
                .isEqualTo(PurchaseState.PURCHASED);
        assertThat(purchased.getPurchaseQuantity())
                .as("已购买项的数量一个字节都不能变").isEqualByComparingTo(purchasedBefore);
        assertThat(manual.getState()).as("手动项永不被取消").isEqualTo(PurchaseState.PENDING);
        assertThat(manual.getPurchaseQuantity())
                .as("手动项数量不得被覆盖").isEqualByComparingTo(manualBefore);

        // 两条都是「未触碰」，因此 cancelled 必须为 0
        assertThat(result.at("/data/changed/cancelled").asInt()).isZero();
    }

    /**
     * {@code 04 §14} 不变式 4（HTTP 侧）：连续对账两次，第二次零差异。
     *
     * <p><b>改哪一行会变红</b>：把 {@code ShoppingCalcEngine.differs} 改成恒 {@code true}
     * （「命中就算更新」），第二次 {@code updated} 会大于 0。
     */
    @Test
    @DisplayName("§18 #18 不变式 4：连续对账两次，第二次 updated/added/cancelled 全为 0")
    void reconcileIsIdempotentOverHttp() throws Exception {
        Fixture fx = newFixture("recon4");
        seedBatch(fx.familyId, fx.eggId, "1", Unit.PC, 5);

        JsonNode first = postJson("/api/decisions/" + fx.cycleId + "/menu-changed", fx.admin, "{}");
        assertThat(first.at("/code").asInt()).as("对账失败：%s", first).isZero();
        // 首次对账会新增清单行
        assertThat(first.at("/data/changed/added").asInt()).isGreaterThan(0);

        JsonNode second = postJson("/api/decisions/" + fx.cycleId + "/menu-changed", fx.admin, "{}");
        assertThat(second.at("/code").asInt()).isZero();
        assertThat(second.at("/data/changed/updated").asInt()).as("第二次必须 updated=0").isZero();
        assertThat(second.at("/data/changed/added").asInt()).isZero();
        assertThat(second.at("/data/changed/cancelled").asInt()).isZero();
        assertThat(second.at("/data/changed/untouched").asInt()).isGreaterThan(0);

        // 对账结果与清单读取一致（同一份清单，不是新建的第二份）
        String listId = second.at("/data/list/id").asText();
        assertThat(getJson("/api/shopping-lists?menuId=" + fx.menuId, fx.admin)
                .at("/data/list/id").asText()).isEqualTo(listId);
    }

    @Test
    @DisplayName("F07：menu-changed 跨家庭 → 40301；未确认菜单的周期 → 40904")
    void reconcileGuards() throws Exception {
        Fixture fx = newFixture("reconsec");
        Fixture other = newFixture("reconsec2");

        assertThat(postJson("/api/decisions/" + fx.cycleId + "/menu-changed", other.admin, "{}")
                .at("/code").asInt())
                .as("跨家庭周期 → 40301").isEqualTo(40301);
        assertThat(postJson("/api/decisions/" + other.cycleId + "/menu-changed", fx.admin, "{}")
                .at("/code").asInt()).isEqualTo(40301);

        // 本家庭的 DRAFT 周期（无菜单）→ 40904，message 说明原因
        String draftCycleId = createDraftCycle(fx);
        JsonNode noMenu = postJson("/api/decisions/" + draftCycleId + "/menu-changed", fx.admin, "{}");
        assertThat(noMenu.at("/code").asInt()).as("周期没有已确认菜单 → 40904").isEqualTo(40904);
        assertThat(noMenu.at("/message").asText()).contains("no confirmed menu");
    }

    // ==================================================================
    // 夹具：建一个「有已确认菜单」的独立家庭
    // ==================================================================

    private record Fixture(String admin, String adminUserId, String memberToken, String memberId,
                           String familyId, String recipeId, String cycleId, String menuId,
                           String mealId, String eggId) {
    }

    /**
     * 完整链路：注册 → 建家 → 加成员 → 建菜（蛋 2 pc）→ 建周期 → 发布 → 两人投票 →
     * 结算 → 确认菜单。全部走真实 HTTP，不直写业务表。
     */
    private Fixture newFixture(String prefix) throws Exception {
        String admin = registerAdminToken(prefix);
        String adminId = adminUserId(admin);
        String familyId = getJson("/api/families/current", admin).at("/data/family/id").asText();
        String memberToken = createMemberInFamily(admin);
        String memberId = adminUserId(memberToken);

        Ingredient egg = ingredientRepository.findByNormalizedName("egg")
                .orElseThrow(() -> new IllegalStateException("演示种子必须含 Egg"));

        String recipeId = createRecipe(admin, "F Dish " + prefix,
                egg.getId(), "2", "pc");
        String cycleId = createCycle(admin, List.of(recipeId), List.of(adminId, memberId));
        postJson("/api/decisions/" + cycleId + "/publish", admin, "{}");
        postJson("/api/decisions/" + cycleId + "/votes", admin,
                "{\"votes\":[{\"recipeId\":\"" + recipeId + "\",\"choice\":\"WANT\"}]}");
        postJson("/api/decisions/" + cycleId + "/votes", memberToken,
                "{\"votes\":[{\"recipeId\":\"" + recipeId + "\",\"choice\":\"WANT\"}]}");
        JsonNode settled = postJson("/api/decisions/" + cycleId + "/settle", admin, "{}");
        assertThat(settled.at("/code").asInt()).as("结算失败：%s", settled).isZero();

        JsonNode confirmed = postJson("/api/decisions/" + cycleId + "/confirm", admin, "{}");
        assertThat(confirmed.at("/code").asInt()).as("确认失败：%s", confirmed).isZero();
        String menuId = confirmed.at("/data/menu/id").asText();
        String mealId = confirmed.at("/data/menu/meals/0/id").asText();

        return new Fixture(admin, adminId, memberToken, memberId, familyId, recipeId,
                cycleId, menuId, mealId, egg.getId());
    }

    /** 建一个本家庭的 DRAFT 周期（用于「无已确认菜单 → 40904」）。 */
    private String createDraftCycle(Fixture fx) throws Exception {
        // 已有 CONFIRMED 周期（终态），可以再建
        JsonNode body = postJson("/api/decisions", fx.admin, """
                {"recipeIds":["%s"],"memberIds":["%s"],"targetDate":"%s","mealType":"DINNER",
                 "deadline":"%s"}
                """.formatted(fx.recipeId, fx.adminUserId, LocalDate.now().plusDays(1),
                OffsetDateTime.now().plusHours(4)));
        assertThat(body.at("/code").asInt()).as("建 DRAFT 周期失败：%s", body).isZero();
        return body.at("/data/cycle/id").asText();
    }

    private void seedBatch(String familyId, String ingredientId, String qty, Unit unit,
                           int expiryOffsetDays) {
        Batch batch = new Batch(familyId, ingredientId, new BigDecimal(qty), unit,
                LocalDate.now().plusDays(expiryOffsetDays), StorageLocation.FRIDGE,
                BatchSource.MANUAL);
        batch.setState(BatchState.ACTIVE);
        batchRepository.save(batch);
    }

    private long countBatches(String familyId, String ingredientId) {
        return batchRepository.findByFamilyIdAndIngredientId(familyId, ingredientId).stream()
                .filter(b -> b.getSource() == BatchSource.PURCHASE)
                .count();
    }

    private BigDecimal amountOf(String itemId, String field) {
        ShoppingItem item = shoppingItemRepository.findById(itemId).orElseThrow();
        return "purchaseQuantity".equals(field) ? item.getPurchaseQuantity() : item.getRequiredQuantity();
    }

    private static JsonNode findItem(JsonNode items, String ingredientId) {
        for (JsonNode item : items) {
            if (ingredientId.equals(item.get("ingredientId").asText())) {
                return item;
            }
        }
        return null;
    }

    // ---------------------------- HTTP 辅助 ----------------------------

    private String registerAdminToken(String prefix) throws Exception {
        String email = prefix + "." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@ftest.local";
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
                + "@ftest.local";
        JsonNode registered = postJson("/api/auth/register", null,
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"Member\"}");
        assertThat(registered.at("/code").asInt()).isZero();
        String token = registered.at("/data/token").asText();
        JsonNode joined = postJson("/api/families/join", token,
                "{\"inviteCode\":\"" + inviteCode + "\"}");
        assertThat(joined.at("/code").asInt()).as("入家失败：%s", joined).isZero();
        return token;
    }

    private String adminUserId(String token) throws Exception {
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

    private String createCycle(String token, List<String> recipeIds, List<String> memberIds)
            throws Exception {
        String recipes = "\"" + String.join("\",\"", recipeIds) + "\"";
        String members = "\"" + String.join("\",\"", memberIds) + "\"";
        JsonNode body = postJson("/api/decisions", token, """
                {"recipeIds":[%s],"memberIds":[%s],"targetDate":"%s","mealType":"DINNER",
                 "deadline":"%s"}
                """.formatted(recipes, members, LocalDate.now().plusDays(1),
                OffsetDateTime.now().plusHours(4)));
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
        return postJsonWithKey(path, token, json, null);
    }

    private JsonNode postJsonWithKey(String path, String token, String json, String idemKey)
            throws Exception {
        MockHttpServletRequestBuilder request =
                post(path).contentType(MediaType.APPLICATION_JSON).content(json);
        if (token != null) {
            request = request.header("Authorization", "Bearer " + token);
        }
        if (idemKey != null) {
            request = request.header("Idempotency-Key", idemKey);
        }
        MvcResult result = mockMvc.perform(request).andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode putJson(String path, String token, String json) throws Exception {
        MvcResult result = mockMvc.perform(put(path)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }
}
