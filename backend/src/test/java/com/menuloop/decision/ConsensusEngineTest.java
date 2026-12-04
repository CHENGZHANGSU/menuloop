package com.menuloop.decision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.menuloop.domain.enums.ConsensusLevel;
import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.VetoType;
import com.menuloop.domain.enums.VoteChoice;
import com.menuloop.domain.model.Vote;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 共识引擎单元测试（契约 {@code 04} §16 #6 / #7 / #8 / #9-前置 / E04，契约 {@code 15} §4 强制）。
 *
 * <h3>反假绿声明</h3>
 *
 * 本测试<b>直接 import 生产类</b> {@link ConsensusEngine}，方法体里<b>不存在</b>任何
 * {@code quorumMet()} / {@code classify()} / 平均分公式的副本 ——
 * 这正是契约 {@code 15} §1.1 点名的问题（旧 {@code VoteScoringTest} 自带副本，
 * 生产代码改错了测试照样绿）。
 *
 * <p>每条测试的注释写明「改哪一行会红」，对应契约 {@code 15} §2.2。
 */
class ConsensusEngineTest {

    private static final String CYCLE = "c_test";

    // ==================================================================
    // 构造辅助（用生产实体的真实计分，不用魔法数字）
    // ==================================================================

    /** 用 {@link VoteChoice} 造一张票：2→WANT、1→OKAY、-1→NO。 */
    private static Vote vote(String memberId, String recipeId, int score) {
        VoteChoice choice = switch (score) {
            case 2 -> VoteChoice.WANT;
            case 1 -> VoteChoice.OKAY;
            case -1 -> VoteChoice.NO;
            default -> throw new IllegalArgumentException("契约只有 2/1/-1 三种分值：" + score);
        };
        return new Vote(CYCLE, recipeId, memberId, choice, VetoType.NONE, null);
    }

    /** 造一条硬否决票（vetoType = HARD）。 */
    private static Vote hardVeto(String memberId, String recipeId) {
        return new Vote(CYCLE, recipeId, memberId, VoteChoice.NO, VetoType.HARD, null);
    }

    private static List<Vote> votesOf(String recipeId, int... scores) {
        List<Vote> votes = new ArrayList<>();
        for (int i = 0; i < scores.length; i++) {
            votes.add(vote("u_" + (i + 1), recipeId, scores[i]));
        }
        return votes;
    }

    private static BigDecimal avgOf(int... scores) {
        return ConsensusEngine.computeAvg(votesOf("r_1", scores));
    }

    // ==================================================================
    // #6 · 共识分类边界（1.5 与 0 两个点，两侧都要）
    // ==================================================================

    @Test
    @DisplayName("#6.1 平均分恰为 1.5 → HIGH_CONSENSUS（边界含等于）")
    void avgExactlyOnePointFiveIsHighConsensus() {
        BigDecimal avg = avgOf(2, 1);            // (2+1)/2 = 1.5
        assertThat(avg).isEqualByComparingTo("1.50");
        // 若把 ConsensusEngine.classify 的第一处比较 >= 改成 >，这里会变 DISPUTED → 红
        assertThat(ConsensusEngine.classify(avg)).isEqualTo(ConsensusLevel.HIGH_CONSENSUS);
    }

    @Test
    @DisplayName("#6.2 平均分 1.0 → DISPUTED（1.5 之下第一档）")
    void avgOneIsDisputed() {
        BigDecimal avg = avgOf(2, -1, 2);        // 3/3 = 1.0
        assertThat(avg).isEqualByComparingTo("1.00");
        assertThat(ConsensusEngine.classify(avg)).isEqualTo(ConsensusLevel.DISPUTED);
    }

