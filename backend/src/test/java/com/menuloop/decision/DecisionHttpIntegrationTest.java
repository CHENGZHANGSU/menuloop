package com.menuloop.decision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.menuloop.domain.enums.CycleStatus;
import com.menuloop.domain.model.MenuCycle;
import com.menuloop.domain.model.Vote;
import com.menuloop.repository.MenuCycleRepository;
import com.menuloop.repository.VoteRepository;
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

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 模块 E 的 HTTP 层契约测试（契约 {@code 02} §E · v1.9.0，{@code 04} §16 #7 / #9 / #14 / E04）。
 *
 * <p>覆盖 8 个端点的真实 HTTP 行为：响应信封、{@code 40007}/{@code 40101}/{@code 40301}/
 * {@code 40302}/{@code 40902}/{@code 40903}/{@code 40904}/{@code 40911}、
 * {@code avgScore} 的 JSON 类型、{@code EXCLUDED_HARD} 出现而 {@code results} 永不抛 40904。
 *
 * <h3>为什么必须是 MockMvc 集成测试</h3>
 * <ul>
 *   <li>#9「截止后投票被拒 40902」本身就是 HTTP 语义：要过拦截器 → 状态映射 → 信封；</li>
 *   <li>{@code avgScore} 必须是 JSON <b>number</b> 而非字符串：由 {@code JacksonConfig}
 *       的全局规则 + 字段级 {@code ScoreSerializer} 共同决定，只有走真实消息转换器才能验证；</li>
 *   <li>{@code requireAdmin()} 先于 {@code requireFamilyId()} 的顺序，
 *       只能通过「非管理员调管理端点应得 40302 而非 40301」观察到。</li>
 * </ul>
 *
 * <h3>测试隔离（踩过的坑，别改回去）</h3>
 * <ol>
 *   <li>Spring 上下文在同一测试类内共享。凡改动<b>演示家庭</b>那个种子 VOTING 周期的用例，
 *       都在 {@code finally} 里还原 deadline 并删除本用例写入的票，
 *       否则后续 {@code progressShape} 断言「管理员尚未投票」会假红。</li>
 *   <li><b>不能先建周期再加入成员</b>：{@code POST /families/join} 之后再建周期会被
 *       {@code 40911}（家庭已有非终态周期）挡住。<b>成员必须先加入，再建周期</b>。</li>
 *   <li><b>不要在使用演示周期前把它的 deadline 拨到过去</b>：{@code GET /decisions/{id}}
 *       与 {@code GET /progress} 会触发 E-b 懒结算，把状态永久改成 {@code SETTLED}
 *       （deadline 拨回来也不会回退）。因此取 recipeId 必须在拨表<b>之前</b>。</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class DecisionHttpIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private MenuCycleRepository cycleRepository;
    @Autowired private VoteRepository voteRepository;

    // ==================================================================
    // GET /api/decisions/{id} · 周期元信息 + 候选
    // ==================================================================

    @Test
    @DisplayName("GET /decisions/{id}：cycle + candidates(name/imageUrl/ingredients) + serverTime")
    void detailReturnsCandidatesWithIngredients() throws Exception {
        String token = loginDemoAdmin();
        String cycleId = demoVotingCycleId(token);

        JsonNode cycle = getJson("/api/decisions/" + cycleId, token).at("/data/cycle");

        for (String field : List.of("id", "status", "targetDate", "mealType", "memberIds",
                "deadline", "serverTime", "candidates")) {
            assertThat(cycle.has(field)).as("cycle 必须含字段 %s", field).isTrue();
        }
        // serverTime 必返回：前端倒计时的唯一合法基准（契约 05 §4 / 01 §2.7）
        assertThat(cycle.get("serverTime").asText()).isNotBlank();
        assertThat(cycle.get("status").asText()).isEqualTo("VOTING");

        // UI06 靠 candidates[].name / imageUrl / ingredients 渲染投票卡片
        JsonNode candidates = cycle.get("candidates");
        assertThat(candidates.isArray()).isTrue();
        assertThat(candidates).isNotEmpty();
        JsonNode first = candidates.get(0);
        assertThat(first.has("recipeId")).isTrue();
        assertThat(first.get("name").asText()).isNotBlank();
        assertThat(first.get("imageUrl").isNull() || first.get("imageUrl").isTextual()).isTrue();
        assertThat(first.get("ingredients").isArray()).isTrue();
        for (JsonNode ing : first.get("ingredients")) {
            assertThat(ing.has("ingredientId")).isTrue();
            assertThat(ing.get("ingredientName").asText())
                    .as("ingredientName 必须是可读名，不得退化成原始 ID")
                    .isNotBlank()
                    .doesNotMatch("i_[0-9A-Z]{20,}");
        }
    }

    // ==================================================================
    // GET /progress · E06
    // ==================================================================

    @Test
    @DisplayName("GET /progress：memberCount/participantCount/votedMembers/notVoted/serverTime/myVotes")
    void progressShape() throws Exception {
        String token = loginDemoAdmin();
        String cycleId = demoVotingCycleId(token);

        JsonNode data = getJson("/api/decisions/" + cycleId + "/progress", token).get("data");

        assertThat(data.get("memberCount").asInt()).isEqualTo(3);
        assertThat(data.get("participantCount").asInt()).isEqualTo(2);
        assertThat(data.get("votedMembers")).hasSize(2);
        assertThat(data.get("notVoted")).hasSize(1);
        assertThat(data.get("serverTime").asText()).isNotBlank();
        assertThat(data.get("deadline").asText()).isNotBlank();
        assertThat(data.get("myVotes").isArray()).isTrue();
        // 演示管理员尚未投票（种子刻意留白，评委可亲手投）
        assertThat(data.get("myVotes")).isEmpty();
        assertThat(data.get("voted").asBoolean()).isFalse();
    }

    // ==================================================================
    // #9 · 截止后投票 → 40902
    // ==================================================================

    @Test
    @DisplayName("04 §16 #9：截止后投票被拒 40902（服务器时间权威）")
    void voteAfterDeadlineReturns40902() throws Exception {
        String admin = loginDemoAdmin();
        String cycleId = demoVotingCycleId(admin);
        // 必须先取 recipeId：拨表之后再 GET /decisions/{id} 会触发 E-b 懒结算，
        // 把状态永久改成 SETTLED，后面的 40902 断言就失去意义。
        String recipeId = getJson("/api/decisions/" + cycleId, admin)
                .at("/data/cycle/candidates/0/recipeId").asText();

        MenuCycle cycle = cycleRepository.findById(cycleId).orElseThrow();
        OffsetDateTime originalDeadline = cycle.getDeadline();
        cycle.setDeadline(OffsetDateTime.now().minusMinutes(1));
        cycleRepository.save(cycle);

        try {
            JsonNode body = postJson("/api/decisions/" + cycleId + "/votes", admin, """
                    {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                    """.formatted(recipeId));

            // 若把 requireVotingOpen 的 isVotingClosed() 判定删掉，这里会变成 code=0 → 红
            assertThat(body.at("/code").asInt())
                    .as("截止后投票必须是 40902，不是 40901/40001")
                    .isEqualTo(40902);
            assertThat(body.at("/message").asText()).isEqualTo("Voting deadline passed");
        } finally {
            MenuCycle restore = cycleRepository.findById(cycleId).orElseThrow();
            restore.setDeadline(originalDeadline);
            cycleRepository.save(restore);
            clearMemberVotes(cycleId, adminUserId(admin));
        }
    }

    @Test
    @DisplayName("E03 投票 upsert：重复提交更新原记录，不新增")
    void voteUpsertIsIdempotent() throws Exception {
        String admin = loginDemoAdmin();
        String cycleId = demoVotingCycleId(admin);
        String userId = adminUserId(admin);
        String recipeId = getJson("/api/decisions/" + cycleId, admin)
                .at("/data/cycle/candidates/0/recipeId").asText();

        try {
            JsonNode first = postJson("/api/decisions/" + cycleId + "/votes", admin, """
                    {"votes":[{"recipeId":"%s","choice":"OKAY"}]}
                    """.formatted(recipeId));
            assertThat(first.at("/code").asInt()).as("投票失败：%s", first).isZero();
            // POST /votes 返回 {progress:{...}}（与 GET /progress 的扁平体刻意不同）
            assertThat(first.at("/data/progress").isObject()).isTrue();
            assertThat(first.at("/data/progress/voted").asBoolean()).isTrue();

            JsonNode second = postJson("/api/decisions/" + cycleId + "/votes", admin, """
                    {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                    """.formatted(recipeId));
            assertThat(second.at("/code").asInt()).isZero();

            // 若 upsert 写成「总是新增」，这里会是 2 → 红
            List<Vote> after = voteRepository.findByCycleIdAndMemberId(cycleId, userId);
            assertThat(after).as("重复提交必须更新原记录，不新增").hasSize(1);
            assertThat(after.get(0).getChoice().name())
                    .as("重复提交必须真的改掉原值").isEqualTo("WANT");
        } finally {
            clearMemberVotes(cycleId, userId);
        }
    }

    @Test
    @DisplayName("E03/E05 软否决 + reason=OTHER 必须被接受（前端 Don't like it）")
    void softVetoWithOtherReasonIsAccepted() throws Exception {
        String admin = loginDemoAdmin();
        String cycleId = demoVotingCycleId(admin);
        String userId = adminUserId(admin);
        String recipeId = getJson("/api/decisions/" + cycleId, admin)
                .at("/data/cycle/candidates/1/recipeId").asText();

        try {
            JsonNode body = postJson("/api/decisions/" + cycleId + "/votes", admin, """
                    {"votes":[{"recipeId":"%s","choice":"NO","vetoType":"SOFT","reason":"OTHER"}]}
                    """.formatted(recipeId));

            // 若把 OTHER 当非法枚举拒掉，这里会得到 40001 → 红
            assertThat(body.at("/code").asInt())
                    .as("OTHER 是合法 FeedbackReason，不得拒成 40001：%s", body).isZero();

            // 软否决按 NO 计分，不强制排除（契约 01 §1.9 / 需求 E05）
            JsonNode results = getJson("/api/decisions/" + cycleId + "/results", admin)
                    .at("/data/items");
            boolean found = false;
            for (JsonNode item : results) {
                if (recipeId.equals(item.get("recipeId").asText())) {
                    assertThat(item.get("consensus").asText())
                            .as("软否决不得把菜变成 EXCLUDED_HARD").isNotEqualTo("EXCLUDED_HARD");
                    found = true;
                }
            }
            assertThat(found).as("候选必须出现在 results 里").isTrue();
        } finally {
            clearMemberVotes(cycleId, userId);
        }
    }

    // ==================================================================
    // #7 · 门槛 → 40903（且顺序先于 40904）
    // ==================================================================

    @Test
    @DisplayName("04 §16 #7：人数不足时 settle 抛 40903（不是 40904），状态保持 VOTING")
    void settleWithOneVoterReturns40903() throws Exception {
        // 单人家庭：requiredParticipants(1) = 2，admin 只投 1 票 → 门槛不足
        String token = registerAdminToken("e40903");
        String userId = adminUserId(token);
        String recipeId = createSafeRecipe(token, "Solo Dish");
        String cycleId = createCycle(token, List.of(recipeId), List.of(userId));

        postJson("/api/decisions/" + cycleId + "/publish", token, "{}");
        postJson("/api/decisions/" + cycleId + "/votes", token, """
                {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                """.formatted(recipeId));

        JsonNode settled = postJson("/api/decisions/" + cycleId + "/settle", token, "{}");

        // 顺序敏感的断言：先判门槛 → 40903。若两个 if 对调会变 40904 → 红
        assertThat(settled.at("/code").asInt())
                .as("门槛不足必须是 40903，不是 40904：%s", settled)
                .isEqualTo(40903);
        assertThat(settled.at("/message").asText()).isEqualTo("Insufficient participants");

        MenuCycle cycle = cycleRepository.findById(cycleId).orElseThrow();
        assertThat(cycle.getStatus())
                .as("结算失败不得落 SETTLED").isEqualTo(CycleStatus.VOTING);
    }

    // ==================================================================
    // E-b 懒结算 + E07 results 永不 40904
    // ==================================================================

    @Test
    @DisplayName("E-b 懒结算：GET /results 发现已过 deadline 就地结算为 SETTLED")
    void resultsLazilySettlesExpiredCycle() throws Exception {
        String admin = registerAdminToken("eblazy");
        String adminId = adminUserId(admin);
        // 成员必须先加入，再建周期（否则第二次建周期会被 40911 挡住）
        String memberToken = createMemberInFamily(admin);
        String memberId = adminUserId(memberToken);

        String recipeId = createSafeRecipe(admin, "Lazy Dish");
        String cycleId = createCycle(admin, List.of(recipeId), List.of(adminId, memberId));

        postJson("/api/decisions/" + cycleId + "/publish", admin, "{}");
        postJson("/api/decisions/" + cycleId + "/votes", admin, """
                {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                """.formatted(recipeId));
        postJson("/api/decisions/" + cycleId + "/votes", memberToken, """
                {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                """.formatted(recipeId));

        // 门槛已达成（2 票 / 需 2 人）；未过截止时不应已结算
        JsonNode before = getJson("/api/decisions/" + cycleId + "/results", admin).get("data");
        assertThat(before.get("quorumMet").asBoolean()).isTrue();
        assertThat(before.get("settled").asBoolean()).as("未过截止不应已结算").isFalse();

        // 把 deadline 拨到过去 → GET /results 触发懒结算
        MenuCycle cycle = cycleRepository.findById(cycleId).orElseThrow();
        cycle.setDeadline(OffsetDateTime.now().minusMinutes(1));
        cycleRepository.save(cycle);

        JsonNode after = getJson("/api/decisions/" + cycleId + "/results", admin).get("data");
        assertThat(after.get("settled").asBoolean())
                .as("懒结算后 settled 必须为 true").isTrue();

        MenuCycle settled = cycleRepository.findById(cycleId).orElseThrow();
        assertThat(settled.getStatus())
                .as("GET /results 必须把过期的 VOTING 就地落成 SETTLED")
                .isEqualTo(CycleStatus.SETTLED);
    }

    @Test
    @DisplayName("E07 results 永不抛 40904：全部候选被硬排除时照常返回 items")
    void resultsNeverThrowsNoValidCandidates() throws Exception {
        String admin = registerAdminToken("eno40904");
        String adminId = adminUserId(admin);
        String memberToken = createMemberInFamily(admin);
        String memberId = adminUserId(memberToken);

        // admin 对花生过敏 → 唯一候选被 systemHard 排除
        String recipeId = createRecipeWithPeanut(admin, "Peanut Only Dish");
        String cycleId = createCycle(admin, List.of(recipeId), List.of(adminId, memberId));

        postJson("/api/decisions/" + cycleId + "/publish", admin, "{}");
        postJson("/api/decisions/" + cycleId + "/votes", admin, """
                {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                """.formatted(recipeId));
        postJson("/api/decisions/" + cycleId + "/votes", memberToken, """
                {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                """.formatted(recipeId));

        JsonNode body = getJson("/api/decisions/" + cycleId + "/results", admin);
        // 若在 results 里抛 40904，前端就看不到「为什么全被排除」→ 红
        assertThat(body.at("/code").asInt())
                .as("GET /results 只读，永不抛 40904：%s", body).isZero();

        JsonNode items = body.at("/data/items");
        assertThat(items).hasSize(1);
        assertThat(items.get(0).get("consensus").asText()).isEqualTo("EXCLUDED_HARD");
        assertThat(items.get(0).get("excludeReason").asText())
                .as("原因必须是可读食材名（不是原始 ID）")
                .isEqualTo("Allergy: Peanut");
        assertThat(items.get(0).get("excludedBy")).hasSize(1);

        // 但同一周期的显式 settle 必须报 40904（写操作失败信号）；
        // 门槛（2/2）已满足，因此这里的 40904 不会被 40903 遮住
        JsonNode settle = postJson("/api/decisions/" + cycleId + "/settle", admin, "{}");
        assertThat(settle.at("/code").asInt())
                .as("全被排除时 settle 应报 40904：%s", settle).isEqualTo(40904);
    }

    @Test
    @DisplayName("E04 systemHard：无人投 HARD 时过敏菜仍 EXCLUDED_HARD，avgScore 是 number 0.00")
    void systemHardExcludesWithoutAnyHardVote() throws Exception {
        String token = registerAdminToken("esystem");
        String userId = adminUserId(token);
        String recipeId = createRecipeWithPeanut(token, "Peanut Dish Two");
        String cycleId = createCycle(token, List.of(recipeId), List.of(userId));

        postJson("/api/decisions/" + cycleId + "/publish", token, "{}");
        // 投 WANT（不是 HARD）
        postJson("/api/decisions/" + cycleId + "/votes", token, """
                {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                """.formatted(recipeId));

        // 确认真的没有 HARD 票（否则本用例证明不了 v1.1 A1）
        assertThat(voteRepository.findByCycleId(cycleId)).noneMatch(Vote::isHardVeto);

        MvcResult raw = mockMvc.perform(get("/api/decisions/" + cycleId + "/results")
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        String text = raw.getResponse().getContentAsString();
        JsonNode item = JSON.readTree(text).at("/data/items/0");

        // v1.1 A1 的核心修复：无人投 HARD 也必须排除
        assertThat(item.get("consensus").asText()).isEqualTo("EXCLUDED_HARD");
        assertThat(item.get("avgScore").isNumber())
                .as("avgScore 必须是 JSON number，不是 null / 省略 / 字符串").isTrue();
        // 原始文本必须保留两位小数 0.00（不是 0、不是 "0.00"）
        assertThat(text).contains("\"avgScore\":0.00");
    }

    // ==================================================================
    // E01 · 创建周期
    // ==================================================================

    @Test
    @DisplayName("E01 创建：DRAFT + 40911（已有非终态）/ 40007（deadline 过期）/ 40301（跨家庭成员）")
    void createCycleValidation() throws Exception {
        String token = registerAdminToken("ecreate");
        String userId = adminUserId(token);
        String recipeId = createSafeRecipe(token, "Create Dish");
        String target = LocalDate.now().plusDays(1).toString();
        String deadline = OffsetDateTime.now().plusHours(2).toString();

        // ① 正常创建 → DRAFT
        JsonNode created = postJson("/api/decisions", token, """
                {"recipeIds":["%s"],"memberIds":["%s"],"targetDate":"%s",
                 "mealType":"DINNER","deadline":"%s"}
                """.formatted(recipeId, userId, target, deadline));
        assertThat(created.at("/code").asInt()).as("创建失败：%s", created).isZero();
        assertThat(created.at("/data/cycle/status").asText()).isEqualTo("DRAFT");
        assertThat(created.at("/data/cycle/serverTime").asText()).isNotBlank();

        // ② 已有非终态周期 → 40911
        JsonNode again = postJson("/api/decisions", token, """
                {"recipeIds":["%s"],"memberIds":["%s"],"targetDate":"%s",
                 "mealType":"DINNER","deadline":"%s"}
                """.formatted(recipeId, userId, target, deadline));
        assertThat(again.at("/code").asInt()).as("已有进行中周期 → 40911").isEqualTo(40911);

        // ③ deadline 在过去 → 40007（换干净家庭，避免被 40911 遮住）
        String token2 = registerAdminToken("ecreate2");
        String userId2 = adminUserId(token2);
        String recipeId2 = createSafeRecipe(token2, "Create Dish Two");
        JsonNode badDeadline = postJson("/api/decisions", token2, """
                {"recipeIds":["%s"],"memberIds":["%s"],"targetDate":"%s",
                 "mealType":"DINNER","deadline":"%s"}
                """.formatted(recipeId2, userId2, target, OffsetDateTime.now().minusHours(1)));
        assertThat(badDeadline.at("/code").asInt()).as("deadline 在过去 → 40007").isEqualTo(40007);

        // ④ memberIds 非本家庭成员 → 40301
        JsonNode foreignMember = postJson("/api/decisions", token2, """
                {"recipeIds":["%s"],"memberIds":["%s"],"targetDate":"%s",
                 "mealType":"DINNER","deadline":"%s"}
                """.formatted(recipeId2, userId, target, deadline));
        assertThat(foreignMember.at("/code").asInt())
                .as("外家庭成员 → 40301").isEqualTo(40301);
    }

    // ==================================================================
    // 权限矩阵
    // ==================================================================

    @Test
    @DisplayName("权限：非管理员写操作 → 40302（不是 40301）；投票对所有成员开放")
    void adminOnlyWritesAndMemberVoting() throws Exception {
        String admin = registerAdminToken("eperm");
        String adminId = adminUserId(admin);
        // 成员必须在建周期<b>之前</b>加入，才能进入 cycle.memberIds
        String memberToken = createMemberInFamily(admin);
        String memberId = adminUserId(memberToken);

        String recipeId = createSafeRecipe(admin, "Perm Dish");
        String cycleId = createCycle(admin, List.of(recipeId), List.of(adminId, memberId));

        // 非管理员 publish / settle / confirm / restart 一律 40302（不是 40301）
        for (String path : List.of("publish", "settle", "confirm", "restart")) {
            JsonNode body = postJson("/api/decisions/" + cycleId + "/" + path, memberToken, "{}");
            assertThat(body.at("/code").asInt())
                    .as("%s 非管理员必须 40302（不是 40301）：%s", path, body)
                    .isEqualTo(40302);
            assertThat(body.at("/message").asText()).isEqualTo("Forbidden: admin only");
        }

        // 管理员 publish 成功后，普通成员可以投票（不是 40302）
        JsonNode published = postJson("/api/decisions/" + cycleId + "/publish", admin, "{}");
        assertThat(published.at("/code").asInt()).isZero();
        assertThat(published.at("/data/cycle/status").asText()).isEqualTo("VOTING");

        JsonNode memberVote = postJson("/api/decisions/" + cycleId + "/votes", memberToken, """
                {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                """.formatted(recipeId));
        assertThat(memberVote.at("/code").asInt())
                .as("投票是全体家庭成员能力，MEMBER 不得被 40302：%s", memberVote).isZero();

        // 非成员（其他家庭的成员）对该周期投票 → 40301
        String outsider = registerAdminToken("outsider");
        JsonNode outsiderVote = postJson("/api/decisions/" + cycleId + "/votes", outsider, """
                {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                """.formatted(recipeId));
        assertThat(outsiderVote.at("/code").asInt())
                .as("跨家庭投票 → 40301").isEqualTo(40301);
    }

    @Test
    @DisplayName("04 §16 #14：跨家庭访问周期 → 40301（不存在同码，不返回 404）")
    void crossFamilyReturns40301() throws Exception {
        String owner = registerAdminToken("owner");
        String recipeId = createSafeRecipe(owner, "Owner Dish");
        String cycleId = createCycle(owner, List.of(recipeId), List.of(adminUserId(owner)));

        String foreign = registerAdminToken("foreign");
        // 这些请求本就该 403，不能用只接受 200 的辅助方法
        assertThat(getJsonAny("/api/decisions/" + cycleId, foreign).at("/code").asInt())
                .isEqualTo(40301);
        assertThat(getJsonAny("/api/decisions/" + cycleId + "/progress", foreign)
                .at("/code").asInt()).isEqualTo(40301);
        assertThat(getJsonAny("/api/decisions/" + cycleId + "/results", foreign)
                .at("/code").asInt()).isEqualTo(40301);
        assertThat(postJson("/api/decisions/" + cycleId + "/publish", foreign, "{}")
                .at("/code").asInt()).isEqualTo(40301);
        // 完全不存在的 ID 也是 40301（避免用响应差异枚举他人数据）
        assertThat(getJsonAny("/api/decisions/c_does_not_exist", foreign)
                .at("/code").asInt()).isEqualTo(40301);
    }

    @Test
    @DisplayName("无 token → 40101（所有 E 端点）")
    void allEndpointsRequireToken() throws Exception {
        for (String path : List.of("/api/decisions/c_1", "/api/decisions/c_1/progress",
                "/api/decisions/c_1/results")) {
            mockMvc.perform(get(path)).andExpect(
                    org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.code").value(40101));
        }
        for (String path : List.of("/api/decisions", "/api/decisions/c_1/votes",
                "/api/decisions/c_1/publish", "/api/decisions/c_1/settle",
                "/api/decisions/c_1/confirm", "/api/decisions/c_1/restart")) {
            mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.code").value(40101));
        }
    }

    // ==================================================================
    // E09 / E10 · confirm 与 restart
    // ==================================================================

    @Test
    @DisplayName("E09 confirm 幂等：重复确认返回同一 menu，expectedDiners = 成员数")
    void confirmIsIdempotent() throws Exception {
        String admin = registerAdminToken("econfirm");
        String adminId = adminUserId(admin);
        String memberToken = createMemberInFamily(admin);
        String memberId = adminUserId(memberToken);

        String recipeId = createSafeRecipe(admin, "Confirm Dish");
        // 2 名成员 → requiredParticipants(2)=2，两人都投 WANT 即可结算
        String cycleId = createCycle(admin, List.of(recipeId), List.of(adminId, memberId));

        postJson("/api/decisions/" + cycleId + "/publish", admin, "{}");
        postJson("/api/decisions/" + cycleId + "/votes", admin, """
                {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                """.formatted(recipeId));
        postJson("/api/decisions/" + cycleId + "/votes", memberToken, """
                {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                """.formatted(recipeId));

        JsonNode settled = postJson("/api/decisions/" + cycleId + "/settle", admin, "{}");
        assertThat(settled.at("/code").asInt()).as("结算失败：%s", settled).isZero();
        assertThat(settled.at("/data/cycle/status").asText()).isEqualTo("SETTLED");

        // ① 省略 recipeIds → 取 suggestMenu
        JsonNode first = postJson("/api/decisions/" + cycleId + "/confirm", admin, "{}");
        assertThat(first.at("/code").asInt()).as("确认失败：%s", first).isZero();
        assertThat(first.at("/data/cycle/status").asText()).isEqualTo("CONFIRMED");
        String menuId = first.at("/data/menu/id").asText();
        JsonNode meals = first.at("/data/menu/meals");
        assertThat(meals).hasSize(1);
        // expectedDiners = cycle.memberIds.size() = 2
        assertThat(meals.get(0).get("expectedDiners").asInt())
                .as("expectedDiners 必须等于用餐成员数").isEqualTo(2);
        assertThat(meals.get(0).get("recipeName").asText()).isNotBlank();
        // 确认后家庭不再指向该周期（无进行中周期）
        assertThat(getJson("/api/families/current", admin).at("/data/family/currentCycleId").isNull())
                .as("CONFIRMED 是终态，family.currentCycleId 必须清空").isTrue();

        // ② 重复 confirm → 同一条 menu（不新建第二份）
        JsonNode second = postJson("/api/decisions/" + cycleId + "/confirm", admin, "{}");
        assertThat(second.at("/code").asInt()).isZero();
        assertThat(second.at("/data/menu/id").asText())
                .as("重复 confirm 必须返回首次创建的同一 menu").isEqualTo(menuId);
    }

    @Test
    @DisplayName("E09 confirm：周期非 SETTLED → 40904")
    void confirmRequiresSettled() throws Exception {
        String admin = registerAdminToken("econfirm2");
        String recipeId = createSafeRecipe(admin, "Not Settled Dish");
        String cycleId = createCycle(admin, List.of(recipeId), List.of(adminUserId(admin)));
        postJson("/api/decisions/" + cycleId + "/publish", admin, "{}");

        JsonNode body = postJson("/api/decisions/" + cycleId + "/confirm", admin, "{}");
        assertThat(body.at("/code").asInt()).as("VOTING 时确认 → 40904").isEqualTo(40904);
    }

    @Test
    @DisplayName("E10 restart：新周期 DRAFT、复制候选与成员、投票不复制、原周期 RESTARTED")
    void restartDerivesNewDraftCycle() throws Exception {
        String admin = registerAdminToken("erestart");
        String adminId = adminUserId(admin);
        String recipeId = createSafeRecipe(admin, "Restart Dish");
        String cycleId = createCycle(admin, List.of(recipeId), List.of(adminId));
        postJson("/api/decisions/" + cycleId + "/publish", admin, "{}");
        postJson("/api/decisions/" + cycleId + "/votes", admin, """
                {"votes":[{"recipeId":"%s","choice":"WANT"}]}
                """.formatted(recipeId));

        JsonNode body = postJson("/api/decisions/" + cycleId + "/restart", admin, "{}");
        assertThat(body.at("/code").asInt()).as("restart 失败：%s", body).isZero();

        String newCycleId = body.at("/data/newCycleId").asText();
        assertThat(newCycleId).isNotBlank().isNotEqualTo(cycleId);
        assertThat(body.at("/data/cycle/status").asText()).isEqualTo("RESTARTED");
        assertThat(body.at("/data/cycle/restartedToCycleId").asText()).isEqualTo(newCycleId);

        MenuCycle created = cycleRepository.findById(newCycleId).orElseThrow();
        assertThat(created.getStatus()).isEqualTo(CycleStatus.DRAFT);
        assertThat(created.getCandidateRecipeIds()).containsExactly(recipeId);
        assertThat(created.getMemberIds()).containsExactly(adminId);
        // E-d：deadline = now + 原时长（下限 1 小时）
        assertThat(created.getDeadline())
                .as("新 deadline 必须晚于当前").isAfter(OffsetDateTime.now());
        // 投票不复制（新一轮从零开始）
        assertThat(voteRepository.findByCycleId(newCycleId)).isEmpty();
        // 原周期投票记录保留（供 H03 统计）
        assertThat(voteRepository.findByCycleId(cycleId)).isNotEmpty();

        // 重复 restart 幂等：不再派生第三个周期
        JsonNode second = postJson("/api/decisions/" + cycleId + "/restart", admin, "{}");
        assertThat(second.at("/code").asInt()).isZero();
        assertThat(second.at("/data/newCycleId").asText())
                .as("重复 restart 必须返回同一新周期（不得再派生一个）").isEqualTo(newCycleId);
    }

    // ==================================================================
    // 辅助
    // ==================================================================

    /** 演示家庭当前那个 VOTING 周期的 ID（由 {@code DemoService.seedVotingCycle} 建立）。 */
    private String demoVotingCycleId(String token) throws Exception {
        String familyId = getJson("/api/families/current", token).at("/data/family/id").asText();
        List<MenuCycle> voting =
                cycleRepository.findByFamilyIdAndStatus(familyId, CycleStatus.VOTING);
        assertThat(voting).as("演示种子必须有一个 VOTING 周期").isNotEmpty();
        return voting.get(0).getId();
    }

    /** 清掉某成员在某周期内的全部票，把演示数据还原到种子状态。 */
    private void clearMemberVotes(String cycleId, String userId) {
        for (Vote vote : voteRepository.findByCycleIdAndMemberId(cycleId, userId)) {
            voteRepository.deleteById(vote.getId());
        }
    }

    private String loginDemoAdmin() throws Exception {
        JsonNode body = postJson("/api/auth/login", null,
                "{\"email\":\"" + DemoService.DEMO_EMAIL + "\",\"password\":\""
                        + DemoService.DEMO_PASSWORD + "\"}");
        assertThat(body.at("/code").asInt()).as("登录失败：%s", body).isZero();
        return body.at("/data/token").asText();
    }

    private String adminUserId(String token) throws Exception {
        return getJson("/api/auth/me", token).at("/data/user/id").asText();
    }

    /** 注册一个新家庭的管理员并返回 token。 */
    private String registerAdminToken(String prefix) throws Exception {
        String email = prefix + "." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@dtest.local";
        JsonNode body = postJson("/api/auth/register", null,
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"" + prefix + "\"}");
        assertThat(body.at("/code").asInt()).isZero();
        String token = body.at("/data/token").asText();
        JsonNode family = postJson("/api/families", token, "{\"name\":\"" + prefix + " Family\"}");
        assertThat(family.at("/code").asInt()).as("建家失败：%s", family).isZero();
        return token;
    }

    /** 在本家庭新增一个 MEMBER 并返回其 token（走真实入家链路，不直写仓储）。 */
    private String createMemberInFamily(String adminToken) throws Exception {
        String inviteCode = getJson("/api/families/current", adminToken)
                .at("/data/family/inviteCode").asText();
        String email = "member." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "@dtest.local";
        JsonNode registered = postJson("/api/auth/register", null,
                "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!\",\"nickname\":\"Member\"}");
        assertThat(registered.at("/code").asInt()).isZero();
        String token = registered.at("/data/token").asText();
        JsonNode joined = postJson("/api/families/join", token,
                "{\"inviteCode\":\"" + inviteCode + "\"}");
        assertThat(joined.at("/code").asInt()).as("入家失败：%s", joined).isZero();
        return token;
    }

    /** 建一道不含过敏食材的家庭菜，返回 recipeId。 */
    private String createSafeRecipe(String token, String name) throws Exception {
        JsonNode body = postJson("/api/recipes", token, """
                {"name":"%s","ingredients":[{"ingredientId":"i_egg","quantity":"2","unit":"pc"}]}
                """.formatted(name + " " + UUID.randomUUID().toString().substring(0, 6)));
        assertThat(body.at("/code").asInt()).as("建菜失败：%s", body).isZero();
        return body.at("/data/recipe/id").asText();
    }

    /**
     * 建一道<b>含花生</b>的菜，并让本家庭 admin 对花生过敏。
     *
     * <p>只有真的写了 {@code allergies}，{@code systemHard} 才会命中 ——
     * 这也是 E04 与 A06 同源数据的证明（{@code UserPreferences.hardForbiddenIngredients()}）。
     */
    private String createRecipeWithPeanut(String token, String name) throws Exception {
        String peanutId = null;
        JsonNode ingredients = getJson("/api/ingredients?size=200", token).at("/data/items");
        for (JsonNode ing : ingredients) {
            if ("Peanut".equals(ing.get("name").asText())) {
                peanutId = ing.get("id").asText();
                break;
            }
        }
        assertThat(peanutId).as("食材主数据必须含 Peanut（演示种子）").isNotNull();

        JsonNode prefs = putJson("/api/users/me/preferences", token, """
                {"allergies":["%s"]}
                """.formatted(peanutId));
        assertThat(prefs.at("/code").asInt()).as("设置过敏失败：%s", prefs).isZero();

        JsonNode body = postJson("/api/recipes", token, """
                {"name":"%s","ingredients":[{"ingredientId":"%s","quantity":"80","unit":"g"}]}
                """.formatted(name + " " + UUID.randomUUID().toString().substring(0, 6), peanutId));
        assertThat(body.at("/code").asInt()).as("建菜失败：%s", body).isZero();
        return body.at("/data/recipe/id").asText();
    }

    /** 建周期并返回 cycleId（不 publish）。memberIds 必须是本家庭真实成员。 */
    private String createCycle(String token, List<String> recipeIds, List<String> memberIds)
            throws Exception {
        StringBuilder recipes = new StringBuilder("[");
        for (int i = 0; i < recipeIds.size(); i++) {
            if (i > 0) {
                recipes.append(',');
            }
            recipes.append('"').append(recipeIds.get(i)).append('"');
        }
        recipes.append(']');

        StringBuilder members = new StringBuilder("[");
        for (int i = 0; i < memberIds.size(); i++) {
            if (i > 0) {
                members.append(',');
            }
            members.append('"').append(memberIds.get(i)).append('"');
        }
        members.append(']');

        JsonNode body = postJson("/api/decisions", token, """
                {"recipeIds":%s,"memberIds":%s,"targetDate":"%s","mealType":"DINNER",
                 "deadline":"%s"}
                """.formatted(recipes, members, LocalDate.now().plusDays(1),
                OffsetDateTime.now().plusHours(4)));
        assertThat(body.at("/code").asInt()).as("建周期失败：%s", body).isZero();
        return body.at("/data/cycle/id").asText();
    }

    /** GET，断言 HTTP 200（用于正常路径）。 */
    private JsonNode getJson(String path, String token) throws Exception {
        MvcResult result = mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(result.getResponse().getStatus())
                .as("GET %s 期望 200，实际=%s", path, result.getResponse().getContentAsString())
                .isEqualTo(200);
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    /** GET，<b>不</b>断言状态码（用于 40301 这类错误路径）。 */
    private JsonNode getJsonAny(String path, String token) throws Exception {
        MvcResult result = mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode postJson(String path, String token, String json) throws Exception {
        MockHttpServletRequestBuilder request =
                post(path).contentType(MediaType.APPLICATION_JSON).content(json);
        if (token != null) {
            request = request.header("Authorization", "Bearer " + token);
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
