package com.menuloop.decision;

import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.decision.dto.DecisionRequests;
import com.menuloop.decision.dto.DecisionViews;
import com.menuloop.domain.enums.CycleStatus;
import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.MealType;
import com.menuloop.domain.enums.VetoType;
import com.menuloop.domain.enums.VoteChoice;
import com.menuloop.domain.model.Family;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.Meal;
import com.menuloop.domain.model.Menu;
import com.menuloop.domain.model.MenuCycle;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.RecipeIngredient;
import com.menuloop.domain.model.User;
import com.menuloop.domain.model.UserPreferences;
import com.menuloop.domain.model.Vote;
import com.menuloop.recipe.dto.RecipeView;
import com.menuloop.repository.FamilyRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.MenuCycleRepository;
import com.menuloop.repository.MenuRepository;
import com.menuloop.repository.RecipeRepository;
import com.menuloop.repository.UserPreferencesRepository;
import com.menuloop.repository.UserRepository;
import com.menuloop.repository.VoteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 共识决策服务（契约 {@code 02} §E · v1.9.0，需求 E01–E10）。
 *
 * <h3>本类只做「装载 + 编排」，全部算法在 {@link ConsensusEngine}</h3>
 *
 * 契约 {@code 15} §1.1 的教训是：算法留在服务层里，测试就只能自带副本；
 * 因此 {@code requiredParticipants} / {@code checkQuorum} / {@code classify} /
 * {@code computeAvg} / {@code suggestMenu} / {@code settleBlocker} 全部是
 * {@link ConsensusEngine} 的<b>纯静态函数</b>，本类一处都不重写。
 *
 * <h3>五条落地裁定</h3>
 *
 * <ul>
 *   <li><b>E-a</b>：同家庭已有非终态周期 → {@code 40911}；{@code deadline} 早于当前 → {@code 40007}；
 *       非本家庭成员 → {@code 40301}；候选集创建后只读（没有更新候选的端点，只有 {@code restart}）。</li>
 *   <li><b>E-b 懒结算</b>：{@code GET /progress} / {@code GET /results} 发现
 *       「{@code VOTING} 且已过 deadline」就地结算；显式 {@code POST /settle} 保留且幂等。
 *       判定顺序<b>先门槛（40903）后可用候选（40904）</b>。</li>
 *   <li><b>E-c</b>：{@code confirm} 的 {@code recipeIds} 省略 → {@code suggestMenu}；
 *       {@code expectedDiners = memberIds.size()}；须 {@code SETTLED} 否则 {@code 40904}；
 *       含 {@code EXCLUDED_HARD} → {@code 40904}；重复 confirm 幂等返回同一 menu。</li>
 *   <li><b>E-d</b>：{@code restart} 复制 candidateRecipeIds/memberIds/targetDate/mealType，
 *       {@code deadline = now + 原时长}（下限 1 小时），新周期 {@code DRAFT}，
 *       原周期 {@code RESTARTED} 并记 {@code restartedToCycleId}，<b>投票不复制</b>。</li>
 *   <li><b>E-e / E-f</b>：门槛与 {@code neededCount} 均走 {@link ConsensusEngine}，本类不重算。</li>
 * </ul>
 */
@Service
public class DecisionService {

    private static final Logger log = LoggerFactory.getLogger(DecisionService.class);

    /** 契约 {@code 03}：{@code recipeIds} 长度 1–20。 */
    private static final int MAX_CANDIDATES = 20;

    /** E-d：重启周期的时长下限（契约 {@code 02} §E v1.9.0）。 */
    private static final Duration MIN_RESTART_WINDOW = Duration.ofHours(1);

    /** 非终态：同一家庭同时只能有一个（契约 {@code 01} §1.7）。 */
    private static final List<CycleStatus> ACTIVE_STATUSES =
            List.of(CycleStatus.DRAFT, CycleStatus.VOTING, CycleStatus.SETTLED);

    private final MenuCycleRepository cycleRepository;
    private final VoteRepository voteRepository;
    private final MenuRepository menuRepository;
    private final RecipeRepository recipeRepository;
    private final IngredientRepository ingredientRepository;
    private final UserRepository userRepository;
    private final UserPreferencesRepository preferencesRepository;
    private final FamilyRepository familyRepository;

    public DecisionService(MenuCycleRepository cycleRepository,
                           VoteRepository voteRepository,
                           MenuRepository menuRepository,
                           RecipeRepository recipeRepository,
                           IngredientRepository ingredientRepository,
                           UserRepository userRepository,
                           UserPreferencesRepository preferencesRepository,
                           FamilyRepository familyRepository) {
        this.cycleRepository = cycleRepository;
        this.voteRepository = voteRepository;
        this.menuRepository = menuRepository;
        this.recipeRepository = recipeRepository;
        this.ingredientRepository = ingredientRepository;
        this.userRepository = userRepository;
        this.preferencesRepository = preferencesRepository;
        this.familyRepository = familyRepository;
    }

    // ==================================================================
    // E01 · 创建周期
    // ==================================================================

