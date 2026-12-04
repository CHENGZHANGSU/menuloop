package com.menuloop.execution;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.menuloop.domain.enums.BatchSource;
import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.StorageLocation;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.MealConsumptionRepository;
import com.menuloop.repository.MealRepository;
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

/**
 * 菜单执行与餐食完成的 HTTP 契约测试（契约 {@code 02} §F · v1.10.0，需求 F01/F08/F09/F10）。
 *
 * <h3>覆盖的契约断言</h3>
 * <ul>
 *   <li>{@code 04 §16 #10} / {@code §18 #19}：重复 {@code complete} 只扣一次；</li>
 *   <li>{@code 04 §16 #11} / {@code §18 #20}：{@code CANCELLED} 不扣库存、不产生
 *       {@code MealConsumption}；</li>
 *   <li>{@code 04 §16 #2}：{@code EXPIRED} 批次不进扣减；</li>
 *   <li>{@code 04 §11.1}：{@code consumptions} 省略时按配方推导、<b>不乘 {@code expectedDiners}</b>；</li>
 *   <li>{@code 04 §17}：{@code menuStatus} 是派生值，随 {@code meals[].status} 变化；</li>
 *   <li>{@code 04 §16 #14}：跨家庭一律 {@code 40301}。</li>
 * </ul>
 *
 * <p>每个用例新建独立家庭，不共享演示数据。
 */
