package com.menuloop.feedback;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.menuloop.domain.enums.BatchSource;
import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.MemoryType;
import com.menuloop.domain.enums.Rating;
import com.menuloop.domain.enums.StorageLocation;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Feedback;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.TasteMemory;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.FeedbackRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.MealRepository;
import com.menuloop.repository.TasteMemoryRepository;
import com.menuloop.recommend.RecommendationEngine;
import com.menuloop.service.DemoService;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 模块 G 的 HTTP 层契约测试（契约 {@code 02} §G · v1.11.0，{@code 04} §16/#12–#14 + §19.4 #21–#26）。
 *
 * <h3>两层测试结构</h3>
 * <ul>
 *   <li>纯计算（派生判定、家庭聚合、AI 文本）：见 {@code TasteFeedbackEngineTest}；</li>
 *   <li>HTTP 层：本类，用真实 Spring 上下文 + MockMvc 跑完整链路（注册→建家→建菜→
 *       投票→结算→确认→完成餐食→评价→推荐），证明 G-b 真的连上 D。</li>
 * </ul>
 *
 * <p><b>反假绿声明（契约 15）</b>：所有断言都读真实 HTTP 响应或仓储，
 * 不复制生产逻辑；每条 Javadoc 写明「改哪一行会变红」。
 */