    @Test
    @DisplayName("#6.3 平均分恰为 0 → NOT_RECOMMENDED（边界不含等于）")
    void avgExactlyZeroIsNotRecommended() {
        BigDecimal avg = avgOf(1, -1);           // 0/2 = 0
        assertThat(avg).isEqualByComparingTo("0.00");
        // 若把 classify 的 compareTo(ZERO) > 0 改成 >= 0，这里会变 DISPUTED → 红
        // （这正是契约 15 §1.1 记录过「测试不会红」的那个 bug）
        assertThat(ConsensusEngine.classify(avg)).isEqualTo(ConsensusLevel.NOT_RECOMMENDED);
    }

    @Test
    @DisplayName("#6.4 平均分 0.33 → DISPUTED（0 之上第一档）")
    void avgJustAboveZeroIsDisputed() {
        BigDecimal avg = avgOf(1, 1, -1);        // 1/3 = 0.333… → HALF_UP 2dp = 0.33
        assertThat(avg).isEqualByComparingTo("0.33");
        assertThat(ConsensusEngine.classify(avg)).isEqualTo(ConsensusLevel.DISPUTED);
    }

    @Test
    @DisplayName("#6 空票 → avgScore 0.00 / NOT_RECOMMENDED（不抛异常、不返回 null）")
    void noVotesMeansZeroAndNotRecommended() {
        BigDecimal avg = ConsensusEngine.computeAvg(List.of());
        assertThat(avg).isNotNull();
        assertThat(avg).isEqualByComparingTo("0.00");
        assertThat(ConsensusEngine.classify(avg)).isEqualTo(ConsensusLevel.NOT_RECOMMENDED);
        // null 也按 0 处理，不得 NPE
        assertThat(ConsensusEngine.classify(null)).isEqualTo(ConsensusLevel.NOT_RECOMMENDED);
    }

    @Test
    @DisplayName("#6 平均分必须是 HALF_UP 2 位小数，禁止 double 尾数")
    void avgUsesHalfUpTwoDecimals() {
        // (2+2+1)/3 = 1.666666… → HALF_UP → 1.67
        BigDecimal avg = avgOf(2, 2, 1);
        assertThat(avg.toPlainString()).isEqualTo("1.67");
        // 若 computeAvg 改用 double 再 setScale，会出现 1.6699999 → 红
    }

    // ==================================================================
    // #7 · 投票门槛
    // ==================================================================

    @Test
    @DisplayName("#7 门槛：1 人投票不通过（绝对下限 2 人）")
    void singleVoterFailsQuorum() {
        // 若把 checkQuorum 的 >= 改成 >，(2,3) 那一条也会跟着红
        assertThat(ConsensusEngine.checkQuorum(1, 3)).isFalse();
    }

    @Test
    @DisplayName("#7 门槛：2/3、2/4 通过；2/6 不通过；3/6 通过")
    void quorumMatrix() {
        assertThat(ConsensusEngine.checkQuorum(2, 3)).isTrue();
        assertThat(ConsensusEngine.checkQuorum(2, 4)).isTrue();
        // ceil(6/2)=3，2 人不足 → false
        assertThat(ConsensusEngine.checkQuorum(2, 6)).isFalse();
        assertThat(ConsensusEngine.checkQuorum(3, 6)).isTrue();
    }

    @Test
    @DisplayName("E-e requiredParticipants = max(2, ceil(n/2))")
    void requiredParticipantsPinned() {
        // 若去掉 Math.max(MIN_PARTICIPANTS, …)，requiredParticipants(1) 会变 1 → 红
        assertThat(ConsensusEngine.requiredParticipants(1)).isEqualTo(2);
        assertThat(ConsensusEngine.requiredParticipants(3)).isEqualTo(2);
        assertThat(ConsensusEngine.requiredParticipants(6)).isEqualTo(3);
        assertThat(ConsensusEngine.requiredParticipants(4)).isEqualTo(2);
        assertThat(ConsensusEngine.requiredParticipants(5)).isEqualTo(3);
    }

