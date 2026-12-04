package com.menuloop.domain;

import com.menuloop.decision.ConsensusEngine;
import com.menuloop.domain.enums.ConsensusLevel;
import com.menuloop.domain.enums.CycleStatus;
import com.menuloop.domain.enums.MealType;
import com.menuloop.domain.enums.VetoType;
import com.menuloop.domain.enums.VoteChoice;
import com.menuloop.domain.model.MenuCycle;
import com.menuloop.domain.model.Vote;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 投票计分与共识分类的纯单元测试。
 *
 * <p>对应契约 {@code 04} §16 的断言：
 * <ul>
 *   <li>#5 {@code WANT/OKAY/NO} 得分 2/1/−1</li>
 *   <li>#6 1.5 / 0 边界分类正确</li>
 *   <li>#7 门槛：1 人投票不通过</li>
 *   <li>#8 未投票不计入分母</li>
 * </ul>
 *
 * <h3>2026-12-04 修正：删除私有副本，改为 import 生产类</h3>
 *
 * 本文件此前自带 {@code private static boolean quorumMet()} 与
 * {@code private static ConsensusLevel classify()} 两份<b>生产逻辑的副本</b>，
 * 然后对着副本断言 —— 生产代码把 {@code avg > 0} 写成 {@code avg >= 0} 时测试照样绿。
 * 契约 {@code 15} §1.1 把它列为项目最严重的质量缺陷
 * （「#6/#7/#8 实际上一条都没被验证」）。
 *
 * <p>现在改为直接调用 {@link ConsensusEngine} 的静态函数，
 * 真断言搬进了 {@code com.menuloop.decision.ConsensusEngineTest}；
 * 本文件保留这几条作为<b>回归门禁</b>，任何一处公式漂移都会立刻红。
 *
 * <p>刻意<b>不启动 Spring 容器</b>：这些是契约里最容易被改错的地方，
 * 必须能在几百毫秒内反复验证，而不是每次等 10 秒的上下文启动。
 */
class VoteScoringTest {

    // ---------------- #5 计分 ----------------

    @Test
    @DisplayName("#5 WANT = +2")
    void wantScoresTwo() {
        assertThat(VoteChoice.WANT.score()).isEqualTo(2);
    }

    @Test
    @DisplayName("#5 OKAY = +1")
    void okayScoresOne() {
        assertThat(VoteChoice.OKAY.score()).isEqualTo(1);
    }

    @Test
    @DisplayName("#5 NO = -1")
    void noScoresMinusOne() {
        assertThat(VoteChoice.NO.score()).isEqualTo(-1);
    }

    // ---------------- 软否决按 NO 计分（E05） ----------------

    @Test
    @DisplayName("E05 软否决按 NO 计分（-1），不强制排除")
    void softVetoScoresAsNo() {
        Vote vote = new Vote("c1", "r1", "u1", VoteChoice.WANT, VetoType.SOFT, null);
        assertThat(vote.scoredValue()).isEqualTo(-1);
        assertThat(vote.isHardVeto()).isFalse();
    }

    @Test
    @DisplayName("E04 硬否决不参与计分")
    void hardVetoDoesNotScore() {
        Vote vote = new Vote("c1", "r1", "u1", VoteChoice.WANT, VetoType.HARD, null);
        assertThat(vote.scoredValue()).isZero();
        assertThat(vote.isHardVeto()).isTrue();
    }

    @Test
    @DisplayName("普通投票按 choice 计分")
    void normalVoteUsesChoice() {
        assertThat(new Vote("c1", "r1", "u1", VoteChoice.WANT, VetoType.NONE, null).scoredValue())
                .isEqualTo(2);
        assertThat(new Vote("c1", "r1", "u1", VoteChoice.OKAY, VetoType.NONE, null).scoredValue())
                .isEqualTo(1);
        assertThat(new Vote("c1", "r1", "u1", VoteChoice.NO, VetoType.NONE, null).scoredValue())
                .isEqualTo(-1);
    }

    // ---------------- #7 门槛 ----------------

    @Test
    @DisplayName("#7 1 人投票不通过门槛（至少 2 人）")
    void singleVoterFailsQuorum() {
        // 3 名成员的周期，只有 1 人投票。
        // 若把 ConsensusEngine.checkQuorum 的 >= 写成 >，这条会红。
        assertThat(ConsensusEngine.checkQuorum(1, 3)).isFalse();
    }

    @Test
    @DisplayName("#7 2 人投票、3 名成员 → 通过（≥2 且 ≥ceil(3/2)=2）")
    void twoOfThreePassesQuorum() {
        assertThat(ConsensusEngine.checkQuorum(2, 3)).isTrue();
    }

    @Test
    @DisplayName("#7 达到半数即通过：2 人投票、4 名成员 → 通过")
    void halfOfFourPassesQuorum() {
        assertThat(ConsensusEngine.checkQuorum(2, 4)).isTrue();
    }

    @Test
    @DisplayName("#7 不足半数不通过：2 人投票、6 名成员 → 不通过（需要 3 人）")
    void belowHalfFailsQuorum() {
        // 若把 requiredParticipants 的 ceil 写成 floor，2/6 会错误地通过 → 红
        assertThat(ConsensusEngine.checkQuorum(2, 6)).isFalse();
        assertThat(ConsensusEngine.checkQuorum(3, 6)).isTrue();
    }

    // ---------------- #6 共识分类边界 ----------------