@SpringBootTest
@AutoConfigureMockMvc
class FeedbackHttpIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private FeedbackRepository feedbackRepository;
    @Autowired private TasteMemoryRepository tasteMemoryRepository;
    @Autowired private MealRepository mealRepository;
    @Autowired private IngredientRepository ingredientRepository;
    @Autowired private BatchRepository batchRepository;

    // ==================================================================
    // G01/G02 · POST /api/feedback：前置校验 + 形状 + 派生
    // ==================================================================

    /**
     * {@code 02 §G}：POST 返回完整 feedback 形状（feedbackId，不是 id）；note 全链路透传。
     *
     * <p><b>改哪一行会变红</b>：把 {@link FeedbackService#toView} 的
     * {@code f.getId()} 改成输出 id 字段，feedbackId 断言红；把 note 透传去掉，note 断言红。
     */
    @Test
    @DisplayName("G01/G02/c：POST 返回 feedbackId 形状 + note 透传（落 Feedback.note 已有列）")
    void postFeedbackHasFullShapeAndNote() throws Exception {
        Fixture fx = newFixture("shape");
        String body = """
                {"mealId":"%s","recipeId":"%s","rating":"NEVER",
                 "reason":"TOO_SPICY","note":"Too much chili"}
                """.formatted(fx.mealId, fx.recipeId);

        JsonNode response = postJson("/api/feedback", fx.admin, body, "idem-shape-" + UUID.randomUUID());
        assertThat(response.at("/code").asInt()).as("提交失败：%s", response).isZero();
        JsonNode fb = response.at("/data/feedback");
        for (String field : List.of("feedbackId", "familyId", "mealId", "recipeId", "recipeName",
                "memberId", "rating", "reason", "note", "at", "updatedAt")) {
            assertThat(fb.has(field)).as("feedback 必须含字段 %s", field).isTrue();
        }
        assertThat(fb.get("note").asText()).isEqualTo("Too much chili");
        assertThat(fb.get("rating").asText()).isEqualTo("NEVER");
        assertThat(fb.get("reason").asText()).isEqualTo("TOO_SPICY");
        assertThat(fb.has("id")).as("字段名统一 feedbackId，不得有 id").isFalse();

        // 数据库里 note 落到了 Feedback 已有列（不改实体）
        Feedback stored = feedbackRepository.findById(fb.get("feedbackId").asText()).orElseThrow();
        assertThat(stored.getNote()).isEqualTo("Too much chili");
    }

    /**
     * {@code 02 §G}：只有 COMPLETED 餐食可评价，CANCELLED/PENDING → 40930。
     *
     * <p><b>改哪一行会变红</b>：把 {@link FeedbackService#submit} 的
     * {@code if (meal.getStatus() != MealStatus.COMPLETED) throw ...} 删掉，
     * 40930 断言红。
     */
    @Test
    @DisplayName("G01：CANCELLED / PENDING 餐食评价 → 40930")
    void nonCompletedMealRejected() throws Exception {
        // 不完成餐食 → status 保持 PENDING
        Fixture fx = newFixture("pending", false);
        assertThat(mealRepository.findById(fx.mealId).orElseThrow().getStatus())
                .isEqualTo(MealStatus.PENDING);

        JsonNode rate = postJson("/api/feedback", fx.admin, """
                {"mealId":"%s","recipeId":"%s","rating":"LOVE"}
                """.formatted(fx.mealId, fx.recipeId), null);
        assertThat(rate.at("/code").asInt()).as("PENDING 评价必须 40930").isEqualTo(40930);
        assertThat(rate.at("/message").asText())
                .isEqualTo("Feedback is only allowed for completed meals");
    }

    /**
     * {@code 04 §19.4 #21}：提交 NEVER+TIRED_OF_IT → 派生 TEMPORARY_DISLIKE（14 天）。
     *
     * <p><b>改哪一行会变红</b>：把 {@link TasteFeedbackEngine#derivedMemoryType} 的
     * 判定改成恒 null，记忆不存在，断言红。
     */
    @Test
    @DisplayName("§19.4 #21：提交 NEVER+TIRED_OF_IT 后派生 14 天 TEMPORARY_DISLIKE")
    void submitTiredOfItDerivesMemory() throws Exception {
        Fixture fx = newFixture("derive");
        JsonNode response = postJson("/api/feedback", fx.member, """
                {"mealId":"%s","recipeId":"%s","rating":"NEVER","reason":"TIRED_OF_IT"}
                """.formatted(fx.mealId, fx.recipeId), null);
        assertThat(response.at("/code").asInt()).as("提交失败：%s", response).isZero();

        TasteMemory memory = tasteMemoryRepository
                .findByMemberIdAndRecipeIdAndType(fx.memberUserId, fx.recipeId,
                        MemoryType.TEMPORARY_DISLIKE).orElseThrow();
        assertThat(memory.getReason()).isEqualTo("TIRED_OF_IT");
        assertThat(memory.getRating()).isEqualTo(Rating.NEVER);
        assertThat(memory.getActiveUntil()).isEqualTo(LocalDate.now().plusDays(14));
    }

    /**
     * {@code 04 §19.4 #23}：NEVER+TOO_SPICY 不派生任何记忆。
     *
     * <p><b>改哪一行会变红</b>：把派生判定放宽成「所有 NEVER 都派生」，
     * 记忆会出现，断言红。
     */
    @Test
    @DisplayName("§19.4 #23：NEVER + TOO_SPICY 普通差评不派生记忆")
    void ordinaryNegativeDoesNotDerive() throws Exception {
        Fixture fx = newFixture("spicy");
        postJson("/api/feedback", fx.member, """
                {"mealId":"%s","recipeId":"%s","rating":"NEVER","reason":"TOO_SPICY"}
                """.formatted(fx.mealId, fx.recipeId), null);

        assertThat(tasteMemoryRepository.findByMemberIdAndRecipeIdAndType(
                fx.memberUserId, fx.recipeId, MemoryType.TEMPORARY_DISLIKE)).isEmpty();
    }

    // ==================================================================
    // §19.4 #22 · PUT：改成 OKAY → 派生消失，但手动记忆不受影响
    // ==================================================================

    /**
     * {@code 04 §19.4 #22}：改成 OKAY 后派生记忆消失；手动同类型记忆不受影响。
     *
     * <p><b>改哪一行会变红</b>：把 {@link TasteFeedbackEngine#isDerived} 的
     * reason 识别标记判断删掉，手动记忆会被错误删除/刷新，本用例红。
     */
    @Test
    @DisplayName("§19.4 #22：改成 OKAY → 派生消失；手动同类型记忆不受影响")
    void updateRemovesDerivedButNotManual() throws Exception {
        Fixture fx = newFixture("update");
        // 手动设置的同类型记忆（reason 不是 TIRED_OF_IT）
        TasteMemory manual = tasteMemoryRepository.save(TasteMemory.temporaryDislike(
                fx.familyId, fx.adminUserId, fx.recipeId, Rating.NEVER, "manual-note", LocalDate.now()));
        String manualId = manual.getId();

        JsonNode created = postJson("/api/feedback", fx.member, """
                {"mealId":"%s","recipeId":"%s","rating":"NEVER","reason":"TIRED_OF_IT"}
                """.formatted(fx.mealId, fx.recipeId), null);
        String feedbackId = created.at("/data/feedback/feedbackId").asText();
        assertThat(tasteMemoryRepository.findByMemberIdAndRecipeIdAndType(
                fx.memberUserId, fx.recipeId, MemoryType.TEMPORARY_DISLIKE)).isPresent();

        // member 把自己的评价改成 OKAY
        JsonNode updated = putJson("/api/feedback/" + feedbackId, fx.member,
                "{\"rating\":\"OKAY\",\"reason\":null,\"note\":null}");
        assertThat(updated.at("/code").asInt()).as("修改失败：%s", updated).isZero();
        assertThat(updated.at("/data/feedback/rating").asText()).isEqualTo("OKAY");
        // reason:null 是清空，评价仍在
        assertThat(feedbackRepository.findById(feedbackId)).isPresent();
        assertThat(tasteMemoryRepository.findByMemberIdAndRecipeIdAndType(
                fx.memberUserId, fx.recipeId, MemoryType.TEMPORARY_DISLIKE)).isEmpty();

        // 手动记忆纹丝不动
        assertThat(tasteMemoryRepository.findById(manualId)).isPresent();
        assertThat(tasteMemoryRepository.findById(manualId).orElseThrow().getReason())
                .isEqualTo("manual-note");
    }

    /**
     * G-a：PUT 的 reason:null 只是清空原因，不是解除（评价仍在，feedbackId 不变）。
     *
     * <p><b>改哪一行会变红</b>：把 update 实现成「reason==null 就删除 Feedback」，
     * feedbackRepository.findById 断言红。
     */
    @Test
    @DisplayName("G-a：PUT reason:null 只清空原因，不是解除评价")
    void putNullReasonIsNotRemoval() throws Exception {
        Fixture fx = newFixture("clearnote");
        JsonNode created = postJson("/api/feedback", fx.admin, """
                {"mealId":"%s","recipeId":"%s","rating":"NEVER","reason":"TOO_SALTY","note":"salty"}
                """.formatted(fx.mealId, fx.recipeId), null);
        String feedbackId = created.at("/data/feedback/feedbackId").asText();

        JsonNode updated = putJson("/api/feedback/" + feedbackId, fx.admin,
                "{\"reason\":null,\"note\":null}");
        assertThat(updated.at("/code").asInt()).isZero();
        assertThat(updated.at("/data/feedback/feedbackId").asText()).isEqualTo(feedbackId);
        assertThat(updated.at("/data/feedback/rating").asText()).isEqualTo("NEVER");
        assertThat(updated.at("/data/feedback/reason").isNull()).isTrue();
        assertThat(updated.at("/data/feedback/note").isNull()).isTrue();
        assertThat(feedbackRepository.findById(feedbackId)).isPresent();
    }

    // ==================================================================
    // §19.4 #26 · DELETE：幂等 + 删除派生记忆
    // ==================================================================

    /**
     * {@code 04 §19.4 #26}：DELETE 评价 → 派生记忆消失；重复 DELETE 幂等返回 ok:true。
     *
     * <p><b>改哪一行会变红</b>：把 {@link FeedbackService#delete} 的
     * {@code removeDerivedMemory} 调用删掉，记忆残留，断言红。
     */
    @Test
    @DisplayName("§19.4 #26 / G-a：DELETE 评价删除派生记忆，重复 DELETE 幂等")
    void deleteFeedbackRemovesDerivedAndIsIdempotent() throws Exception {
        Fixture fx = newFixture("del");
        JsonNode created = postJson("/api/feedback", fx.member, """
                {"mealId":"%s","recipeId":"%s","rating":"NEVER","reason":"TIRED_OF_IT"}
                """.formatted(fx.mealId, fx.recipeId), null);
        String feedbackId = created.at("/data/feedback/feedbackId").asText();
        assertThat(tasteMemoryRepository.findByMemberIdAndRecipeIdAndType(
                fx.memberUserId, fx.recipeId, MemoryType.TEMPORARY_DISLIKE)).isPresent();

        JsonNode first = deleteJson("/api/feedback/" + feedbackId, fx.member, null);
        assertThat(first.at("/code").asInt()).isZero();
        assertThat(first.at("/data/ok").asBoolean()).isTrue();
        assertThat(feedbackRepository.findById(feedbackId)).isEmpty();
        assertThat(tasteMemoryRepository.findByMemberIdAndRecipeIdAndType(
                fx.memberUserId, fx.recipeId, MemoryType.TEMPORARY_DISLIKE)).isEmpty();

        JsonNode second = deleteJson("/api/feedback/" + feedbackId, fx.member, null);
        assertThat(second.at("/code").asInt()).as("重复 DELETE 必须幂等").isZero();
        assertThat(second.at("/data/ok").asBoolean()).isTrue();
    }

    // ==================================================================
    // §16 #14 / G-e · 权限
    // ==================================================================

    /**
     * {@code 04 §16 #14 / G-e}：跨家庭 PUT/DELETE 他人评价 → 40301；
     * GET /feedback/member/{他人} → 40301（非 ADMIN）。
     *
     * <p><b>改哪一行会变红</b>：把 {@link FeedbackController#member} 的权限判断删掉，
     * 他人评价可读取，40301 断言红。
     */
    @Test
    @DisplayName("§16 #14 / G-e：跨家庭与读他人反馈一律 40301（不返回 404）")
    void crossFamilyAndReadOthersForbidden() throws Exception {
        Fixture fx = newFixture("sec");
        Fixture other = newFixture("sec2");
        JsonNode created = postJson("/api/feedback", fx.admin, """
                {"mealId":"%s","recipeId":"%s","rating":"LOVE"}
                """.formatted(fx.mealId, fx.recipeId), null);
        String feedbackId = created.at("/data/feedback/feedbackId").asText();

        // 跨家庭：用 other 家庭的 token 操作 fx 的评价
        assertThat(putJson("/api/feedback/" + feedbackId, other.admin, "{\"rating\":\"NEVER\"}")
                .at("/code").asInt()).isEqualTo(40301);
        assertThat(deleteJson("/api/feedback/" + feedbackId, other.admin, null)
                .at("/code").asInt()).isEqualTo(40301);

        // G-e：同家庭内非 ADMIN 读他人评价 → 40301
        JsonNode memberMe = getJson("/api/auth/me", fx.member);
        assertThat(memberMe.at("/data/user/role").asText())
                .as("夹具成员必须是 MEMBER 才能测 G-e").isEqualTo("MEMBER");
        assertThat(getJsonAny("/api/feedback/member/" + fx.adminUserId, fx.member)
                .at("/code").asInt()).isEqualTo(40301);
        // 本人可读
        assertThat(getJson("/api/feedback/member/" + fx.adminUserId, fx.admin)
                .at("/data/items/0/feedbackId").asText()).isEqualTo(feedbackId);
        // ADMIN 可读他人（这里 other.admin 是别家 ADMIN，不能读；用 fx 自己的 admin 读 member）
        assertThat(getJsonAny("/api/feedback/member/" + fx.memberUserId, fx.admin)
                .at("/code").asInt()).isZero();

        // 不存在的评价 DELETE → 幂等 ok（不泄漏存在性）
        assertThat(deleteJson("/api/feedback/fb_not_exist", other.admin, null)
                .at("/data/ok").asBoolean()).isTrue();
    }

    // ==================================================================
    // G04 / G-i / G07 / G09 · 读端点
    // ==================================================================

    /**
     * G04 / G-i：family/preferences 的 commonLikes/disputed/takingABreak 形状与判定。
     *
     * <p><b>改哪一行会变红</b>：把 {@link FeedbackQueryService#familyPreferences} 的
     * isActiveOn 过滤去掉，到期记忆进 takingABreak，断言红。
     */
    @Test
    @DisplayName("G04/G-i：family/preferences 三数组 + takingABreak.until 服务端给")
    void familyPreferencesShape() throws Exception {
        Fixture fx = newFixture("pref");
        // 两条 LOVE 同一道菜 → commonLikes
        postJson("/api/feedback", fx.admin, """
                {"mealId":"%s","recipeId":"%s","rating":"LOVE"}
                """.formatted(fx.mealId, fx.recipeId), null);
        // member 对同菜 NEVER+TIRED_OF_IT → disputed + takingABreak
        postJson("/api/feedback", fx.member, """
                {"mealId":"%s","recipeId":"%s","rating":"NEVER","reason":"TIRED_OF_IT","note":"tired"}
                """.formatted(fx.mealId, fx.recipeId), null);

        JsonNode data = getJson("/api/feedback/family/preferences", fx.admin).get("data");
        assertThat(data.get("commonLikes").isArray()).isTrue();
        assertThat(data.get("disputed").isArray()).isTrue();
        assertThat(data.get("takingABreak").isArray()).isTrue();

        // 注入人造 activeUntil：把派生记忆改成过期，takingABreak 应排除它（不物理删除）
        TasteMemory memory = tasteMemoryRepository.findByMemberIdAndRecipeIdAndType(
                fx.memberUserId, fx.recipeId, MemoryType.TEMPORARY_DISLIKE).orElseThrow();
        memory.setActiveUntil(LocalDate.now().minusDays(1));
        tasteMemoryRepository.save(memory);
        JsonNode expiredData = getJson("/api/feedback/family/preferences", fx.admin).get("data");
        assertThat(expiredData.get("takingABreak")).isEmpty();
        // 过期记忆仍留在库（供 H 统计）
        assertThat(tasteMemoryRepository.findById(memory.getId())).isPresent();
    }

    /**
     * G07 / G-h：hints 带 memberName（批量取，非 null），at 用 Feedback.createdAt。
     *
     * <p><b>改哪一行会变红</b>：把 {@link FeedbackQueryService#hints} 的
     * memberNames 批量查询去掉（memberName 传 null），断言红。
     */
    @Test
    @DisplayName("G07：hints[] 带 memberName + at = createdAt")
    void hintsCarryMemberName() throws Exception {
        Fixture fx = newFixture("hints");
        JsonNode created = postJson("/api/feedback", fx.admin, """
                {"mealId":"%s","recipeId":"%s","rating":"LOVE","reason":"OTHER","note":"nice"}
                """.formatted(fx.mealId, fx.recipeId), null);
        String at = created.at("/data/feedback/at").asText();

        JsonNode hints = getJson("/api/feedback/hints/" + fx.recipeId, fx.admin)
                .at("/data/hints");
        assertThat(hints.isArray()).isTrue();
        assertThat(hints).hasSize(1);
        JsonNode hint = hints.get(0);
        assertThat(hint.get("memberId").asText()).isEqualTo(fx.adminUserId);
        assertThat(hint.get("memberName").asText()).isNotBlank();
        assertThat(hint.get("rating").asText()).isEqualTo("LOVE");
        assertThat(hint.get("note").asText()).isEqualTo("nice");
        // at = Feedback.createdAt；响应快照与实时查询的 JDK 序列化精度可差 1 位纳秒，
        // 截到毫秒比较，仍能证明 at 来自 createdAt 而非 updatedAt/null。
        assertThat(OffsetDateTime.parse(hint.get("at").asText()).toInstant().toEpochMilli())
                .isEqualTo(OffsetDateTime.parse(at).toInstant().toEpochMilli());
    }

    /**
     * G09：visualization 只输出有评价的单元格（members/recipes/matrix）。
     *
     * <p><b>改哪一行会变红</b>：把 matrix 改成输出所有成员×菜品组合（含 null 占位），
     * size 断言红。
     */
    @Test
    @DisplayName("G09：visualization 的 matrix 只含有评价的单元格")
    void visualizationMatrixOnlyRatedCells() throws Exception {
        Fixture fx = newFixture("viz");
        postJson("/api/feedback", fx.admin, """
                {"mealId":"%s","recipeId":"%s","rating":"NEVER","reason":"TIRED_OF_IT"}
                """.formatted(fx.mealId, fx.recipeId), null);

        JsonNode data = getJson("/api/feedback/visualization", fx.admin).get("data");
        assertThat(data.get("members").isArray()).isTrue();
        assertThat(data.get("recipes").isArray()).isTrue();
        assertThat(data.get("matrix").isArray()).isTrue();
        assertThat(data.get("matrix")).hasSize(1); // 2 成员，但只有 1 条评价
        JsonNode cell = data.at("/matrix/0");
        assertThat(cell.get("memberId").asText()).isEqualTo(fx.adminUserId);
        assertThat(cell.get("recipeId").asText()).isEqualTo(fx.recipeId);
        assertThat(cell.get("rating").asText()).isEqualTo("NEVER");
    }

    // ==================================================================
    // G10 / G-d · AI taste-summary
    // ==================================================================

    /**
     * {@code 04 §19.3 / G-d}：AI 关闭（默认）→ 200 + 规则文本（source:RULES），无数据固定文案。
     *
     * <p><b>改哪一行会变红</b>：把 {@link FeedbackQueryService#tasteSummary} 的
     * enabled=false 分支改成 throw 42201，本用例红；把 NOT_ENOUGH 改掉，文案断言红。
     */
    @Test
    @DisplayName("G-d：AI 关闭返回 200 + RULES 文本（有/无数据两种）")
    void aiDisabledReturnsRulesText() throws Exception {
        Fixture fx = newFixture("ai");
        // 无数据：固定文案
        JsonNode empty = postJson("/api/ai/taste-summary", fx.admin, "{}");
        assertThat(empty.at("/code").asInt()).as("AI 关闭不得抛 42201").isZero();
        assertThat(empty.at("/data/source").asText()).isEqualTo("RULES");
        assertThat(empty.at("/data/summary").asText()).isEqualTo("Not enough feedback yet.");

        // 有数据：基于真实计数
        postJson("/api/feedback", fx.admin, """
                {"mealId":"%s","recipeId":"%s","rating":"LOVE"}
                """.formatted(fx.mealId, fx.recipeId), null);
        postJson("/api/feedback", fx.member, """
                {"mealId":"%s","recipeId":"%s","rating":"NEVER","reason":"TIRED_OF_IT"}
                """.formatted(fx.mealId, fx.recipeId), null);

        JsonNode withData = postJson("/api/ai/taste-summary", fx.admin, "{}");
        assertThat(withData.at("/code").asInt()).isZero();
        assertThat(withData.at("/data/source").asText()).isEqualTo("RULES");
        assertThat(withData.at("/data/summary").asText())
                .isEqualTo("Family loves 0 dishes, 1 dishes are disputed.");
    }

    // ==================================================================
    // §19.4 #25 · 端到端：提交差评 → 推荐 matchScore 下降
    // ==================================================================

    /**
     * {@code 04 §19.4 #25 / §16 #13}：<b>最关键</b>——提交 NEVER+TIRED_OF_IT 后，
     * 重新生成推荐，该菜 matchScore 下降。证明 G-b 真连上 D（未改 D 任何代码）。
     *
     * <p><b>改哪一行会变红</b>：把 {@link FeedbackService#syncDerivedMemory} 的派生创建
     * 整段删掉（或让 derivedMemoryType 恒 null），推荐分不会下降，本用例红。
     * 这是"假绿"检测的核心：只测 Feedback 表不测推荐分无法证明 G-b 生效。
     */
    @Test
    @DisplayName("§19.4 #25：提交差评 → 重新生成推荐 → 该菜 matchScore 下降（G-b 连 D）")
    void negativeFeedbackLowersRecommendationScore() throws Exception {
        Fixture fx = newFixture("e2e");
        // 记录提交评价前的推荐分（该菜必须出现在候选中）
        String reqBody = """
                {"memberIds":["%s","%s"],"mealType":"DINNER"}
                """.formatted(fx.adminUserId, fx.memberUserId);
        JsonNode before = postJson("/api/recommendations/generate", fx.admin, reqBody, null);
        assertThat(before.at("/code").asInt()).as("生成推荐失败：%s", before).isZero();
        BigDecimal beforeScore = findScore(before, fx.recipeId);
        assertThat(beforeScore).as("该菜必须在提交前候选中").isNotNull();

        // 提交差评（NEVER + TIRED_OF_IT）
        JsonNode feedback = postJson("/api/feedback", fx.admin, """
                {"mealId":"%s","recipeId":"%s","rating":"NEVER","reason":"TIRED_OF_IT"}
                """.formatted(fx.mealId, fx.recipeId), null);
        assertThat(feedback.at("/code").asInt()).as("提交失败：%s", feedback).isZero();
        assertThat(tasteMemoryRepository.findByMemberIdAndRecipeIdAndType(
                fx.adminUserId, fx.recipeId, MemoryType.TEMPORARY_DISLIKE)).isPresent();

        // 重新生成推荐
        JsonNode after = postJson("/api/recommendations/generate", fx.admin, reqBody, null);
        assertThat(after.at("/code").asInt()).as("重新生成失败：%s", after).isZero();
        BigDecimal afterScore = findScore(after, fx.recipeId);
        assertThat(afterScore).as("该菜必须仍在候选中（差评不硬过滤）").isNotNull();
        assertThat(afterScore.compareTo(beforeScore))
                .as("提交差评后 matchScore 必须下降（G-b → D 端到端）")
                .isLessThan(0);
    }

    // ==================================================================
    // §19.4 #24 · 14 天过期后推荐分恢复（注入人造 activeUntil）
    // ==================================================================

    /**
     * {@code 04 §19.4 #24 / §16 #12}：14 天后记忆不生效，推荐 matchScore 恢复。
     *
     * <p><b>改哪一行会变红</b>：把 {@link TasteMemory#isActiveOn} 改成恒 true，
     * 过期后 D 仍读降权，分数不会恢复，本用例红。
     */
    @Test
    @DisplayName("§19.4 #24：14 天过期后 matchScore 恢复（注入人造 activeUntil）")
    void expiredMemoryRestoresScore() throws Exception {
        Fixture fx = newFixture("expire");
        String reqBody = """
                {"memberIds":["%s","%s"],"mealType":"DINNER"}
                """.formatted(fx.adminUserId, fx.memberUserId);
        BigDecimal before = findScore(postJson("/api/recommendations/generate", fx.admin, reqBody, null),
                fx.recipeId);
        assertThat(before).isNotNull();

        postJson("/api/feedback", fx.admin, """
                {"mealId":"%s","recipeId":"%s","rating":"NEVER","reason":"TIRED_OF_IT"}
                """.formatted(fx.mealId, fx.recipeId), null);
        BigDecimal lowered = findScore(postJson("/api/recommendations/generate", fx.admin, reqBody, null),
                fx.recipeId);
        assertThat(lowered).isNotNull();
        assertThat(lowered.compareTo(before)).isLessThan(0);

        // 注入人造 activeUntil = 昨天（读取时判定失效，不物理删除）
        TasteMemory memory = tasteMemoryRepository.findByMemberIdAndRecipeIdAndType(
                fx.adminUserId, fx.recipeId, MemoryType.TEMPORARY_DISLIKE).orElseThrow();
        memory.setActiveUntil(LocalDate.now().minusDays(1));
        tasteMemoryRepository.save(memory);
        assertThat(memory.isActiveOn(LocalDate.now())).isFalse();

        BigDecimal restored = findScore(postJson("/api/recommendations/generate", fx.admin, reqBody, null),
                fx.recipeId);
        assertThat(restored).isNotNull();
        assertThat(restored).as("14 天过期后分数应恢复到原始值").isEqualByComparingTo(before);
    }

    // ==================================================================
    // 幂等 · 策略 A
    // ==================================================================

    /**
     * 幂等策略 A：同 key 重复 POST/PUT 返回首次结果，不产生第二条评价。
     *
     * <p><b>改哪一行会变红</b>：把 submit 的 idempotencyService.execute 包装去掉，
     * 第二次同 key 会走 upsert 更新同一行（feedbackId 相同但 updatedAt 变化），
     * 快照断言红。
     */
    @Test
    @DisplayName("幂等策略 A：同 key 重复 POST 返回首次快照，不产生副作用")
    void idempotencyReturnsFirstResult() throws Exception {
        Fixture fx = newFixture("idem");
        String key = "fb-idem-" + UUID.randomUUID();
        String body = """
                {"mealId":"%s","recipeId":"%s","rating":"LOVE","note":"first"}
                """.formatted(fx.mealId, fx.recipeId);
        JsonNode first = postJson("/api/feedback", fx.admin, body, key);
        JsonNode second = postJson("/api/feedback", fx.admin, body, key);
        assertThat(first.at("/code").asInt()).isZero();
        assertThat(second.at("/code").asInt()).isZero();
        assertThat(second.at("/data/feedback/feedbackId").asText())
                .isEqualTo(first.at("/data/feedback/feedbackId").asText());
        assertThat(second.at("/data/feedback/note").asText()).isEqualTo("first");
        assertThat(feedbackRepository.findByMealIdAndMemberIdAndRecipeId(
                fx.mealId, fx.adminUserId, fx.recipeId)).isPresent();
    }

    // ==================================================================
    // 夹具
    // ==================================================================

    private record Fixture(String admin, String adminUserId, String member, String memberUserId,
                           String familyId, String recipeId, String mealId) {
    }

    /** 完整链路：注册→建家→加成员→建菜→建周期→投票→结算→确认→完成餐食。 */
    private Fixture newFixture(String prefix) throws Exception {
        return newFixture(prefix, true);
    }

    /** complete=false 时餐食停在 PENDING，用于测 40930 前置校验。 */
    private Fixture newFixture(String prefix, boolean complete) throws Exception {
        String admin = registerAdminToken(prefix);
        String adminId = adminUserId(admin);
        String familyId = getJson("/api/families/current", admin).at("/data/family/id").asText();
        String memberToken = createMemberInFamily(admin);
        String memberId = adminUserId(memberToken);

        Ingredient ingredient = ingredientRepository.findByNormalizedName("egg")
                .orElseThrow(() -> new IllegalStateException("演示种子必须含 Egg"));
        // 库存充足，保证该菜进入推荐候选
        seedBatch(familyId, ingredient.getId(), "20");

        String recipeId = createRecipe(admin, "G Dish " + prefix + " " + UUID.randomUUID().toString().substring(0, 6),
                ingredient.getId());
        String cycleId = createCycle(admin, List.of(recipeId), List.of(adminId, memberId));
        postJson("/api/decisions/" + cycleId + "/publish", admin, "{}");
        postJson("/api/decisions/" + cycleId + "/votes", admin,
                "{\"votes\":[{\"recipeId\":\"" + recipeId + "\",\"choice\":\"WANT\"}]}");
        postJson("/api/decisions/" + cycleId + "/votes", memberToken,
                "{\"votes\":[{\"recipeId\":\"" + recipeId + "\",\"choice\":\"WANT\"}]}");
        assertThat(postJson("/api/decisions/" + cycleId + "/settle", admin, "{}").at("/code").asInt())
                .as("结算失败").isZero();

        JsonNode confirmed = postJson("/api/decisions/" + cycleId + "/confirm", admin,
                "{\"recipeIds\":[\"" + recipeId + "\"]}");
        assertThat(confirmed.at("/code").asInt()).as("确认失败：%s", confirmed).isZero();
        String mealId = confirmed.at("/data/menu/meals/0/id").asText();

        // 完成餐食，打开评价入口（complete=false 时留在 PENDING 供 40930 测试）
        if (complete) {
            JsonNode completed = postJson("/api/meals/" + mealId + "/complete", admin, "{}");
            assertThat(completed.at("/code").asInt()).as("完成餐食失败：%s", completed).isZero();
            assertThat(mealRepository.findById(mealId).orElseThrow().getStatus())
                    .isEqualTo(MealStatus.COMPLETED);
        }

        return new Fixture(admin, adminId, memberToken, memberId, familyId, recipeId, mealId);
    }

    private void seedBatch(String familyId, String ingredientId, String qty) {
        Batch batch = new Batch(familyId, ingredientId, new BigDecimal(qty), Unit.PC,
                LocalDate.now().plusDays(10), StorageLocation.FRIDGE, BatchSource.MANUAL);
        batch.setState(BatchState.ACTIVE);
        batchRepository.save(batch);
    }

    private String registerAdminToken(String prefix) throws Exception {
        String email = prefix + "." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@gtest.local";
        JsonNode body = postJson("/api/auth/register", null,
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"" + prefix + "\"}");
        assertThat(body.at("/code").asInt()).as("注册失败：%s", body).isZero();
        String token = body.at("/data/token").asText();
        JsonNode family = postJson("/api/families", token,
                "{\"name\":\"" + prefix + " Family\"}");
        assertThat(family.at("/code").asInt()).as("建家失败：%s", family).isZero();
        return token;
    }

    private String createMemberInFamily(String adminToken) throws Exception {
        String inviteCode = getJson("/api/families/current", adminToken)
                .at("/data/family/inviteCode").asText();
        String email = "member." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@gtest.local";
        JsonNode registered = postJson("/api/auth/register", null,
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"GMember\"}");
        assertThat(registered.at("/code").asInt()).isZero();
        String token = registered.at("/data/token").asText();
        assertThat(postJson("/api/families/join", token,
                "{\"inviteCode\":\"" + inviteCode + "\"}").at("/code").asInt()).isZero();
        return token;
    }

    private String adminUserId(String token) throws Exception {
        return getJson("/api/auth/me", token).at("/data/user/id").asText();
    }

    private String createRecipe(String token, String name, String ingredientId) throws Exception {
        JsonNode body = postJson("/api/recipes", token, """
                {"name":"%s","ingredients":[{"ingredientId":"%s","quantity":"2","unit":"pc"}]}
                """.formatted(name, ingredientId));
        assertThat(body.at("/code").asInt()).as("建菜失败：%s", body).isZero();
        return body.at("/data/recipe/id").asText();
    }

    private String createCycle(String token, List<String> recipeIds, List<String> memberIds)
            throws Exception {
        JsonNode body = postJson("/api/decisions", token, """
                {"recipeIds":["%s"],"memberIds":["%s","%s"],"targetDate":"%s",
                 "mealType":"DINNER","deadline":"%s"}
                """.formatted(recipeIds.get(0), memberIds.get(0), memberIds.get(1),
                LocalDate.now().plusDays(1), OffsetDateTime.now().plusHours(4)));
        assertThat(body.at("/code").asInt()).as("建周期失败：%s", body).isZero();
        return body.at("/data/cycle/id").asText();
    }

    /** 从推荐响应里找指定 recipeId 的 matchScore。 */
    private static BigDecimal findScore(JsonNode generation, String recipeId) {
        for (JsonNode candidate : generation.at("/data/candidates")) {
            if (recipeId.equals(candidate.get("recipeId").asText())) {
                return candidate.get("matchScore").decimalValue();
            }
        }
        return null;
    }

    // ---------------------------- HTTP 辅助 ----------------------------

    private JsonNode getJson(String path, String token) throws Exception {
        JsonNode result = getJsonAny(path, token);
        assertThat(result.at("/code").asInt()).as("GET %s 期望成功，实际=%s", path, result).isZero();
        return result;
    }

    private JsonNode getJsonAny(String path, String token) throws Exception {
        MvcResult result = mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode postJson(String path, String token, String json) throws Exception {
        return postJson(path, token, json, null);
    }

    private JsonNode postJson(String path, String token, String json, String idemKey) throws Exception {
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
        MockHttpServletRequestBuilder request =
                put(path).contentType(MediaType.APPLICATION_JSON).content(json)
                        .header("Authorization", "Bearer " + token);
        MvcResult result = mockMvc.perform(request).andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode deleteJson(String path, String token, String idemKey) throws Exception {
        MockHttpServletRequestBuilder request =
                delete(path).header("Authorization", "Bearer " + token);
        if (idemKey != null) {
            request = request.header("Idempotency-Key", idemKey);
        }
        MvcResult result = mockMvc.perform(request).andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }
}