@SpringBootTest
@AutoConfigureMockMvc
class MealExecutionHttpIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private IngredientRepository ingredientRepository;
    @Autowired private BatchRepository batchRepository;
    @Autowired private MealRepository mealRepository;
    @Autowired private MealConsumptionRepository consumptionRepository;

    // ==================================================================
    // F01 / F-a / F09 · 菜单读取
    // ==================================================================

    @Test
    @DisplayName("F01：GET /menus/current 返回统一 menu 形状（meals[].menuId + assigneeId + menuStatus）")
    void currentMenuHasUnifiedShape() throws Exception {
        Fixture fx = newFixture("cur", "2", "pc");
        JsonNode menu = getJson("/api/menus/current", fx.admin).at("/data/menu");

        for (String field : List.of("id", "cycleId", "targetDate", "mealType", "menuStatus",
                "meals", "requiredIngredients")) {
            assertThat(menu.has(field)).as("menu 必须含字段 %s", field).isTrue();
        }
        // F-l：字段名是 targetDate 而不是 date
        assertThat(menu.has("date")).as("v1.10.0 F-l：不得使用 date").isFalse();
        assertThat(menu.get("menuStatus").asText()).isEqualTo("PENDING");

        JsonNode meal = menu.get("meals").get(0);
        // F-j：menuId 与 assigneeId 都必须出现（未认领为显式 null）
        assertThat(meal.has("menuId")).as("F-j：meals[].menuId 必须出现").isTrue();
        assertThat(meal.get("menuId").asText()).isEqualTo(menu.get("id").asText());
        assertThat(meal.has("assigneeId")).as("F-j：meals[].assigneeId 必须出现").isTrue();
        assertThat(meal.get("assigneeId").isNull()).as("未认领必须是 null 而不是省略").isTrue();
        assertThat(meal.get("recipeName").asText()).isNotBlank();

        // F-l：requiredIngredients 必须带 ingredientName
        JsonNode required = menu.get("requiredIngredients").get(0);
        assertThat(required.has("ingredientName"))
                .as("v1.10.0 F-l：requiredIngredients[].ingredientName 必须出现").isTrue();
        assertThat(required.get("ingredientName").asText()).isNotBlank();
        assertThat(required.get("quantity").isTextual())
                .as("quantity 必须是 JSON 字符串（铁律 6）").isTrue();
    }

    /**
     * F-a：{@code GET /api/menus/{menuId}} 能取到<b>指定</b>菜单（而不是「当前菜单」）。
     *
     * <p><b>改哪一行会变红</b>：把 {@code MenuQueryService.byId} 改成
     * {@code return current(familyId)}，{@code id} 断言会与请求的 menuId 不等。
     */
    @Test
    @DisplayName("F-a：GET /menus/{menuId} 返回指定菜单，跨家庭 → 40301")
    void menuByIdReturnsExactMenu() throws Exception {
        Fixture fx = newFixture("byid", "2", "pc");
        JsonNode menu = getJson("/api/menus/" + fx.menuId, fx.admin).at("/data/menu");
        assertThat(menu.get("id").asText()).isEqualTo(fx.menuId);

        Fixture other = newFixture("byid2", "2", "pc");
        assertThat(getJsonAny("/api/menus/" + fx.menuId, other.admin).at("/code").asInt())
                .as("跨家庭访问菜单 → 40301（不返回 404）").isEqualTo(40301);
        assertThat(getJsonAny("/api/menus/mn_does_not_exist", other.admin).at("/code").asInt())
                .isEqualTo(40301);
    }

    @Test
    @DisplayName("F09：GET /menus/history 分页且每项带派生 menuStatus")
    void historyCarriesDerivedStatus() throws Exception {
        Fixture fx = newFixture("hist", "2", "pc");
        JsonNode page = getJson("/api/menus/history", fx.admin).get("data");

        assertThat(page.get("items").isArray()).isTrue();
        assertThat(page.get("total").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(page.get("page").asInt()).isEqualTo(1);
        boolean found = false;
        for (JsonNode item : page.get("items")) {
            assertThat(item.has("menuStatus"))
                    .as("F09 每项必须带派生 menuStatus（04 §17）").isTrue();
            if (fx.menuId.equals(item.get("id").asText())) {
                found = true;
                assertThat(item.get("menuStatus").asText()).isEqualTo("PENDING");
            }
        }
        assertThat(found).isTrue();
    }

    // ==================================================================
    // F08 · complete
    // ==================================================================

    @Test
    @DisplayName("§16 #10 / §18 #19：重复 complete 只扣一次库存")
    void completeDeductsOnlyOnce() throws Exception {
        Fixture fx = newFixture("complete", "2", "pc");
        // 库存 5 pc，配方要 2 pc
        seedBatch(fx.familyId, fx.eggId, "5", Unit.PC, 5);

        String idemKey = "idem-complete-" + UUID.randomUUID();
        JsonNode first = postJsonWithKey("/api/meals/" + fx.mealId + "/complete", fx.admin,
                "{}", idemKey);
        assertThat(first.at("/code").asInt()).as("完成失败：%s", first).isZero();
        assertThat(first.at("/data/meal/status").asText()).isEqualTo("COMPLETED");
        assertThat(new BigDecimal(batchQuantity(fx.familyId, fx.eggId).toPlainString()))
                .as("完成一次应扣 2").isEqualByComparingTo("3");

        // 响应必须回传实际采用的消耗量与逐批扣减明细（04 §13.3）
        assertThat(first.at("/data/consumptions").isArray()).isTrue();
        assertThat(first.at("/data/inventoryUpdates").isArray()).isTrue();
        JsonNode update = first.at("/data/inventoryUpdates/0");
        assertThat(new BigDecimal(update.get("deducted").asText()))
                .as("deducted 由「前快照 − 返回值」得到").isEqualByComparingTo("2");
        assertThat(new BigDecimal(update.get("remaining").asText()))
                .isEqualByComparingTo("3");

        // 同 key 重试 → 返回首次结果，不重复扣
        JsonNode second = postJsonWithKey("/api/meals/" + fx.mealId + "/complete", fx.admin,
                "{}", idemKey);
        assertThat(second.at("/code").asInt()).isZero();
        assertThat(batchQuantity(fx.familyId, fx.eggId))
                .as("同 key 重试不得再扣一次").isEqualByComparingTo("3");

        // 不带 key 再试 → 状态机闸门拦下 40931，库存仍不变
        JsonNode third = postJson("/api/meals/" + fx.mealId + "/complete", fx.admin, "{}");
        assertThat(third.at("/code").asInt())
                .as("已完成的餐食再 complete 必须 40931").isEqualTo(40931);
        assertThat(batchQuantity(fx.familyId, fx.eggId))
                .as("40931 路径不得扣库存").isEqualByComparingTo("3");
    }

    /**
     * {@code 04 §11.1}：省略 {@code consumptions} → 按配方量推导，<b>不乘 {@code expectedDiners}</b>。
     *
     * <p>本用例的家庭有 <b>2 名</b>成员（{@code expectedDiners = 2}），配方要 2 pc。
     * 若实现乘了人数，会扣 4 → 库存从 9 变 5；正确实现扣 2 → 库存变 7。
     *
     * <p><b>改哪一行会变红</b>：在 {@code MealExecutionService.resolveConsumptions} 推导分支里
     * 把 {@code line.getQuantity()} 改成 {@code line.getQuantity().multiply(diners)}，
     * 库存断言会从 7 变 5。
     */
    @Test
    @DisplayName("§11.1：省略 consumptions 时按配方量扣，不乘用餐人数")
    void completeWithoutConsumptionsDerivesRecipeAmountNotMultipliedByDiners() throws Exception {
        Fixture fx = newFixture("derive", "2", "pc");
        seedBatch(fx.familyId, fx.eggId, "9", Unit.PC, 5);

        JsonNode body = postJson("/api/meals/" + fx.mealId + "/complete", fx.admin, "{}");
        assertThat(body.at("/code").asInt()).as("完成失败：%s", body).isZero();

        // 推导结果必须原样回显（前端据此展示，不得自己再算）
        JsonNode consumptions = body.at("/data/consumptions");
        assertThat(consumptions).hasSize(1);
        assertThat(consumptions.get(0).get("ingredientId").asText()).isEqualTo(fx.eggId);
        assertThat(new BigDecimal(consumptions.get(0).get("quantity").asText()))
                .as("必须是配方量 2，不能因 2 人吃变成 4").isEqualByComparingTo("2");
        assertThat(consumptions.get(0).get("unit").asText()).isEqualTo("pc");
        assertThat(consumptions.get(0).get("ingredientName").asText())
                .as("consumptions 必须带可读食材名").isEqualTo("Egg");

        assertThat(batchQuantity(fx.familyId, fx.eggId))
                .as("扣减必须是 2 而不是 4（expectedDiners=2 不得参与用量）")
                .isEqualByComparingTo("7");
    }

    /**
     * {@code 04 §16 #2}：{@code EXPIRED} 批次不参与扣减。
     *
     * <p><b>改哪一行会变红</b>：删掉 {@code BatchRepository.findAvailableByIngredient} 的
     * {@code b.expiryDate >= :today} 条件（那是 C 的文件，此处仅供说明本用例的证明力），
     * 过期批次的 5 会被先扣，{@code deducted} 会落在过期批次上。
     */
    @Test
    @DisplayName("§16 #2：EXPIRED 批次不参与扣减")
    void expiredBatchNotDeducted() throws Exception {
        Fixture fx = newFixture("expd", "2", "pc");
        // 过期的 5 pc（最早到期，若被选中就会先扣它）
        Batch expired = seedBatch(fx.familyId, fx.eggId, "5", Unit.PC, -1);
        Batch usable = seedBatch(fx.familyId, fx.eggId, "5", Unit.PC, 3);

        JsonNode body = postJson("/api/meals/" + fx.mealId + "/complete", fx.admin, "{}");
        assertThat(body.at("/code").asInt()).as("完成失败：%s", body).isZero();

        assertThat(batchRepository.findById(expired.getId()).orElseThrow().getQuantity())
                .as("过期批次数量必须原封不动").isEqualByComparingTo("5");
        assertThat(batchRepository.findById(usable.getId()).orElseThrow().getQuantity())
                .isEqualByComparingTo("3");
        assertThat(body.at("/data/inventoryUpdates/0/batchId").asText())
                .isEqualTo(usable.getId());
    }

    @Test
    @DisplayName("§16 #10：库存不足 → 40905，且不做部分扣减（餐食仍 PENDING）")
    void insufficientStockReturns40905AndRollsBack() throws Exception {
        Fixture fx = newFixture("short", "2", "pc");
        Batch small = seedBatch(fx.familyId, fx.eggId, "1", Unit.PC, 5);

        JsonNode body = postJson("/api/meals/" + fx.mealId + "/complete", fx.admin, "{}");
        assertThat(body.at("/code").asInt()).as("库存不足必须 40905").isEqualTo(40905);
        assertThat(body.at("/message").asText()).isEqualTo("Insufficient stock");

        assertThat(batchRepository.findById(small.getId()).orElseThrow().getQuantity())
                .as("失败不得产生部分扣减").isEqualByComparingTo("1");
        assertThat(mealRepository.findById(fx.mealId).orElseThrow().getStatus())
                .as("失败不得把餐食标成 COMPLETED").isEqualTo(MealStatus.PENDING);
        assertThat(consumptionRepository.findByMealId(fx.mealId))
                .as("失败不得留下消耗记录").isEmpty();
    }

    /**
     * F-m 的量纲在<b>扣减侧</b>的落点：库存 {@code 1 kg}、配方要 {@code 500 g} 必须能扣成功。
     *
     * <p>{@code deductFifo} 比较裸数值，若 F 不先换算成库存单位，
     * 「1 kg」与「500 g」会被判成「1 &lt; 500 → 库存不足」而抛 {@code 40905} ——
     * 明明冰箱里有一袋却完不成餐食。
     *
     * <p><b>改哪一行会变红</b>：删掉 {@code MealExecutionService.alignToStockUnit} 里的
     * {@code .divide(stockUnit.toBaseFactor(), 3, HALF_UP)}（即把 500 g 原样传给 kg 批次），
     * 本条会得到 {@code 40905} 而不是 {@code code = 0}。
     */
    @Test
    @DisplayName("F-m：库存 1 kg 可满足 500 g 需求（扣减侧量纲必须先对齐）")
    void kilogramStockSatisfiesGramDemand() throws Exception {
        Fixture fx = newFixture("kg", "500", "g");
        Batch flour = seedBatch(fx.familyId, fx.eggId, "1", Unit.KG, 10);

        JsonNode body = postJson("/api/meals/" + fx.mealId + "/complete", fx.admin, "{}");
        assertThat(body.at("/code").asInt())
                .as("1 kg ≥ 500 g，必须能扣成功（04 §10.1 的量纲规则同样约束扣减侧）：%s", body)
                .isZero();

        assertThat(body.at("/data/consumptions/0/quantity").asText())
                .as("响应的 consumptions 是<b>实际采用的量</b>，用调用方原本的量纲（g）")
                .isEqualTo("500");
        assertThat(batchRepository.findById(flour.getId()).orElseThrow().getQuantity())
                .as("1 kg 扣掉 500 g → 剩 0.5 kg").isEqualByComparingTo("0.5");

        // deducted 也应换算回调用方单位（500 g），而不是 0.5
        assertThat(new BigDecimal(body.at("/data/inventoryUpdates/0/deducted").asText()))
                .isEqualByComparingTo("500");
    }

    // ==================================================================
    // F08 · cancel（§16 #11 / §18 #20）
    // ==================================================================

    /**
     * {@code 04 §16 #11} 与 {@code §18 #20}：{@code CANCELLED} 不扣库存、不产生消耗记录。
     *
     * <p><b>改哪一行会变红</b>：把 {@code MealExecutionService.cancel} 改成也走
     * {@code complete} 的扣减循环，库存与 {@code MealConsumption} 两条断言全红。
     */
    @Test
    @DisplayName("§16 #11 / §18 #20：CANCELLED 不扣库存、不产生 MealConsumption")
    void cancelDoesNotDeductOrRecordConsumption() throws Exception {
        Fixture fx = newFixture("cancel", "2", "pc");
        Batch batch = seedBatch(fx.familyId, fx.eggId, "5", Unit.PC, 5);

        JsonNode body = postJson("/api/meals/" + fx.mealId + "/cancel", fx.admin, "{}");
        assertThat(body.at("/code").asInt()).as("取消失败：%s", body).isZero();
        assertThat(body.at("/data/meal/status").asText()).isEqualTo("CANCELLED");
        assertThat(body.at("/data/inventoryUpdates").isArray())
                .as("取消必须返回空数组（不是 null），前端据此渲染「没有库存变更」").isTrue();
        assertThat(body.at("/data/inventoryUpdates")).isEmpty();

        assertThat(batchRepository.findById(batch.getId()).orElseThrow().getQuantity())
                .as("取消不得扣库存").isEqualByComparingTo("5");
        assertThat(consumptionRepository.findByMealId(fx.mealId))
                .as("取消不得产生任何 MealConsumption（否则 H01 统计虚高）").isEmpty();
        assertThat(mealRepository.findById(fx.mealId).orElseThrow().getStatus())
                .isEqualTo(MealStatus.CANCELLED);

        // 菜单状态随之派生为 CANCELLED（04 §17）
        assertThat(getJson("/api/menus/" + fx.menuId, fx.admin)
                .at("/data/menu/menuStatus").asText())
                .as("04 §17：全 CANCELLED 的菜单派生为 CANCELLED")
                .isEqualTo("CANCELLED");
    }

    /**
     * {@code 04 §17} 的 {@code PARTIAL}：多道菜时「完成 + 取消」混合 → {@code PARTIAL}。
     *
     * <p><b>改哪一行会变红</b>：把 {@code ExecutionCalcEngine.menuStatus} 的
     * {@code if (!hasPending) return PARTIAL} 删掉，会落到 {@code IN_PROGRESS}。
     */
    @Test
    @DisplayName("§17：两道菜一完成一取消 → menuStatus=PARTIAL")
    void mixedFinishedMealsDerivePartial() throws Exception {
        Fixture fx = newFixtureWithTwoMeals("partial", "2", "pc");
        seedBatch(fx.familyId, fx.eggId, "10", Unit.PC, 5);

        assertThat(postJson("/api/meals/" + fx.mealIds.get(0) + "/complete", fx.admin, "{}")
                .at("/code").asInt()).isZero();
        assertThat(getJson("/api/menus/" + fx.menuId, fx.admin)
                .at("/data/menu/menuStatus").asText())
                .as("一道完成一道待做 → IN_PROGRESS（还有待办）")
                .isEqualTo("IN_PROGRESS");

        assertThat(postJson("/api/meals/" + fx.mealIds.get(1) + "/cancel", fx.admin, "{}")
                .at("/code").asInt()).isZero();
        assertThat(getJson("/api/menus/" + fx.menuId, fx.admin)
                .at("/data/menu/menuStatus").asText())
                .as("完成 + 取消混合 → PARTIAL（已无待办，不能再显示「去完成」）")
                .isEqualTo("PARTIAL");
    }

    /**
     * F-k / b7：{@code cancel} 的 {@code 40931} message 覆盖为 {@code "Meal already finished"}。
     *
     * <p>码值不变（不新增错误码），但沿用 {@code "Meal already completed"} 会让
     * 「取消一个已取消的餐食」提示成「已完成」，误导排查。
     *
     * <p><b>改哪一行会变红</b>：把 {@code cancel} 里的
     * {@code new ApiException(ErrorCode.MEAL_ALREADY_COMPLETED, "Meal already finished")}
     * 改成 {@code new ApiException(ErrorCode.MEAL_ALREADY_COMPLETED)}，
     * {@code message} 会变成 {@code "Meal already completed"}。
     */
    @Test
    @DisplayName("F-k：取消已取消的餐食 → 40931 且 message 为 Meal already finished")
    void cancelTwiceReturnsOverriddenMessage() throws Exception {
        Fixture fx = newFixture("cancel2", "2", "pc");

        assertThat(postJson("/api/meals/" + fx.mealId + "/cancel", fx.admin, "{}")
                .at("/code").asInt()).isZero();

        JsonNode again = postJson("/api/meals/" + fx.mealId + "/cancel", fx.admin, "{}");
        assertThat(again.at("/code").asInt()).isEqualTo(40931);
        assertThat(again.at("/message").asText())
                .as("取消侧不得沿用 already completed 的文案").isEqualTo("Meal already finished");
    }

    // ==================================================================
    // F10 · claim
    // ==================================================================

    @Test
    @DisplayName("F10：claim 认领人 = 调用者本人，可覆盖他人认领（抢单语义）")
    void claimAssignsCallerAndAllowsTakeover() throws Exception {
        Fixture fx = newFixture("claim", "2", "pc");

        JsonNode first = postJson("/api/tasks/" + fx.mealId + "/claim", fx.admin, "{}");
        assertThat(first.at("/code").asInt()).as("认领失败：%s", first).isZero();
        assertThat(first.at("/data/meal/assigneeId").asText()).isEqualTo(fx.adminUserId);

        // 另一名成员抢单 → 覆盖为他自己
        JsonNode second = postJson("/api/tasks/" + fx.mealId + "/claim", fx.memberToken, "{}");
        assertThat(second.at("/code").asInt()).isZero();
        assertThat(second.at("/data/meal/assigneeId").asText())
                .as("原型 49 屏是抢单语义，允许覆盖").isEqualTo(fx.memberUserId);

        assertThat(mealRepository.findById(fx.mealId).orElseThrow().getAssigneeId())
                .isEqualTo(fx.memberUserId);
    }

    // ==================================================================
    // §16 #14 · 跨家庭
    // ==================================================================

    @Test
    @DisplayName("§16 #14：跨家庭的 meal / menu 一律 40301（不返回 404）")
    void crossFamilyMealAndMenuReturn40301() throws Exception {
        Fixture fx = newFixture("sec", "2", "pc");
        Fixture other = newFixture("sec2", "2", "pc");
        seedBatch(fx.familyId, fx.eggId, "10", Unit.PC, 5);

        assertThat(getJsonAny("/api/menus/" + fx.menuId, other.admin).at("/code").asInt())
                .isEqualTo(40301);
        assertThat(postJson("/api/meals/" + fx.mealId + "/complete", other.admin, "{}")
                .at("/code").asInt()).isEqualTo(40301);
        assertThat(postJson("/api/meals/" + fx.mealId + "/cancel", other.admin, "{}")
                .at("/code").asInt()).isEqualTo(40301);
        assertThat(postJson("/api/tasks/" + fx.mealId + "/claim", other.admin, "{}")
                .at("/code").asInt()).isEqualTo(40301);

        // 不存在的 ID 也是 40301（避免用响应差异枚举他人数据）
        assertThat(postJson("/api/meals/m_does_not_exist/complete", other.admin, "{}")
                .at("/code").asInt()).isEqualTo(40301);

        // 确认跨家庭操作真的没有产生副作用
        assertThat(mealRepository.findById(fx.mealId).orElseThrow().getStatus())
                .isEqualTo(MealStatus.PENDING);
    }

    // ==================================================================
    // 夹具
    // ==================================================================

    private record Fixture(String admin, String adminUserId, String memberToken, String memberUserId,
                           String familyId, String recipeId, String cycleId, String menuId,
                           String mealId, List<String> mealIds, String eggId) {
    }

    private Fixture newFixture(String prefix, String quantity, String unit) throws Exception {
        return buildFixture(prefix, quantity, unit, 1);
    }

    private Fixture newFixtureWithTwoMeals(String prefix, String quantity, String unit) throws Exception {
        return buildFixture(prefix, quantity, unit, 2);
    }

    /**
     * 完整链路：注册 → 建家 → 加成员 → 建菜 → 建周期 → 投票 → 结算 → 确认。
     *
     * <p>{@code meals} 控制菜单里有几道菜。<b>每道菜必须是不同的 recipeId</b>：
     * {@code DecisionService.confirm} 会对 {@code recipeIds} 去重，
     * 传两次同一个 ID 只会得到一道菜。
     */
    private Fixture buildFixture(String prefix, String quantity, String unit, int meals)
            throws Exception {
        String admin = registerAdminToken(prefix);
        String adminId = adminUserId(admin);
        String familyId = getJson("/api/families/current", admin).at("/data/family/id").asText();
        String memberToken = createMemberInFamily(admin);
        String memberId = adminUserId(memberToken);

        Ingredient ingredient = resolveIngredient(unit);

        int mealCount = Math.max(1, meals);
        List<String> recipeIds = new java.util.ArrayList<>();
        for (int i = 0; i < mealCount; i++) {
            recipeIds.add(createRecipe(admin, "E Dish " + prefix + " #" + i,
                    ingredient.getId(), quantity, unit));
        }
        String recipeId = recipeIds.get(0);

        String cycleId = createCycle(admin, recipeIds, List.of(adminId, memberId));
        postJson("/api/decisions/" + cycleId + "/publish", admin, "{}");
        // 只对第一道菜投票：consensus 只需要 >=2 人投过 WANT 就能结算
        postJson("/api/decisions/" + cycleId + "/votes", admin,
                "{\"votes\":[{\"recipeId\":\"" + recipeId + "\",\"choice\":\"WANT\"}]}");
        postJson("/api/decisions/" + cycleId + "/votes", memberToken,
                "{\"votes\":[{\"recipeId\":\"" + recipeId + "\",\"choice\":\"WANT\"}]}");
        assertThat(postJson("/api/decisions/" + cycleId + "/settle", admin, "{}")
                .at("/code").asInt()).isZero();

        JsonNode confirmed = postJson("/api/decisions/" + cycleId + "/confirm", admin,
                "{\"recipeIds\":[" + joinQuoted(recipeIds) + "]}");
        assertThat(confirmed.at("/code").asInt()).as("确认失败：%s", confirmed).isZero();

        String menuId = confirmed.at("/data/menu/id").asText();
        List<String> mealIds = new java.util.ArrayList<>();
        for (JsonNode meal : confirmed.at("/data/menu/meals")) {
            mealIds.add(meal.get("id").asText());
        }
        assertThat(mealIds).as("菜单必须含 %s 道菜", mealCount).hasSize(mealCount);

        return new Fixture(admin, adminId, memberToken, memberId, familyId, recipeId,
                cycleId, menuId, mealIds.get(0), List.copyOf(mealIds), ingredient.getId());
    }

    private static String joinQuoted(List<String> values) {
        return "\"" + String.join("\",\"", values) + "\"";
    }

    /**
     * 按维度挑一个<b>演示种子已有的</b>食材（不新建全局主数据，避免污染其它用例）：
     * 质量用 Rice（{@code g}）、体积用 Milk（{@code ml}）、计数用 Egg（{@code pc}）。
     */
    private Ingredient resolveIngredient(String unit) {
        String name = switch (unit.toLowerCase()) {
            case "kg", "g" -> "rice";
            case "l", "ml" -> "milk";
            default -> "egg";
        };
        return ingredientRepository.findByNormalizedName(name)
                .orElseThrow(() -> new IllegalStateException("演示种子必须含食材 " + name));
    }

    private Batch seedBatch(String familyId, String ingredientId, String qty, Unit unit,
                            int expiryOffsetDays) {
        Batch batch = new Batch(familyId, ingredientId, new BigDecimal(qty), unit,
                LocalDate.now().plusDays(expiryOffsetDays), StorageLocation.FRIDGE,
                BatchSource.MANUAL);
        batch.setState(BatchState.ACTIVE);
        return batchRepository.save(batch);
    }

    /** 该食材全部可用批次之和（基准单位按批次自身单位乘出来）。 */
    private BigDecimal batchQuantity(String familyId, String ingredientId) {
        BigDecimal total = BigDecimal.ZERO;
        for (Batch batch : batchRepository.findByFamilyIdAndIngredientId(familyId, ingredientId)) {
            if (batch.getState() != BatchState.ACTIVE) {
                continue;
            }
            total = total.add(batch.getQuantity().multiply(batch.getUnit().toBaseFactor()));
        }
        return total;
    }

    // ---------------------------- HTTP 辅助 ----------------------------

    private String registerAdminToken(String prefix) throws Exception {
        String email = prefix + "." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@etest.local";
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
                + "@etest.local";
        JsonNode registered = postJson("/api/auth/register", null,
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"Member\"}");
        assertThat(registered.at("/code").asInt()).isZero();
        String token = registered.at("/data/token").asText();
        assertThat(postJson("/api/families/join", token,
                "{\"inviteCode\":\"" + inviteCode + "\"}").at("/code").asInt()).isZero();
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
        JsonNode body = postJson("/api/decisions", token, """
                {"recipeIds":[%s],"memberIds":[%s],"targetDate":"%s","mealType":"DINNER",
                 "deadline":"%s"}
                """.formatted(joinQuoted(recipeIds), joinQuoted(memberIds),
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
}