    @Test
    @DisplayName("#6 平均分 1.5 → HIGH_CONSENSUS（边界含等于）")
    void avgExactlyOnePointFiveIsHighConsensus() {
        // 若把 classify 的 >= 1.5 写成 > 1.5，这条会红
        assertThat(ConsensusEngine.classify(new BigDecimal("1.5")))
                .isEqualTo(ConsensusLevel.HIGH_CONSENSUS);
    }

    @Test
    @DisplayName("#6 平均分 0 → NOT_RECOMMENDED（边界含等于）")
    void avgExactlyZeroIsNotRecommended() {
        // 若把 classify 的 avg > 0 写成 avg >= 0，这条会从 NOT_RECOMMENDED 变 DISPUTED → 红
        assertThat(ConsensusEngine.classify(new BigDecimal("0.00")))
                .isEqualTo(ConsensusLevel.NOT_RECOMMENDED);
    }

    @Test
    @DisplayName("#6 平均分 0.5 → DISPUTED（0 < avg < 1.5）")
    void avgBetweenZeroAndOnePointFiveIsDisputed() {
        assertThat(ConsensusEngine.classify(new BigDecimal("0.5")))
                .isEqualTo(ConsensusLevel.DISPUTED);
    }

    @Test
    @DisplayName("#6 平均分 -1 → NOT_RECOMMENDED")
    void negativeAvgIsNotRecommended() {
        assertThat(ConsensusEngine.classify(new BigDecimal("-1")))
                .isEqualTo(ConsensusLevel.NOT_RECOMMENDED);
    }

    @Test
    @DisplayName("#6 全 WANT → HIGH_CONSENSUS")
    void allWantIsHighConsensus() {
        assertThat(ConsensusEngine.classify(new BigDecimal("2")))
                .isEqualTo(ConsensusLevel.HIGH_CONSENSUS);
    }

    // ---------------- #8 未投票不计入分母 ----------------

    @Test
    @DisplayName("#8 未投票不计入分母：3 名成员仅 2 人投票，平均分按 2 人算")
    void nonVotersExcludedFromDenominator() {
        // WANT(+2) + OKAY(+1) = 3
        //   按投票人数 2 计 → 1.5 → HIGH_CONSENSUS（正确）
        //   按用餐成员 3 计 → 1.0 → DISPUTED（错误行为）
        BigDecimal avg = ConsensusEngine.computeAvg(java.util.List.of(
                new Vote("c1", "r1", "u1", VoteChoice.WANT, VetoType.NONE, null),
                new Vote("c1", "r1", "u2", VoteChoice.OKAY, VetoType.NONE, null)));

        assertThat(avg).isEqualByComparingTo("1.50");
        assertThat(ConsensusEngine.classify(avg)).isEqualTo(ConsensusLevel.HIGH_CONSENSUS);

        // 反证：若误用成员总数(3)做分母会得到 DISPUTED，说明本用例确实能区分两种实现
        BigDecimal wrongAvg = BigDecimal.valueOf(3)
                .divide(BigDecimal.valueOf(3), 10, java.math.RoundingMode.HALF_UP);
        assertThat(ConsensusEngine.classify(wrongAvg))
                .as("用 3 做分母会落到 DISPUTED，本用例因此能区分两种实现")
                .isEqualTo(ConsensusLevel.DISPUTED);
    }

    @Test
    @DisplayName("#8 无人投票 → NOT_RECOMMENDED，且 avgScore 为 0")
    void noVotesMeansNotRecommended() {
        // 若 computeAvg 对空票返回 null，下面第一行会红（契约 01 §2.8 禁止 null）
        BigDecimal avg = ConsensusEngine.computeAvg(java.util.List.of());
        assertThat(avg).isNotNull();
        assertThat(avg).isEqualByComparingTo("0.00");
        assertThat(ConsensusEngine.classify(avg)).isEqualTo(ConsensusLevel.NOT_RECOMMENDED);
    }

    // ---------------- 状态机与截止判定 ----------------

    @Test
    @DisplayName("周期状态机：CONFIRMED / RESTARTED 是终态，不可回退")
    void terminalStatesAreTerminal() {
        assertThat(CycleStatus.CONFIRMED.isTerminal()).isTrue();
        assertThat(CycleStatus.RESTARTED.isTerminal()).isTrue();
        assertThat(CycleStatus.DRAFT.isActive()).isTrue();
        assertThat(CycleStatus.VOTING.isActive()).isTrue();
        assertThat(CycleStatus.SETTLED.isActive()).isTrue();
    }

    @Test
    @DisplayName("投票截止：截止时间为过去 → isVotingClosed() 为 true（服务器时间权威）")
    void deadlineInPastMeansClosed() {
        MenuCycle cycle = new MenuCycle("f1", java.time.LocalDate.now().plusDays(1),
                MealType.DINNER, OffsetDateTime.now().minusMinutes(1));
        assertThat(cycle.isVotingClosed()).isTrue();
    }

    @Test
    @DisplayName("投票截止：截止时间在未来 → isVotingClosed() 为 false")
    void deadlineInFutureMeansOpen() {
        MenuCycle cycle = new MenuCycle("f1", java.time.LocalDate.now().plusDays(1),
                MealType.DINNER, OffsetDateTime.now().plusHours(1));
        assertThat(cycle.isVotingClosed()).isFalse();
    }

    @Test
    @DisplayName("新建周期默认 DRAFT 状态")
    void newCycleDefaultsToDraft() {
        MenuCycle cycle = new MenuCycle("f1", java.time.LocalDate.now(),
                MealType.LUNCH, OffsetDateTime.now().plusHours(2));
        assertThat(cycle.getStatus()).isEqualTo(CycleStatus.DRAFT);
    }
}