    @Test
    @DisplayName("E-e requiredParticipants 与 quorumMet 同源：required(1)=2 时 1 人投不过")
    void requiredAndQuorumAreSameSource() {
        int required = ConsensusEngine.requiredParticipants(1);
        assertThat(required).isEqualTo(2);
        // 若二者不同源（例如 quorumMet 只算 ceil(n/2)），这里会矛盾
        assertThat(ConsensusEngine.checkQuorum(1, 1)).isFalse();
        assertThat(ConsensusEngine.checkQuorum(required, 1)).isTrue();
    }

    // ==================================================================
    // #8 · 未投票成员不计入分母
    // ==================================================================

    @Test
    @DisplayName("#8 3 名成员只有 2 票 → 平均分按 2 人算（1.5 → HIGH_CONSENSUS）")
    void nonVotersNotInDenominator() {
        // 3 名用餐成员，u_3 没投；只有 u_1/u_2 的票
        Map<String, List<Vote>> votesByRecipe = new LinkedHashMap<>();
        votesByRecipe.put("r_1", List.of(vote("u_1", "r_1", 2), vote("u_2", "r_1", 1)));

        VoteResult result = ConsensusEngine.computeResults(
                CYCLE,
                List.of("u_1", "u_2", "u_3"),
                List.of(new ConsensusEngine.CandidateVotes("r_1", Set.of("i_egg"), List.of())),
                votesByRecipe,
                new ConsensusEngine.HardForbidden(),
                Map.of("i_egg", "Egg"),
                false);

        VoteResult.Item item = result.items().get(0);
        // 若把分母换成 memberCount(3)：3/3 = 1.00 → DISPUTED，这里会红
        assertThat(item.avgScore()).isEqualByComparingTo("1.50");
        assertThat(item.consensus()).isEqualTo(ConsensusLevel.HIGH_CONSENSUS);
        // 反证：用 3 做分母确实会落到 DISPUTED，说明本用例能区分两种实现
        assertThat(ConsensusEngine.classify(new BigDecimal("1.00")))
                .isEqualTo(ConsensusLevel.DISPUTED);

        // 参与人数 = 去重投票人数（2），成员数 = 3
        assertThat(result.participantCount()).isEqualTo(2);
        assertThat(result.requiredParticipants()).isEqualTo(2);
        assertThat(result.quorumMet()).isTrue();
    }

    // ==================================================================
    // E04 · 系统级硬性排除（v1.1 A1 的核心修复）
    // ==================================================================

    @Test
    @DisplayName("E04 systemHard：无人投 HARD 票时，过敏菜仍被排除（v1.1 A1）")
    void systemHardExcludesEvenWithNoHardVote() {
        ConsensusEngine.HardForbidden hard = new ConsensusEngine.HardForbidden();
        // u_2 对 Peanut 过敏（来自 UserPreferences.hardForbiddenIngredients）
        hard.addMember("u_2", Set.of("i_peanut"));

        // 关键：投的全是 WANT，没有任何人投 HARD
        List<Vote> votes = List.of(vote("u_1", "r_kungpao", 2), vote("u_3", "r_kungpao", 2));
        for (Vote v : votes) {
            assertThat(v.isHardVeto()).as("本用例刻意不含任何 HARD 票").isFalse();
        }

        VoteResult.Item item = ConsensusEngine.computeItem(
                new ConsensusEngine.CandidateVotes("r_kungpao",
                        Set.of("i_chicken", "i_peanut"), votes),
                hard,
                Map.of("i_chicken", "Chicken", "i_peanut", "Peanut"));

        // 若按 v1.0 的实现（只在有人投 HARD 时才排除），这里会得到 HIGH_CONSENSUS → 红
        assertThat(item.consensus()).isEqualTo(ConsensusLevel.EXCLUDED_HARD);
        assertThat(item.excludedBy()).containsExactly("u_2");
        assertThat(item.excludeReason())
                .as("必须用食材可读名，不得退化成原始 ID（模块 D 踩过这个坑）")
                .isEqualTo("Allergy: Peanut");
        assertThat(item.votes()).as("硬排除项不参与统计，不输出 votes").isNull();
    }

