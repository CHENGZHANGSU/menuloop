package com.menuloop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.menuloop.domain.enums.Role;
import com.menuloop.domain.model.User;
import com.menuloop.repository.FamilyRepository;
import com.menuloop.repository.UserPreferencesRepository;
import com.menuloop.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 「注册 → 建家/入家 → 可用账号」全链路回归测试（需求 A01–A03）。
 *
 * <h3>为什么是 MockMvc 集成测试而不是 Service 单测</h3>
 *
 * 这条链路上真正会坏的都不是单个方法，而是<b>跨层契约</b>：
 * <ul>
 *   <li>token 里不放 familyId，靠 {@code AuthInterceptor} 每次回库查 —— 切断任何一层就失效</li>
 *   <li>建家后 {@code /auth/me} 必须立刻反映新 familyId/role，而不是沿用注册时的快照</li>
 *   <li>错误码是「HTTP 状态 + 业务 code + message」三元组，只能从响应体上验</li>
 * </ul>
 * 用真实 HTTP 语义（MockMvc 走完整的 Filter/Interceptor/消息转换器链）才能覆盖这些。
 * 这也是用户实测 9/9 PASS 的那条链路，本测试把它固化成回归门禁。
 *
 * <h3>测试隔离</h3>
 *
 * 每个测试都用 {@link #uniqueEmail(String)} 生成全局唯一的邮箱，
 * 因此不依赖「数据库是空的」，也不需要 {@code @Transactional} 回滚
 * （注册链路涉及 {@code REQUIRES_NEW} 独立事务，外层回滚测不出真实行为——
 * 这正是本任务要守住的点之一）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthFamilyFlowIntegrationTest {

    private static final String PASSWORD = "Passw0rd!";

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FamilyRepository familyRepository;

    @Autowired
    private UserPreferencesRepository preferencesRepository;

    // ==================================================================
    // 1. 主链路：注册 → me → 建家 → me(ADMIN) → current
    // ==================================================================

    @Test
    @DisplayName("主链路：注册即得 token，建家后 me 反映 ADMIN 与同一 familyId")
    void registerThenCreateFamilyThenMeReflectsAdmin() throws Exception {
        String email = uniqueEmail("flow");

        // ---- ① 注册 ----
        JsonNode registered = postJson("/api/auth/register", null, registerBody(email, "Flow Owner"));
        String token = registered.at("/data/token").asText();
        String userId = registered.at("/data/user/id").asText();

        assertThat(registered.at("/code").asInt()).isZero();
        assertThat(token).as("注册必须直接签发 token，前端不用再登录一次").isNotBlank();
        assertThat(userId).as("userId 形如 u_<ULID>").startsWith("u_");

        // ---- ② 新账号必须是无家状态（前端靠它跳 /setup）----
        assertThat(registered.at("/data/user/familyId").isNull())
                .as("新账号 familyId 必须是 null，否则前端不跳 /setup")
                .isTrue();
        assertThat(registered.at("/data/user/role").isNull())
                .as("新账号 role 必须是 null")
                .isTrue();
        assertThat(registered.at("/data/user/email").asText())
                .as("email 必须回显")
                .isEqualTo(email);

        // ---- ③ /auth/me 带注册返回的 token ----
        JsonNode me1 = getJson("/api/auth/me", token);
        assertThat(me1.at("/code").asInt()).isZero();
        assertThat(me1.at("/data/user/id").asText())
                .as("me 返回的必须是同一个用户")
                .isEqualTo(userId);
        assertThat(me1.at("/data/user").has("passwordHash"))
                .as("响应里绝不能出现 passwordHash（I09）")
                .isFalse();

        // ---- ④ 建家 ----
        JsonNode created = postJson("/api/families", token, "{\"name\":\"Flow Family\"}");
        assertThat(created.at("/code").asInt()).isZero();
        String familyId = created.at("/data/family/id").asText();
        String inviteCode = created.at("/data/family/inviteCode").asText();

        assertThat(familyId).startsWith("f_");
        assertThat(inviteCode)
                .as("邀请码是 6 位大写 Crockford Base32")
                .hasSize(6)
                .isUpperCase();
        assertThat(created.at("/data/family/isDemo").asBoolean())
                .as("手动建的家不是演示家庭")
                .isFalse();

        // ---- ⑤ 再调 /auth/me：familyId 与 role=ADMIN 必须已落库 ----
        // 这是本测试最关键的一条：token 里不带家庭信息，授权状态靠回库读。
        // 若 AuthInterceptor 改成信任 token 载荷、或建家忘了 save 用户行，这里立刻红。
        JsonNode me2 = getJson("/api/auth/me", token);
        assertThat(me2.at("/data/user/familyId").asText())
                .as("建家后 me 的 familyId 必须等于新建家庭的 id")
                .isEqualTo(familyId);
        assertThat(me2.at("/data/user/role").asText())
                .as("创建者必须是 ADMIN")
                .isEqualTo("ADMIN");

        // ---- ⑥ 直接查库交叉验证（防止「只有视图对、库没落」）----
        User persisted = userRepository.findById(userId).orElseThrow();
        assertThat(persisted.getFamilyId()).isEqualTo(familyId);
        assertThat(persisted.getRole()).isEqualTo(Role.ADMIN);

        // ---- ⑦ GET /families/current 读到同一个家庭 ----
        JsonNode current = getJson("/api/families/current", token);
        assertThat(current.at("/data/family/id").asText())
                .as("/families/current 必须返回 me.familyId 指向的同一个家庭")
                .isEqualTo(familyId);
        assertThat(current.at("/data/family/inviteCode").asText())
                .isEqualTo(inviteCode);

        // ---- ⑧ 成员列表包含自己且角色正确 ----
        JsonNode members = getJson("/api/families/members", token);
        assertThat(members.at("/data/items").isArray()).isTrue();
        assertThat(members.at("/data/items").size()).isEqualTo(1);
        assertThat(members.at("/data/items/0/id").asText()).isEqualTo(userId);
        assertThat(members.at("/data/items/0/role").asText()).isEqualTo("ADMIN");

        // 注册时创建的偏好记录必须真的落库（否则读偏好会走 404 分支）
        assertThat(preferencesRepository.findByMemberId(userId))
                .as("注册必须顺带创建空偏好记录")
                .isPresent();
    }

    // ==================================================================
    // 2. 加入链路：第二个用户用邀请码入家 → MEMBER + 同一 familyId
    // ==================================================================

    @Test
    @DisplayName("加入链路：第二个用户用邀请码入家，成为 MEMBER 且 familyId 与管理员相同")
    void secondUserJoinsWithInviteCode() throws Exception {
        String adminEmail = uniqueEmail("joinadmin");
        String memberEmail = uniqueEmail("joinmember");

        // ---- 管理员建家 ----
        JsonNode adminReg = postJson("/api/auth/register", null, registerBody(adminEmail, "Admin"));
        String adminToken = adminReg.at("/data/token").asText();
        JsonNode created = postJson("/api/families", adminToken, "{\"name\":\"Join Family\"}");
        String familyId = created.at("/data/family/id").asText();
        String inviteCode = created.at("/data/family/inviteCode").asText();

        // ---- 第二个用户注册（此时无家）----
        JsonNode memberReg = postJson("/api/auth/register", null, registerBody(memberEmail, "Member"));
        String memberToken = memberReg.at("/data/token").asText();
        String memberId = memberReg.at("/data/user/id").asText();
        assertThat(memberReg.at("/data/user/familyId").isNull()).isTrue();

        // ---- 用邀请码加入 ----
        JsonNode joined = postJson("/api/families/join", memberToken,
                "{\"inviteCode\":\"" + inviteCode + "\"}");
        assertThat(joined.at("/code").asInt()).isZero();
        assertThat(joined.at("/data/family/id").asText()).isEqualTo(familyId);
        assertThat(joined.at("/data/user/role").asText())
                .as("加入者必须是 MEMBER，不能是 ADMIN")
                .isEqualTo("MEMBER");
        assertThat(joined.at("/data/user/familyId").asText()).isEqualTo(familyId);

        // ---- /auth/me 同样反映（回库读取，不靠响应快照）----
        JsonNode memberMe = getJson("/api/auth/me", memberToken);
        assertThat(memberMe.at("/data/user/familyId").asText()).isEqualTo(familyId);
        assertThat(memberMe.at("/data/user/role").asText()).isEqualTo("MEMBER");

        // ---- 直接查库交叉验证 ----
        User persisted = userRepository.findById(memberId).orElseThrow();
        assertThat(persisted.getFamilyId()).isEqualTo(familyId);
        assertThat(persisted.getRole()).isEqualTo(Role.MEMBER);

        // ---- 两人现在都能看到彼此 ----
        JsonNode members = getJson("/api/families/members", adminToken);
        assertThat(members.at("/data/items").size())
                .as("成员列表应含管理员 + 新加入者")
                .isEqualTo(2);
        assertThat(members.at("/data/items/0/role").asText())
                .as("成员列表按 createdAt 升序，管理员在前")
                .isEqualTo("ADMIN");
        assertThat(members.at("/data/items/1/role").asText()).isEqualTo("MEMBER");

        // ---- 后加入者读到的 current 与管理员同一家庭 ----
        JsonNode memberCurrent = getJson("/api/families/current", memberToken);
        assertThat(memberCurrent.at("/data/family/id").asText()).isEqualTo(familyId);
    }

    // ==================================================================
    // 3. 错误分支
    // ==================================================================

    @Test
    @DisplayName("错误分支：重复邮箱 → 40001 This email is already registered")
    void duplicateEmailRejected() throws Exception {
        String email = uniqueEmail("dup");
        postJson("/api/auth/register", null, registerBody(email, "First"));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody(email, "Second")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value("This email is already registered"));
    }

    @Test
    @DisplayName("错误分支：邮箱大小写不同也算重复（契约 03「忽略大小写」）")
    void duplicateEmailIsCaseInsensitive() throws Exception {
        String email = uniqueEmail("casedup");
        postJson("/api/auth/register", null, registerBody(email, "Lower"));

        String upper = email.toUpperCase(java.util.Locale.ROOT);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody(upper, "Upper")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value("This email is already registered"));

        // 库里只能有 1 行 —— 这是「数据库唯一约束」的断言，
        // 不是「服务层预检」的断言（预检在并发下不成立）。
        long rows = userRepository.findAll().stream()
                .filter(u -> email.equalsIgnoreCase(u.getEmail()))
                .count();
        assertThat(rows).as("忽略大小写唯一 == 库里只能有一行").isEqualTo(1);
    }

    @Test
    @DisplayName("错误分支：空白家庭名 → 40001 Family name is required")
    void blankFamilyNameRejected() throws Exception {
        String token = registerAndGetToken(uniqueEmail("blankname"), "Blank");

        mockMvc.perform(post("/api/families")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value("Family name is required"));
    }

    @Test
    @DisplayName("错误分支：无效邀请码 → 40402 Invalid invite code")
    void invalidInviteCodeRejected() throws Exception {
        String token = registerAndGetToken(uniqueEmail("badcode"), "Bad Code");

        mockMvc.perform(post("/api/families/join")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inviteCode\":\"ZZZZZZ\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40402))
                .andExpect(jsonPath("$.message").value("Invalid invite code"));
    }

    @Test
    @DisplayName("错误分支：已在家庭里再 join → 40910")
    void alreadyInFamilyRejected() throws Exception {
        String email = uniqueEmail("already");
        String token = registerAndGetToken(email, "Already");
        JsonNode created = postJson("/api/families", token, "{\"name\":\"Already Family\"}");
        String inviteCode = created.at("/data/family/inviteCode").asText();

        // 用自己的邀请码 join 也必须被「已在家庭」拦下（不是 40402，也不是 200）
        mockMvc.perform(post("/api/families/join")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inviteCode\":\"" + inviteCode + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40910));
    }

    @Test
    @DisplayName("错误分支：无家庭用户调 /families/current 与 /families/members → 40301")
    void noFamilyIsForbidden() throws Exception {
        String token = registerAndGetToken(uniqueEmail("nofamily"), "No Family");

        mockMvc.perform(get("/api/families/current")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301))
                .andExpect(jsonPath("$.message").value("Forbidden: family data isolated"));

        mockMvc.perform(get("/api/families/members")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("错误分支：无 token 调 /auth/me → 40101（白名单只放行 register/login）")
    void meRequiresToken() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(40101));
    }

    // ==================================================================
    // 4. 邀请码大小写（疑点 2a 的回归断言）
    // ==================================================================

    @Test
    @DisplayName("邀请码大小写不敏感：小写形式必须能加入（疑点 2a 回归）")
    void inviteCodeIsCaseInsensitive() throws Exception {
        String adminToken = registerAndGetToken(uniqueEmail("caseadmin"), "Case Admin");
        JsonNode created = postJson("/api/families", adminToken, "{\"name\":\"Case Family\"}");
        String inviteCode = created.at("/data/family/inviteCode").asText();
        String familyId = created.at("/data/family/id").asText();

        String joinerToken = registerAndGetToken(uniqueEmail("casejoiner"), "Case Joiner");

        // 用户从小写渠道复制/手打的情况：必须与原文等价
        String lower = inviteCode.toLowerCase(java.util.Locale.ROOT);
        assertThat(lower).as("本用例需要小写与大写真的不同").isNotEqualTo(inviteCode);

        JsonNode joined = postJson("/api/families/join", joinerToken,
                "{\"inviteCode\":\"" + lower + "\"}");
        assertThat(joined.at("/code").asInt())
                .as("小写邀请码必须能加入 —— 否则是真实的可用性 bug")
                .isZero();
        assertThat(joined.at("/data/family/id").asText()).isEqualTo(familyId);
        assertThat(joined.at("/data/user/role").asText()).isEqualTo("MEMBER");
    }

    @Test
    @DisplayName("邀请码前后空白/全角空格也要被容忍（疑点 2a 边界）")
    void inviteCodeIgnoresSurroundingWhitespace() throws Exception {
        String adminToken = registerAndGetToken(uniqueEmail("spaceadmin"), "Space Admin");
        String inviteCode = postJson("/api/families", adminToken, "{\"name\":\"Space Family\"}")
                .at("/data/family/inviteCode").asText();

        String joinerToken = registerAndGetToken(uniqueEmail("spacejoiner"), "Space Joiner");

        // U+00A0 不换行空格：从网页/微信复制时最常见
        String padded = "\u00A0 " + inviteCode + " \u3000";
        JsonNode joined = postJson("/api/families/join", joinerToken,
                "{\"inviteCode\":\"" + padded + "\"}");
        assertThat(joined.at("/code").asInt()).isZero();
    }

    // ==================================================================
    // 5. 并发注册（疑点 2b / 2d 的回归断言）
    // ==================================================================

    @Test
    @DisplayName("并发注册同一邮箱的不同大小写：只能成功一个，且库里只有一行（疑点 2d 回归）")
    void concurrentSameEmailDifferentCaseCreatesOneRow() throws Exception {
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String canonical = "race" + tag + "@race.test";

        // 4 个大小写变体同时打，全部指向同一个逻辑邮箱
        String[] variants = {
                canonical,
                canonical.toUpperCase(java.util.Locale.ROOT),
                "Race" + tag + "@Race.Test",
                "RACE" + tag + "@race.test"
        };

        java.util.List<Integer> statuses = raceRegister(variants);

        long succeeded = statuses.stream().filter(s -> s == 200).count();
        assertThat(succeeded)
                .as("同一邮箱并发注册只能成功一次，实际状态码=%s", statuses)
                .isEqualTo(1);
        assertThat(statuses)
                .as("失败方必须是 400（干净的 40001），不能是 500 —— 500 就是本 bug 的原症状")
                .allSatisfy(s -> assertThat(s).isIn(200, 400));

        long rows = userRepository.findAll().stream()
                .filter(u -> canonical.equalsIgnoreCase(u.getEmail()))
                .count();
        assertThat(rows)
                .as("库里必须只有 1 行 —— 修复前这里是 4 行（没有唯一约束）")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("并发注册同 local-part 的不同邮箱：全部成功，且不会出现 500（疑点 2b 回归）")
    void concurrentSameLocalPartAllSucceed() throws Exception {
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 10);

        // 这些邮箱都能通过校验、local-part 归一化后都推出同一个 username 基名。
        // 唯一约束是 username（不是 email），所以必然有人撞名 → 必须靠重试换名，
        // 而不是把 DataIntegrityViolationException 冒成 500。
        String[] emails = new String[5];
        for (int i = 0; i < emails.length; i++) {
            emails[i] = "samename" + tag + "@h" + i + ".test";
        }

        java.util.List<Integer> statuses = raceRegister(emails);

        assertThat(statuses)
                .as("同 local-part 并发注册不应出现 500（修复前 5 个线程里 4 个是 500），实际=%s", statuses)
                .allSatisfy(s -> assertThat(s).isEqualTo(200));

        long rows = userRepository.findAll().stream()
                .filter(u -> u.getEmail() != null && u.getEmail().contains("samename" + tag + "@"))
                .count();
        assertThat(rows).as("5 个账号都要落库").isEqualTo(5);

        // username 必须两两不同（否则唯一约束早该拦下）
        long distinctUsernames = userRepository.findAll().stream()
                .filter(u -> u.getEmail() != null && u.getEmail().contains("samename" + tag + "@"))
                .map(User::getUsername)
                .distinct()
                .count();
        assertThat(distinctUsernames).as("username 必须互不相同").isEqualTo(5);
    }

    // ==================================================================
    // 6. 唯一约束的配套断言（疑点 2d）
    // ==================================================================

    @Test
    @DisplayName("username 通道连续注册（email=NULL）不被 uk_user_email 拦（疑点 2d 的副作用验证）")
    void usernameChannelAllowsMultipleNullEmails() throws Exception {
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"legacy" + tag + i + "\","
                                    + "\"password\":\"" + PASSWORD + "\",\"nickname\":\"L" + i + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }

        long nullEmailRows = userRepository.findAll().stream()
                .filter(u -> u.getEmail() == null)
                .count();
        assertThat(nullEmailRows)
                .as("加 uk_user_email 后，多个 NULL 邮箱必须仍能共存（H2/PG 的唯一约束不比较 NULL）")
                .isGreaterThanOrEqualTo(3);
    }

    // ==================================================================
    // 辅助方法
    // ==================================================================

    /** 唯一邮箱；用独立域名，避免与演示数据或历史测试数据相撞。 */
    private static String uniqueEmail(String prefix) {
        return prefix + "." + UUID.randomUUID().toString().replace("-", "")
                .substring(0, 12) + "@flowtest.local";
    }

    private static String registerBody(String email, String nickname) {
        return "{\"email\":\"" + email + "\","
                + "\"password\":\"" + PASSWORD + "\","
                + "\"nickname\":\"" + nickname + "\"}";
    }

    private String registerAndGetToken(String email, String nickname) throws Exception {
        JsonNode body = postJson("/api/auth/register", null, registerBody(email, nickname));
        assertThat(body.at("/code").asInt()).as("前置注册必须成功：%s", body).isZero();
        return body.at("/data/token").asText();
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
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    /**
     * 同时打出若干注册请求，返回各自的 HTTP 状态码。
     *
     * <p>用 {@code CountDownLatch} 作为起跑闸门，尽量让所有线程在同一瞬间进入
     * Service——否则测出来的是「串行注册」，并发 bug 根本不会显形。
     */
    private java.util.List<Integer> raceRegister(String[] emails) throws Exception {
        int threads = emails.length;
        java.util.concurrent.CountDownLatch startGate = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch doneGate = new java.util.concurrent.CountDownLatch(threads);
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(threads);
        java.util.concurrent.atomic.AtomicIntegerArray statuses =
                new java.util.concurrent.atomic.AtomicIntegerArray(threads);

        for (int i = 0; i < threads; i++) {
            final int index = i;
            pool.submit(() -> {
                try {
                    startGate.await();
                    statuses.set(index, mockMvc.perform(post("/api/auth/register")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(registerBody(emails[index], "Race " + index)))
                            .andReturn().getResponse().getStatus());
                } catch (Throwable t) {
                    // 999 = 请求本身抛异常（不是干净的 HTTP 响应）
                    statuses.set(index, 999);
                } finally {
                    doneGate.countDown();
                }
            });
        }

        startGate.countDown();
        assertThat(doneGate.await(120, java.util.concurrent.TimeUnit.SECONDS))
                .as("并发注册必须在 120s 内全部返回")
                .isTrue();
        pool.shutdownNow();

        java.util.List<Integer> out = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            out.add(statuses.get(i));
        }
        return out;
    }
}