    /**
     * {@code POST /api/decisions}（ADMIN 由 Controller 保证）。
     *
     * <p>校验顺序是刻意的：<b>参数 → 候选归属 → 成员归属 → deadline → 家庭占用</b>。
     * 若先判「已有进行中周期」，一个参数完全错误的请求会收到 {@code 40911}，
     * 前端据此提示「已有投票进行中」——但用户其实只是漏传了 {@code recipeIds}。
     */
    @Transactional
    public DecisionViews.CycleView create(String familyId, DecisionRequests.Create request) {
        if (request == null || request.recipeIds() == null || request.recipeIds().isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "recipeIds is required");
        }
        List<String> recipeIds = distinctNonBlank(request.recipeIds());
        if (recipeIds.isEmpty() || recipeIds.size() > MAX_CANDIDATES) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                    "recipeIds must contain 1-" + MAX_CANDIDATES + " items");
        }
        if (request.memberIds() == null || request.memberIds().isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "memberIds is required");
        }
        if (request.targetDate() == null) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "targetDate is required");
        }
        MealType mealType = parseMealType(request.mealType());
        if (request.deadline() == null) {
            throw new ApiException(ErrorCode.INVALID_DEADLINE);
        }
        // 截止时间必须晚于服务器当前时间（契约 03 / 02 §E v1.9.0 E-a）
        if (!request.deadline().isAfter(OffsetDateTime.now())) {
            throw new ApiException(ErrorCode.INVALID_DEADLINE);
        }

        // 候选归属：本家庭自建 或 预置库；其余一律 40301（不返回 404，避免枚举）
        for (String recipeId : recipeIds) {
            if (!recipeRepository.isAccessible(recipeId, familyId)) {
                throw new ApiException(ErrorCode.FAMILY_ISOLATED);
            }
        }
        // 用餐成员必须是本家庭成员（E-a）
        List<String> memberIds = distinctNonBlank(request.memberIds());
        List<User> members = userRepository.findAllById(memberIds);
        if (members.size() != memberIds.size()) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        for (User member : members) {
            if (!familyId.equals(member.getFamilyId())) {
                throw new ApiException(ErrorCode.FAMILY_ISOLATED);
            }
        }

        // 同一家庭已有非终态周期 → 40911
        Optional<MenuCycle> active = cycleRepository
                .findFirstByFamilyIdAndStatusInOrderByCreatedAtDesc(familyId, ACTIVE_STATUSES);
        if (active.isPresent()) {
            throw new ApiException(ErrorCode.ACTIVE_CYCLE_EXISTS);
        }

        MenuCycle cycle = new MenuCycle(familyId, request.targetDate(), mealType, request.deadline());
        cycle.setMemberIds(new LinkedHashSet<>(memberIds));
        cycle.setCandidateRecipeIds(new LinkedHashSet<>(recipeIds));
        cycle = cycleRepository.save(cycle);

        bindCurrentCycle(familyId, cycle.getId());
        log.info("[Decision] 周期 {} 已创建（family={}, 候选 {} 道, 成员 {} 人）",
                cycle.getId(), familyId, recipeIds.size(), memberIds.size());
        return toCycleView(cycle, loadCandidates(cycle));
    }

    // ==================================================================
    // E02 · 发布投票
    // ==================================================================

    /**
     * {@code POST /api/decisions/{id}/publish}：{@code DRAFT → VOTING}。
     *
     * <p>重复 publish 幂等返回当前周期（已是 {@code VOTING}）：
     * 前端重试不应看到「状态冲突」，因为目标状态已经达成。
     *
     * <p>发布时<b>不重跑</b> D05 过滤：契约 {@code 04} §7 明确
     * {@code systemHard} 在结算时还有第二道防线（防止候选被手工调整绕过），
     * 这里重复过滤只会让「候选集创建后只读」出现两套真相。
     */
    @Transactional
    public DecisionViews.CycleView publish(String familyId, String cycleId) {
        MenuCycle cycle = requireCycle(familyId, cycleId);
        if (cycle.getStatus() == CycleStatus.VOTING) {
            return toCycleView(cycle, loadCandidates(cycle));
        }
        if (cycle.getStatus() != CycleStatus.DRAFT) {
            throw new ApiException(ErrorCode.NO_VALID_CANDIDATES,
                    "Cycle is not in DRAFT, cannot publish");
        }
        cycle.setStatus(CycleStatus.VOTING);
        cycle = cycleRepository.save(cycle);
        bindCurrentCycle(familyId, cycle.getId());
        return toCycleView(cycle, loadCandidates(cycle));
    }

    // ==================================================================
    // E03 / E06 · 提交或修改投票
    // ==================================================================

    /**
     * {@code POST /api/decisions/{id}/votes}：upsert（重复提交 = 更新，不新增）。
     *
     * <p>截止判定只用<b>服务器时间</b>（{@link MenuCycle#isVotingClosed()}），
     * 不读客户端时间——否则改本机时钟就能改票。
     *
     * <p>{@code HARD} 否决只允许来自「确实设置了过敏/长期忌口」的成员
     * （契约 {@code 03} 校验表）；否则 {@code 40001}，
     * 防止有人用 HARD 票任意否决别人的菜。
     */
    @Transactional
    public DecisionViews.ProgressView submitVotes(String familyId, String cycleId,
                                                  String userId, DecisionRequests.SubmitVotes request) {
        MenuCycle cycle = requireCycle(familyId, cycleId);
        requireVotingOpen(cycle);

        if (!cycle.getMemberIds().contains(userId)) {
            // 不在用餐成员里 = 无权对该周期投票（跨家庭与「非参与者」同码，避免枚举）
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        if (request == null || request.votes() == null || request.votes().isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "votes is required");
        }

        boolean hasHardRestriction = !hardForbiddenOf(userId).isEmpty();
        Set<String> candidates = cycle.getCandidateRecipeIds();

        // 先全量校验，再统一落库：避免「前 3 条合法已写入、第 4 条非法报错」
        // 留下半截状态（一次请求要么全生效，要么全不生效）。
        List<Vote> toSave = new ArrayList<>();
        Set<String> seenRecipeIds = new LinkedHashSet<>();
        for (DecisionRequests.VoteInput input : request.votes()) {
            if (input == null || input.recipeId() == null || input.recipeId().isBlank()) {
                throw new ApiException(ErrorCode.INVALID_PARAMETERS, "votes[].recipeId is required");
            }
            String recipeId = input.recipeId().trim();
            if (!candidates.contains(recipeId)) {
                // 候选集创建后只读：不属于候选的菜名不能投票
                throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                        "recipeId is not a candidate of this cycle");
            }
            if (!seenRecipeIds.add(recipeId)) {
                throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                        "duplicate recipeId in one request");
            }
            VoteChoice choice = parseChoice(input.choice());
            VetoType vetoType = parseVetoType(input.vetoType());
            FeedbackReason reason = parseReason(input.reason());
            if (vetoType == VetoType.HARD && !hasHardRestriction) {
                throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                        "HARD veto requires an allergy or long-term restriction");
            }
            toSave.add(new Vote(cycle.getId(), recipeId, userId, choice, vetoType, reason));
        }

        for (Vote incoming : toSave) {
            // 唯一键 (cycle_id, recipe_id, member_id) 保证每成员每菜至多一条：
            // 存在则更新（策略 A 的可重入语义），不存在则新增。
            Optional<Vote> existing = voteRepository.findByCycleIdAndRecipeIdAndMemberId(
                    cycle.getId(), incoming.getRecipeId(), userId);
            if (existing.isPresent()) {
                Vote vote = existing.get();
                vote.setChoice(incoming.getChoice());
                vote.setVetoType(incoming.getVetoType());
                vote.setReason(incoming.getReason());
                voteRepository.save(vote);
            } else {
                voteRepository.save(incoming);
            }
        }

        return buildProgress(cycle, userId);
    }

    // ==================================================================
    // E06 · 投票进度（E-b 懒结算）
    // ==================================================================

    /**
     * {@code GET /api/decisions/{id}/progress}。
     *
     * <p>发现「{@code VOTING} 且已过 deadline」时就地结算（E-b）。
     * 懒结算<b>永不因为这个 GET 而失败</b>：门槛不足时状态保持 {@code VOTING}
     * 并照常返回 {@code participantCount}/{@code notVoted}，
     * 让用户看到「还差谁」并走 {@code restart}。
     * 若这里直接抛 {@code 40903}，投票页会在截止瞬间变成错误页，
     * 恰好剥夺了用户唯一能自救的信息。
     */
    @Transactional
    public DecisionViews.ProgressView progress(String familyId, String cycleId, String userId) {
        MenuCycle cycle = requireCycle(familyId, cycleId);
        cycle = lazySettle(cycle);
        return buildProgress(cycle, userId);
    }

    // ==================================================================
    // GET /api/decisions/{id} · 周期元信息 + 候选
    // ==================================================================

    /**
     * {@code GET /api/decisions/{id}}（契约 {@code 02} §E v1.2 新增）。
     *
     * <p>UI06 靠这个端点渲染投票卡片：{@code /progress} 契约上<b>不带</b>候选数组，
     * 只有这里带 {@code candidates[].name / imageUrl / ingredients}。
     */
    @Transactional
    public DecisionViews.CycleView detail(String familyId, String cycleId) {
        MenuCycle cycle = requireCycle(familyId, cycleId);
        cycle = lazySettle(cycle);
        return toCycleView(cycle, loadCandidates(cycle));
    }

    // ==================================================================
    // E07 · 共识统计
    // ==================================================================

    /**
     * {@code GET /api/decisions/{id}/results}。
     *
     * <p><b>永不抛 {@code 40904}</b>（契约 {@code 02} §E v1.5.0 裁定）：
     * {@code 40904} 是写操作失败信号，不是查询结果的表达。若这里抛错，
     * 前端就无法展示「为什么全被排除」——而那正是用户最需要看到的信息
     * （原型 42 屏 *All candidates excluded* 就是干这个的）。
     * 因此全部候选被硬排除时，照常返回 {@code items}（含 {@code EXCLUDED_HARD}）。
     */
    @Transactional
    public VoteResult results(String familyId, String cycleId) {
        MenuCycle cycle = requireCycle(familyId, cycleId);
        cycle = lazySettle(cycle);
        return buildResults(cycle);
    }

    // ==================================================================
    // E08 · 结算（幂等）
    // ==================================================================

    /**
     * {@code POST /api/decisions/{id}/settle}。
     *
     * <p>幂等：已 {@code SETTLED} 直接返回当前结果，不重复变更状态（E-b）。
     *
     * <p>判定顺序<b>先门槛（{@code 40903}）后可用候选（{@code 40904}）</b>：
     * 若先判候选，「2 人投票但全是差评」会被报成「没有候选」，
     * 而真正的问题是「票数不够」——两者用户动作完全不同
     * （前者重新选菜，后者再叫人来投票）。
     */
    @Transactional
    public DecisionViews.SettleEnvelope settle(String familyId, String cycleId) {
        MenuCycle cycle = requireCycle(familyId, cycleId);
        if (cycle.getStatus() != CycleStatus.VOTING) {
            // 契约 04 §9：ASSERT status == VOTING ELSE 幂等返回当前结果。
            // 已 SETTLED 的重复 settle 不重复变更状态（E-b 幂等），也不报 409xx。
            VoteResult current = buildResults(cycle);
            return new DecisionViews.SettleEnvelope(
                    toCycleView(cycle, loadCandidates(cycle)),
                    current.withSettled(isSettledLike(cycle.getStatus())));
        }

        VoteResult computed = buildResults(cycle);
        ConsensusEngine.SettleBlocker blocker = ConsensusEngine.settleBlocker(computed);
        switch (blocker) {
            case INSUFFICIENT_PARTICIPANTS -> throw new ApiException(
                    ErrorCode.INSUFFICIENT_PARTICIPANTS);
            case NO_VALID_CANDIDATES -> throw new ApiException(ErrorCode.NO_VALID_CANDIDATES);
            case NONE -> {
                cycle.setStatus(CycleStatus.SETTLED);
                cycle = cycleRepository.save(cycle);
                log.info("[Decision] 周期 {} 已结算：参与者 {}/{}，候选 {} 道",
                        cycle.getId(), computed.participantCount(),
                        cycle.getMemberIds().size(), computed.items().size());
            }
        }
        VoteResult results = buildResults(cycle);
        return new DecisionViews.SettleEnvelope(toCycleView(cycle, loadCandidates(cycle)), results);
    }

    // ==================================================================
    // E09 · 确认菜单
    // ==================================================================

    /**
     * {@code POST /api/decisions/{id}/confirm}（E-c）。
     *
     * <ul>
     *   <li>周期须为 {@code SETTLED}，否则 {@code 40904}；</li>
     *   <li>{@code recipeIds} 省略 → 取 {@code suggestMenu(results)}；</li>
     *   <li>{@code recipeIds} 含 {@code EXCLUDED_HARD} → {@code 40904}（过敏菜永不能确认）；</li>
     *   <li>{@code expectedDiners = cycle.memberIds.size()}；</li>
     *   <li>幂等（策略 A）：重复 confirm 返回首次创建的同一 menu，不新建第二份。</li>
     * </ul>
     */
    @Transactional
    public DecisionViews.ConfirmEnvelope confirm(String familyId, String cycleId,
                                                 DecisionRequests.Confirm request) {
        MenuCycle cycle = requireCycle(familyId, cycleId);

        // 幂等（策略 A）必须在状态守卫<b>之前</b>判定：
        // 首次 confirm 会把状态推到 CONFIRMED，若先判「必须 SETTLED」，
        // 第二次 confirm 就会得到 40904 —— 那是「失败」而非「幂等返回首次结果」，
        // 前端的重试会变成错误提示，用户体验是「确认成功了却报没有候选」。
        Optional<Menu> existingMenu = menuRepository.findByFamilyIdAndCycleId(familyId, cycle.getId());
        if (existingMenu.isPresent()) {
            return new DecisionViews.ConfirmEnvelope(
                    toMenuView(existingMenu.get()), toCycleView(cycle, List.of()));
        }

        if (cycle.getStatus() != CycleStatus.SETTLED) {
            throw new ApiException(ErrorCode.NO_VALID_CANDIDATES,
                    "Cycle must be SETTLED before confirming the menu");
        }

        VoteResult results = buildResults(cycle);
        List<String> chosen;
        if (request == null || request.recipeIds() == null || request.recipeIds().isEmpty()) {
            chosen = ConsensusEngine.suggestMenu(results, cycle.getMemberIds().size());
        } else {
            chosen = distinctNonBlank(request.recipeIds());
            // 候选集之外的菜不能确认（防止绕过共识结果手工塞菜）
            for (String recipeId : chosen) {
                if (!cycle.getCandidateRecipeIds().contains(recipeId)) {
                    throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                            "recipeId is not a candidate of this cycle");
                }
            }
        }

        // 硬性排除的菜永不能进入正式菜单（E04 的最终防线）
        Set<String> hardExcluded = new LinkedHashSet<>();
        for (VoteResult.Item item : results.items()) {
            if (item.consensus() == com.menuloop.domain.enums.ConsensusLevel.EXCLUDED_HARD) {
                hardExcluded.add(item.recipeId());
            }
        }
        for (String recipeId : chosen) {
            if (hardExcluded.contains(recipeId)) {
                throw new ApiException(ErrorCode.NO_VALID_CANDIDATES,
                        "A hard-excluded recipe cannot be confirmed");
            }
        }
        if (chosen.isEmpty()) {
            throw new ApiException(ErrorCode.NO_VALID_CANDIDATES);
        }

        int expectedDiners = cycle.getMemberIds().size();
        Menu menu = new Menu(familyId, cycle.getId(), cycle.getTargetDate(), cycle.getMealType());
        for (String recipeId : chosen) {
            // Meal 构造器会从 menu 继承 familyId（F 模块据此做隔离）；
            // expectedDiners = 用餐成员数（契约 02 §E v1.9.0 E-c）
            menu.addMeal(new Meal(menu, recipeId, expectedDiners));
        }
        menu = menuRepository.save(menu);

        cycle.setStatus(CycleStatus.CONFIRMED);
        cycle = cycleRepository.save(cycle);
        bindCurrentCycle(familyId, null);

        log.info("[Decision] 周期 {} 已确认：菜单 {}，{} 道菜，每餐 {} 人",
                cycle.getId(), menu.getId(), chosen.size(), expectedDiners);
        return new DecisionViews.ConfirmEnvelope(
                toMenuView(menu), toCycleView(cycle, List.of()));
    }

    // ==================================================================
    // E10 · 重新发起
    // ==================================================================

    /**
     * {@code POST /api/decisions/{id}/restart}（E-d）。
     *
     * <pre>
     * 新周期：复制 candidateRecipeIds / memberIds / targetDate / mealType
     *         deadline = now + 原时长（原时长 = 原 deadline − 原 createdAt，下限 1 小时）
     *         状态 DRAFT
     * 原周期：RESTARTED，记 restartedToCycleId
     * 投票：  【不复制】—— 新一轮从零开始投票（契约 02 §E v1.9.0 E-d）
     * </pre>
     *
     * <p>重复 restart 幂等：已 {@code RESTARTED} 直接返回当初创建的新周期 ID，
     * 不会每次调用都派生一个新周期（否则连点两下会建出三个 DRAFT）。
     */
    @Transactional
    public DecisionViews.RestartEnvelope restart(String familyId, String cycleId) {
        MenuCycle cycle = requireCycle(familyId, cycleId);

        if (cycle.getStatus() == CycleStatus.RESTARTED && cycle.getRestartedToCycleId() != null) {
            MenuCycle existing = requireCycle(familyId, cycle.getRestartedToCycleId());
            return new DecisionViews.RestartEnvelope(
                    toCycleView(cycle, List.of()), existing.getId());
        }
        if (cycle.getStatus() == CycleStatus.CONFIRMED) {
            // CONFIRMED 是终态，禁止回退（契约 01 §1.7 / §3）。
            // 已确认后要换菜单属于「新建周期」，不是 restart。
            throw new ApiException(ErrorCode.NO_VALID_CANDIDATES,
                    "Cycle is already confirmed, create a new cycle instead");
        }

        OffsetDateTime now = OffsetDateTime.now();
        Duration window = restartWindow(cycle, now);

        MenuCycle created = new MenuCycle(familyId, cycle.getTargetDate(),
                cycle.getMealType(), now.plus(window));
        created.setMemberIds(new LinkedHashSet<>(cycle.getMemberIds()));
        created.setCandidateRecipeIds(new LinkedHashSet<>(cycle.getCandidateRecipeIds()));
        created = cycleRepository.save(created);

        cycle.setStatus(CycleStatus.RESTARTED);
        cycle.setRestartedToCycleId(created.getId());
        cycle = cycleRepository.save(cycle);

        bindCurrentCycle(familyId, created.getId());

        log.info("[Decision] 周期 {} 重新发起 → {}（窗口 {} 分钟，投票不复制）",
                cycle.getId(), created.getId(), window.toMinutes());
        return new DecisionViews.RestartEnvelope(
                toCycleView(cycle, List.of()), created.getId());
    }

    /**
     * E-d 的时长计算：{@code 原 deadline − 原 createdAt}，下限 1 小时。
     *
     * <p>用 {@code createdAt} 而不是「现在」：投票窗口的长度是用户当初的选择
     * （例如 24 小时），重启应当还原同样的窗口，而不是把窗口变成 0。
     *
     * <p>下限 1 小时不是装饰：如果原周期是「创建后立刻重启」（原时长几分钟），
     * 照搬会让新窗口几乎立即关闭，用户根本来不及投票。
     */
    static Duration restartWindow(MenuCycle cycle, OffsetDateTime now) {
        Duration window = MIN_RESTART_WINDOW;
        OffsetDateTime deadline = cycle.getDeadline();
        OffsetDateTime createdAt = cycle.getCreatedAt();
        if (deadline != null && createdAt != null) {
            Duration original = Duration.between(createdAt, deadline);
            if (original.compareTo(MIN_RESTART_WINDOW) > 0) {
                window = original;
            }
        }
        return window;
    }

    // ==================================================================
    // 内部：懒结算
    // ==================================================================

    /**
     * E-b 懒结算：{@code VOTING} 且已过 deadline → 就地结算为 {@code SETTLED}。
     *
     * <p><b>门槛不足/候选全排除时不改状态、不抛错</b>（见 {@link #progress} 的说明）。
     * 不依赖任何后台线程或定时任务，因此演示环境重启也不会漏结算。
     */
    private MenuCycle lazySettle(MenuCycle cycle) {
        if (cycle.getStatus() != CycleStatus.VOTING || !cycle.isVotingClosed()) {
            return cycle;
        }
        VoteResult computed = buildResults(cycle);
        if (ConsensusEngine.settleBlocker(computed) != ConsensusEngine.SettleBlocker.NONE) {
            log.debug("[Decision] 周期 {} 已过截止但无法结算（门槛或候选不满足），保持 VOTING",
                    cycle.getId());
            return cycle;
        }
        cycle.setStatus(CycleStatus.SETTLED);
        MenuCycle saved = cycleRepository.save(cycle);
        log.info("[Decision] 周期 {} 已按 deadline 懒结算为 SETTLED", saved.getId());
        return saved;
    }

    private boolean isSettledLike(CycleStatus status) {
        return status == CycleStatus.SETTLED
                || status == CycleStatus.CONFIRMED
                || status == CycleStatus.RESTARTED;
    }

    // ==================================================================
    // 内部：结果与进度装载
    // ==================================================================

    /** 按 {= ConsensusEngine.computeResults} 装载并计算（不落库）。 */
    VoteResult buildResults(MenuCycle cycle) {
        List<String> memberIds = new ArrayList<>(cycle.getMemberIds());
        ConsensusEngine.HardForbidden hardForbidden = loadHardForbidden(memberIds);

        Map<String, List<Vote>> votesByRecipe = new LinkedHashMap<>();
        for (Vote vote : voteRepository.findByCycleId(cycle.getId())) {
            votesByRecipe.computeIfAbsent(vote.getRecipeId(), k -> new ArrayList<>()).add(vote);
        }

        Map<String, Recipe> recipes = loadRecipes(cycle.getCandidateRecipeIds());
        List<ConsensusEngine.CandidateVotes> candidates = new ArrayList<>();
        for (String recipeId : cycle.getCandidateRecipeIds()) {
            Recipe recipe = recipes.get(recipeId);
            Set<String> ingredientIds = recipe == null ? Set.of() : recipe.ingredientIds();
            candidates.add(new ConsensusEngine.CandidateVotes(recipeId, ingredientIds, List.of()));
        }

        Map<String, String> ingredientNames = loadIngredientNames(cloudIngredientIds(recipes, hardForbidden));

        boolean settled = isSettledLike(cycle.getStatus());
        return ConsensusEngine.computeResults(cycle.getId(), memberIds, candidates,
                votesByRecipe, hardForbidden, ingredientNames, settled);
    }

    /** 该家庭的过敏/长期忌口反向索引；成员无偏好行按空集处理（契约 14 §8.1 #16）。 */
    private ConsensusEngine.HardForbidden loadHardForbidden(List<String> memberIds) {
        ConsensusEngine.HardForbidden hardForbidden = new ConsensusEngine.HardForbidden();
        if (memberIds == null || memberIds.isEmpty()) {
            return hardForbidden;
        }
        for (UserPreferences prefs : preferencesRepository.findByMemberIdIn(memberIds)) {
            // 可能是同一成员的重复行；addMember 内部用 Set 去重，不会重复记人
            hardForbidden.addMember(prefs.getMemberId(), prefs.hardForbiddenIngredients());
        }
        return hardForbidden;
    }

    /** 单个成员的硬限制集合（HARD 票的合法性判定用）。 */
    private Set<String> hardForbiddenOf(String memberId) {
        return preferencesRepository.findByMemberId(memberId)
                .map(UserPreferences::hardForbiddenIngredients)
                .orElse(Set.of());
    }

    /** 进度视图：参与人数、已投/未投、本人票、服务器时间。 */
    private DecisionViews.ProgressView buildProgress(MenuCycle cycle, String userId) {
        List<String> memberIds = new ArrayList<>(cycle.getMemberIds());
        List<String> voters = voteRepository.findDistinctVoterIds(cycle.getId());
        Set<String> voterSet = new LinkedHashSet<>(voters);

        List<String> notVoted = new ArrayList<>();
        for (String memberId : memberIds) {
            if (!voterSet.contains(memberId)) {
                notVoted.add(memberId);
            }
        }

        List<DecisionViews.MyVote> myVotes = new ArrayList<>();
        for (Vote vote : voteRepository.findByCycleIdAndMemberId(cycle.getId(), userId)) {
            myVotes.add(new DecisionViews.MyVote(
                    vote.getRecipeId(), vote.getChoice(), vote.getVetoType(), vote.getReason()));
        }

        return new DecisionViews.ProgressView(
                cycle.getId(),
                cycle.getStatus(),
                memberIds.size(),
                voterSet.size(),
                voters,
                notVoted,
                cycle.getDeadline(),
                OffsetDateTime.now(), // serverTime：倒计时唯一合法基准
                myVotes,
                !myVotes.isEmpty());
    }

    /** 周期视图 + 候选精简版（含 name/imageUrl/ingredients，供 UI06 渲染卡片）。 */
    private DecisionViews.CycleView toCycleView(MenuCycle cycle, List<DecisionViews.Candidate> candidates) {
        return new DecisionViews.CycleView(
                cycle.getId(),
                cycle.getStatus(),
                cycle.getTargetDate(),
                cycle.getMealType(),
                List.copyOf(cycle.getMemberIds()),
                List.copyOf(cycle.getCandidateRecipeIds()),
                cycle.getDeadline(),
                OffsetDateTime.now(),
                cycle.getRestartedToCycleId(),
                candidates);
    }

    /**
     * 候选精简版装载。
     *
     * <p>食材名必须批量查（一次 {@code findAllById}），不得在循环里逐条查
     * （契约 {@code 14} §8.1 #18：N+1）。
     */
    private List<DecisionViews.Candidate> loadCandidates(MenuCycle cycle) {
        Map<String, Recipe> recipes = loadRecipes(cycle.getCandidateRecipeIds());
        Set<String> ingredientIds = new LinkedHashSet<>();
        for (Recipe recipe : recipes.values()) {
            ingredientIds.addAll(recipe.ingredientIds());
        }
        Map<String, String> names = loadIngredientNames(ingredientIds);

        List<DecisionViews.Candidate> candidates = new ArrayList<>();
        for (String recipeId : cycle.getCandidateRecipeIds()) {
            Recipe recipe = recipes.get(recipeId);
            if (recipe == null) {
                // 菜品被删 / ID 悬空：不吞掉这一行，否则用户看不到「少了一道菜」
                log.warn("[Decision] 周期 {} 的候选 {} 引用的菜品不存在，name 输出 null",
                        cycle.getId(), recipeId);
                candidates.add(new DecisionViews.Candidate(recipeId, null, null, List.of()));
                continue;
            }
            List<DecisionViews.IngredientLine> lines = new ArrayList<>();
            for (RecipeIngredient item : recipe.getIngredients()) {
                lines.add(new DecisionViews.IngredientLine(
                        item.getIngredientId(), names.get(item.getIngredientId())));
            }
            candidates.add(new DecisionViews.Candidate(
                    recipe.getId(), recipe.getName(), recipe.getImageUrl(), lines));
        }
        return candidates;
    }

    /** 菜单视图（与 {@code GET /api/menus/current} 的 menu 同构）。 */
    private DecisionViews.MenuView toMenuView(Menu menu) {
        List<Meal> meals = menu.getMeals() == null ? List.of() : menu.getMeals();
        Set<String> recipeIds = new LinkedHashSet<>();
        for (Meal meal : meals) {
            if (meal.getRecipeId() != null) {
                recipeIds.add(meal.getRecipeId());
            }
        }
        Map<String, Recipe> recipes = loadRecipes(recipeIds);

        List<DecisionViews.MealView> mealViews = new ArrayList<>();
        for (Meal meal : meals) {
            Recipe recipe = recipes.get(meal.getRecipeId());
            mealViews.add(new DecisionViews.MealView(
                    meal.getId(),
                    meal.getRecipeId(),
                    recipe == null ? null : recipe.getName(),
                    meal.getStatus() == null ? MealStatus.PENDING : meal.getStatus(),
                    meal.getExpectedDiners(),
                    meal.getAssigneeId()));
        }

        return new DecisionViews.MenuView(
                menu.getId(),
                menu.getCycleId(),
                menu.getTargetDate(),
                menu.getMealType(),
                mealViews,
                aggregateRequiredIngredients(meals, recipes));
    }

    /**
     * 菜单所需食材（{@code 04} §10 的 {@code required}，按 {@code (ingredientId, unit)} 聚合）。
     *
     * <p>跨维度单位<b>不相加</b>（{@code g} 与 {@code pc} 是不同维度）。
     * <b>不乘 {@code expectedDiners}</b>：契约 v1.5.0 裁定 #13，
     * 用餐人数仅展示，相乘会让采购量翻倍。
     */
    private List<DecisionViews.RequiredIngredient> aggregateRequiredIngredients(
            List<Meal> meals, Map<String, Recipe> recipes) {
        Map<String, BigDecimal> quantities = new LinkedHashMap<>();
        Map<String, String> units = new LinkedHashMap<>();
        for (Meal meal : meals) {
            Recipe recipe = recipes.get(meal.getRecipeId());
            if (recipe == null || recipe.getIngredients() == null) {
                continue;
            }
            for (RecipeIngredient item : recipe.getIngredients()) {
                if (item.getIngredientId() == null || item.getUnit() == null || item.getQuantity() == null) {
                    continue;
                }
                String unitWire = item.getUnit().wire();
                String key = item.getIngredientId() + '|' + unitWire;
                quantities.merge(key, item.getQuantity(), BigDecimal::add);
                units.put(key, unitWire);
            }
        }
        List<DecisionViews.RequiredIngredient> result = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> entry : quantities.entrySet()) {
            String key = entry.getKey();
            String ingredientId = key.substring(0, key.indexOf('|'));
            result.add(new DecisionViews.RequiredIngredient(
                    ingredientId,
                    RecipeView.wire(entry.getValue()),
                    units.get(key)));
        }
        return result;
    }

    // ==================================================================
    // 内部：装载与校验辅助
    // ==================================================================

    /**
     * 取周期并做归属校验。
     *
     * <p>不存在与跨家庭<b>同码 {@code 40301}</b>：契约 {@code 03} 明确
     * 「不区分资源不存在与资源属于其他家庭」，避免用 404/403 的差异枚举他人数据。
     */
    private MenuCycle requireCycle(String familyId, String cycleId) {
        MenuCycle cycle = cycleRepository.findById(cycleId).orElse(null);
        if (cycle == null || !familyId.equals(cycle.getFamilyId())) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        return cycle;
    }

    /** 投票窗口判定：非 VOTING（未发布/已结算）与已过截止都算「不能投票」。 */
    private void requireVotingOpen(MenuCycle cycle) {
        if (cycle.getStatus() != CycleStatus.VOTING) {
            if (cycle.getStatus() == CycleStatus.DRAFT) {
                throw new ApiException(ErrorCode.VOTING_DEADLINE_PASSED,
                        "Voting has not opened for this cycle");
            }
            throw new ApiException(ErrorCode.VOTING_DEADLINE_PASSED);
        }
        if (cycle.isVotingClosed()) {
            throw new ApiException(ErrorCode.VOTING_DEADLINE_PASSED);
        }
    }

    private Map<String, Recipe> loadRecipes(Set<String> recipeIds) {
        Map<String, Recipe> map = new LinkedHashMap<>();
        if (recipeIds == null || recipeIds.isEmpty()) {
            return map;
        }
        for (Recipe recipe : recipeRepository.findAllById(recipeIds)) {
            map.put(recipe.getId(), recipe);
        }
        return map;
    }

    /** 需要查名的食材 = 候选配方用到的 ∪ 过敏/忌口命中的（后者可能不在任何配方里）。 */
    private Set<String> cloudIngredientIds(Map<String, Recipe> recipes,
                                           ConsensusEngine.HardForbidden hardForbidden) {
        Set<String> ids = new LinkedHashSet<>();
        for (Recipe recipe : recipes.values()) {
            ids.addAll(recipe.ingredientIds());
        }
        if (hardForbidden != null) {
            ids.addAll(hardForbidden.ingredientIds());
        }
        return ids;
    }

    /**
     * 批量取食材名（禁止 N+1）。
     *
     * <p>过敏食材常常<b>不在任何菜品配方里出现</b>（例如 Peanut 只被一道菜用到），
     * 所以调用方必须把 {@code hardForbidden} 的食材也塞进来，
     * 否则 {@code excludeReason} 会退化成 {@code "Allergy: i_01M90..."}——
     * 模块 D 已经为这个坑付过一次代价（契约 01 §2.8 的示例是 {@code "Allergy: peanut"}）。
     */
    private Map<String, String> loadIngredientNames(Set<String> ingredientIds) {
        Map<String, String> names = new LinkedHashMap<>();
        if (ingredientIds == null || ingredientIds.isEmpty()) {
            return names;
        }
        for (Ingredient ingredient : ingredientRepository.findAllById(ingredientIds)) {
            names.put(ingredient.getId(), ingredient.getName());
        }
        return names;
    }

    /** 更新家庭指向的当前非终态周期（{@code FamilyView.currentCycleId}）。 */
    private void bindCurrentCycle(String familyId, String cycleId) {
        Optional<Family> family = familyRepository.findById(familyId);
        family.ifPresent(f -> {
            f.setCurrentCycleId(cycleId);
            familyRepository.save(f);
        });
    }

    private static List<String> distinctNonBlank(List<String> values) {
        Set<String> seen = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                seen.add(value.trim());
            }
        }
        return new ArrayList<>(seen);
    }

    private static MealType parseMealType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "mealType is required");
        }
        try {
            return MealType.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Invalid mealType");
        }
    }

    private static VoteChoice parseChoice(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "votes[].choice is required");
        }
        try {
            return VoteChoice.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Invalid choice");
        }
    }

    /** {@code vetoType} 省略即 {@code NONE}（契约 01 §1.9）。 */
    private static VetoType parseVetoType(String raw) {
        if (raw == null || raw.isBlank()) {
            return VetoType.NONE;
        }
        try {
            return VetoType.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Invalid vetoType");
        }
    }

    /**
     * {@code reason} 可空（普通 {@code NO} 不传原因）。
     *
     * <p>注意 {@code OTHER} 是<b>合法值</b>：前端 UI06 的软否决有
     * 「Tired of it」→ {@code TIRED_OF_IT} 与「Don't like it」→ {@code OTHER} 两项，
     * {@code FeedbackReason} 里没有「不喜欢」，{@code OTHER} 是最贴近的取值。
     * 这里绝不能把它当非法枚举拒成 {@code 40001}。
     */
    private static FeedbackReason parseReason(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return FeedbackReason.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Invalid reason");
        }
    }
}