    @Test
    @DisplayName("E04 voteHard：任一票 vetoType=HARD 也排除")
    void voteHardExcludes() {
        ConsensusEngine.HardForbidden hard = new ConsensusEngine.HardForbidden();
        List<Vote> votes = List.of(vote("u_1", "r_1", 2), hardVeto("u_2", "r_1"));

        VoteResult.Item item = ConsensusEngine.computeItem(
                new ConsensusEngine.CandidateVotes("r_1", Set.of("i_egg"), votes),
                hard, Map.of("i_egg", "Egg"));

        assertThat(item.consensus()).isEqualTo(ConsensusLevel.EXCLUDED_HARD);
        assertThat(item.excludedBy()).containsExactly("u_2");
    }

    @Test
    @DisplayName("E04 两个来源取并集：systemHard 与 voteHard 的成员都要出现在 excludedBy")
    void systemAndVoteHardAreUnited() {
        ConsensusEngine.HardForbidden hard = new ConsensusEngine.HardForbidden();
        hard.addMember("u_1", Set.of("i_peanut"));
        List<Vote> votes = List.of(vote("u_2", "r_1", 2), hardVeto("u_3", "r_1"));

        VoteResult.Item item = ConsensusEngine.computeItem(
                new ConsensusEngine.CandidateVotes("r_1", Set.of("i_peanut"), votes),
                hard, Map.of("i_peanut", "Peanut"));

        assertThat(item.consensus()).isEqualTo(ConsensusLevel.EXCLUDED_HARD);
        assertThat(item.excludedBy()).containsExactlyInAnyOrder("u_1", "u_3");
    }

    @Test
    @DisplayName("E04 无过敏/忌口的成员不影响判定（HardForbidden 为空时不排除）")
    void emptyHardForbiddenExcludesNothing() {
        VoteResult.Item item = ConsensusEngine.computeItem(
                new ConsensusEngine.CandidateVotes("r_1", Set.of("i_egg"),
                        List.of(vote("u_1", "r_1", 2))),
                new ConsensusEngine.HardForbidden(), Map.of("i_egg", "Egg"));

        assertThat(item.consensus()).isEqualTo(ConsensusLevel.HIGH_CONSENSUS);
    }

    @Test
    @DisplayName("E04 成员没有偏好行（空集）不得 NPE")
    void memberWithoutPreferencesDoesNotThrow() {
        ConsensusEngine.HardForbidden hard = new ConsensusEngine.HardForbidden();
        hard.addMember("u_1", Set.of());          // 契约 14 §8.1 #16：按空集处理
        hard.addMember("u_2", null);

        VoteResult.Item item = ConsensusEngine.computeItem(
                new ConsensusEngine.CandidateVotes("r_1", Set.of("i_egg"),
                        List.of(vote("u_1", "r_1", 1))),
                hard, Map.of());

        assertThat(hard.isEmpty()).isTrue();
        assertThat(item.consensus()).isEqualTo(ConsensusLevel.DISPUTED);
    }

    // ==================================================================
    // avgScore 的类型契约（contract 15 §2.4：必须断言 JSON 类型）
    // ==================================================================

    /** 与 {@code JacksonConfig} 同构：所有 BigDecimal → 十进制字符串。 */
    private static ObjectMapper mapperLikeProduction() {
        Jackson2ObjectMapperBuilder builder = new Jackson2ObjectMapperBuilder();
        SimpleModule module = new SimpleModule("test-quantity");
        module.addSerializer(BigDecimal.class,
                new com.fasterxml.jackson.databind.JsonSerializer<BigDecimal>() {
                    @Override
                    public void serialize(BigDecimal value,
                                          com.fasterxml.jackson.core.JsonGenerator gen,
                                          com.fasterxml.jackson.databind.SerializerProvider sp)
                            throws java.io.IOException {
                        if (value == null) {
                            gen.writeNull();
                            return;
                        }
                        BigDecimal n = value.stripTrailingZeros();
                        gen.writeString(n.compareTo(BigDecimal.ZERO) == 0 ? "0" : n.toPlainString());
                    }
                });
        builder.modulesToInstall(module);
        return builder.build();
    }

    @Test
    @DisplayName("EXCLUDED_HARD 的 avgScore 必须是 number 0.00，不是 null / 省略 / 字符串")
    void excludedHardScoreIsNumberZero() throws Exception {
        ConsensusEngine.HardForbidden hard = new ConsensusEngine.HardForbidden();
        hard.addMember("u_2", Set.of("i_peanut"));
        VoteResult.Item item = ConsensusEngine.computeItem(
                new ConsensusEngine.CandidateVotes("r_1", Set.of("i_peanut"),
                        List.of(vote("u_1", "r_1", 2))),
                hard, Map.of("i_peanut", "Peanut"));

        ObjectMapper mapper = mapperLikeProduction();
        String json = mapper.writeValueAsString(item);
        JsonNode node = mapper.readTree(json);

        // 若给字段漏掉 @JsonSerialize(using = ScoreSerializer.class)，avgScore 会变成
        // 字符串 "0.00"（全局 BigDecimal → string 规则），isNumber() 为 false → 红
        assertThat(node.has("avgScore")).as("字段不得省略").isTrue();
        assertThat(node.get("avgScore").isNull()).as("不得为 null").isFalse();
        assertThat(node.get("avgScore").isNumber())
                .as("avgScore 必须是 JSON number，否则前端排序退化为字符串比较")
                .isTrue();
        // 原始 JSON 文本必须保留两位小数（0.00 而不是 0）
        assertThat(json).contains("\"avgScore\":0.00");
    }

    @Test
    @DisplayName("正常项的 avgScore 也是 number（1.50 原样两位小数）")
    void normalScoreIsNumber() throws Exception {
        VoteResult.Item item = ConsensusEngine.computeItem(
                new ConsensusEngine.CandidateVotes("r_1", Set.of("i_egg"),
                        List.of(vote("u_1", "r_1", 2), vote("u_2", "r_1", 1))),
                new ConsensusEngine.HardForbidden(), Map.of());

        String json = mapperLikeProduction().writeValueAsString(item);
        assertThat(json).contains("\"avgScore\":1.50");
        assertThat(mapperLikeProduction().readTree(json).get("avgScore").isNumber()).isTrue();
    }

    // ==================================================================
    // E-f neededCount + §9 suggestMenu
    // ==================================================================

    @Test
    @DisplayName("E-f neededCount = min(items, max(1, memberCount))")
    void neededCountPinned() {
        assertThat(ConsensusEngine.neededCount(4, 3)).isEqualTo(3);
        assertThat(ConsensusEngine.neededCount(4, 0)).as("空周期退化为 1，不返回空菜单").isEqualTo(1);
        assertThat(ConsensusEngine.neededCount(2, 5)).isEqualTo(2);
        // 若把 max(1, memberCount) 改成 memberCount，上面那行会得到 0 → 红
        assertThat(ConsensusEngine.neededCount(5, 1)).isEqualTo(1);
    }

    /** 造一份结果：高共识 / 争议 / 不推荐 / 硬排除各一道。 */
    private static VoteResult sampleResults() {
        ConsensusEngine.HardForbidden hard = new ConsensusEngine.HardForbidden();
        hard.addMember("u_9", Set.of("i_peanut"));
        Map<String, String> names = Map.of("i_peanut", "Peanut", "i_egg", "Egg");

        List<ConsensusEngine.CandidateVotes> candidates = List.of(
                new ConsensusEngine.CandidateVotes("r_high", Set.of("i_egg"),
                        List.of(vote("u_1", "r_high", 2), vote("u_2", "r_high", 2))),
                new ConsensusEngine.CandidateVotes("r_disputed", Set.of("i_egg"),
                        List.of(vote("u_1", "r_disputed", 2), vote("u_2", "r_disputed", -1))),
                new ConsensusEngine.CandidateVotes("r_bad", Set.of("i_egg"),
                        List.of(vote("u_1", "r_bad", -1), vote("u_2", "r_bad", -1))),
                new ConsensusEngine.CandidateVotes("r_peanut", Set.of("i_peanut"),
                        List.of(vote("u_1", "r_peanut", 2), vote("u_2", "r_peanut", 2))));

        return ConsensusEngine.computeResults(CYCLE, List.of("u_1", "u_2", "u_9"),
                candidates, null, hard, names, false);
    }

    @Test
    @DisplayName("§9 suggestMenu：高共识优先，不足用争议补位，永不包含 EXCLUDED_HARD")
    void suggestMenuExcludesExcludedHard() {
        VoteResult results = sampleResults();
        // 先确认样本本身的分类符合预期（避免断言建立在错误前提上）
        assertThat(results.items()).extracting(VoteResult.Item::consensus)
                .containsExactly(ConsensusLevel.HIGH_CONSENSUS, ConsensusLevel.DISPUTED,
                        ConsensusLevel.NOT_RECOMMENDED, ConsensusLevel.EXCLUDED_HARD);

        // memberCount=3 → neededCount = min(4, 3) = 3
        List<String> chosen = ConsensusEngine.suggestMenu(results, 3);
        assertThat(chosen).doesNotContain("r_peanut");   // ← 去掉过滤会红
        assertThat(chosen).doesNotContain("r_bad");      // NOT_RECOMMENDED 不补位
        assertThat(chosen).containsExactly("r_high", "r_disputed");
    }

    @Test
    @DisplayName("§9 全部候选被硬排除时 suggestMenu 返回空（由调用方决定抛 40904）")
    void suggestMenuEmptyWhenAllExcluded() {
        ConsensusEngine.HardForbidden hard = new ConsensusEngine.HardForbidden();
        hard.addMember("u_1", Set.of("i_peanut"));
        VoteResult results = ConsensusEngine.computeResults(CYCLE, List.of("u_1", "u_2"),
                List.of(new ConsensusEngine.CandidateVotes("r_1", Set.of("i_peanut"),
                        List.of(vote("u_1", "r_1", 2), vote("u_2", "r_1", 2)))),
                null, hard, Map.of("i_peanut", "Peanut"), false);

        assertThat(ConsensusEngine.suggestMenu(results, 2)).isEmpty();
    }

    // ==================================================================
    // E-b · 结算顺序（先门槛，后可用候选）
    // ==================================================================

    @Test
    @DisplayName("E-b 结算顺序：门槛不足时先 40903，而不是 40904")
    void settleBlockerChecksQuorumBeforeCandidates() {
        ConsensusEngine.HardForbidden hard = new ConsensusEngine.HardForbidden();
        hard.addMember("u_1", Set.of("i_peanut"));
        // 唯一候选被硬排除（本会触发 40904），且只有 1 人投票（3 名成员 → 需 2 人）
        VoteResult results = ConsensusEngine.computeResults(CYCLE, List.of("u_1", "u_2", "u_3"),
                List.of(new ConsensusEngine.CandidateVotes("r_1", Set.of("i_peanut"),
                        List.of(hardVeto("u_1", "r_1")))),
                null, hard, Map.of("i_peanut", "Peanut"), false);

        assertThat(results.quorumMet()).isFalse();
        // 把 settleBlocker 里两个 if 的顺序对调，这里会得到 NO_VALID_CANDIDATES → 红
        assertThat(ConsensusEngine.settleBlocker(results))
                .isEqualTo(ConsensusEngine.SettleBlocker.INSUFFICIENT_PARTICIPANTS);
    }

    @Test
    @DisplayName("E-b 门槛满足但候选全排除 → 40904")
    void settleBlockerNoValidCandidates() {
        ConsensusEngine.HardForbidden hard = new ConsensusEngine.HardForbidden();
        hard.addMember("u_1", Set.of("i_peanut"));
        VoteResult results = ConsensusEngine.computeResults(CYCLE, List.of("u_1", "u_2"),
                List.of(new ConsensusEngine.CandidateVotes("r_1", Set.of("i_peanut"),
                        List.of(vote("u_1", "r_1", 2), vote("u_2", "r_1", 2)))),
                null, hard, Map.of("i_peanut", "Peanut"), false);

        assertThat(results.quorumMet()).isTrue();
        assertThat(ConsensusEngine.settleBlocker(results))
                .isEqualTo(ConsensusEngine.SettleBlocker.NO_VALID_CANDIDATES);
    }

    @Test
    @DisplayName("E-b 门槛满足、有可用候选 → 可结算")
    void settleBlockerNone() {
        VoteResult results = sampleResults();
        assertThat(ConsensusEngine.settleBlocker(results))
                .isEqualTo(ConsensusEngine.SettleBlocker.NONE);
    }

    // ==================================================================
    // E05 · 软否决按 NO 计分（与生产 Vote 保持一致）
    // ==================================================================

    @Test
    @DisplayName("E05 软否决（SOFT + OTHER）按 -1 计分，不强制排除")
    void softVetoWithOtherReasonScoresAsNo() {
        // 前端 UI06 的「Don't like it」映射到 FeedbackReason.OTHER
        Vote soft = new Vote(CYCLE, "r_1", "u_1", VoteChoice.NO, VetoType.SOFT,
                FeedbackReason.OTHER);
        assertThat(soft.scoredValue()).isEqualTo(-1);
        assertThat(soft.isHardVeto()).isFalse();

        BigDecimal avg = ConsensusEngine.computeAvg(
                List.of(vote("u_1", "r_1", 2), soft));
        // (2 + -1)/2 = 0.5 → DISPUTED
        assertThat(avg).isEqualByComparingTo("0.50");
        assertThat(ConsensusEngine.classify(avg)).isEqualTo(ConsensusLevel.DISPUTED);
    }

    @Test
    @DisplayName("E05 表决明细保留 vetoType 与 reason，供前端区分软否决")
    void voteLinesCarryVetoAndReason() {
        Vote soft = new Vote(CYCLE, "r_1", "u_2", VoteChoice.NO, VetoType.SOFT,
                FeedbackReason.TIRED_OF_IT);
        VoteResult.Item item = ConsensusEngine.computeItem(
                new ConsensusEngine.CandidateVotes("r_1", Set.of("i_egg"),
                        List.of(vote("u_1", "r_1", 2), soft)),
                new ConsensusEngine.HardForbidden(), Map.of());

        assertThat(item.votes()).hasSize(2);
        assertThat(item.votes().get(1).vetoType()).isEqualTo(VetoType.SOFT);
        assertThat(item.votes().get(1).reason()).isEqualTo(FeedbackReason.TIRED_OF_IT);
    }

    // ==================================================================
    // 输出顺序与稳定性
    // ==================================================================

    @Test
    @DisplayName("results.items 顺序 = 候选顺序（前端按候选顺序渲染，不依赖分数排序）")
    void itemsFollowCandidateOrder() {
        ConsensusEngine.HardForbidden hard = new ConsensusEngine.HardForbidden();
        List<ConsensusEngine.CandidateVotes> candidates = List.of(
                new ConsensusEngine.CandidateVotes("r_c", Set.of(), List.of(vote("u_1", "r_c", -1))),
                new ConsensusEngine.CandidateVotes("r_a", Set.of(), List.of(vote("u_1", "r_a", 2))),
                new ConsensusEngine.CandidateVotes("r_b", Set.of(), List.of()));

        VoteResult results = ConsensusEngine.computeResults(CYCLE,
                List.of("u_1", "u_2"), candidates, null, hard, Map.of(), false);

        assertThat(results.items()).extracting(VoteResult.Item::recipeId)
                .containsExactly("r_c", "r_a", "r_b");
    }
}
