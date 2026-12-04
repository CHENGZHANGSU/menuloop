package com.menuloop.decision;

import com.menuloop.common.ScoreSerializer;
import com.menuloop.domain.enums.ConsensusLevel;
import com.menuloop.domain.enums.VetoType;
import com.menuloop.domain.model.Vote;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 共识决策引擎（契约 {@code 04} §7 / §8 / §9，需求 E03–E09）。
 *
 * <h3>为什么单独抽成纯静态函数</h3>
 *
 * 契约 {@code 15} §1.1 记录了本项目最严重的一类缺陷：{@code VoteScoringTest}
 * 曾在测试文件里自带一份 {@code quorumMet()} / {@code classify()} 副本，
 * 对着自己的副本断言，于是「42/42 通过」对 #6/#7/#8 三条契约断言<b>什么都没证明</b>。
 *
 * <p>本类把这些公式落成<b>生产代码里的纯静态函数</b>，测试直接 {@code import}
 * {@code com.menuloop.decision.ConsensusEngine} 调用，测试内不允许再出现任何副本。
 *
 * <h3>四条不可妥协的约束</h3>
 *
 * <ol>
 *   <li><b>{@code systemHard} 与投票无关，始终生效</b>（{@code 04} §7 v1.1 修订 / 需求 E04）：
 *       菜品食材 ∩ (∪ 成员 allergies ∪ longTermAvoids) ≠ ∅ 就排除。
 *       原版「只在有人投 HARD 时才排除」会让<b>无人投硬否决时过敏菜正常计分并可能进最终菜单</b>，
 *       直接违反验收项 4。</li>
 *   <li><b>未投票成员不计入分母</b>（{@code 04} §7 / §16 #8）：分母是有效票数，不是
 *       {@code memberIds.size()}。</li>
 *   <li><b>全程 {@link BigDecimal}，禁止 {@code double} 中间运算</b>：
 *       {@code roundHalfUp(avg, 2)} 用 {@link ScoreSerializer#round(BigDecimal)}，
 *       否则会出现 {@code 1.6699999}。</li>
 *   <li><b>{@code requiredParticipants} 与 {@code quorumMet} 必须同源</b>
 *       （契约 {@code 01} §2.8 v1.9.0 E-e）：只输出 {@code ceil(n/2)} 时，
 *       {@code memberCount = 1} 会显示「需要 1 人」而实际仍需 2 人。</li>
 * </ol>
 *
 * <p><b>本类无状态、不依赖 Spring、不查库</b>：调用方（{@code DecisionService}）
 * 负责把所有输入装载好，本类只做计算。这样 {@code ConsensusEngineTest} 可以在毫秒级
 * 反复验证，而不是每次等 Spring 上下文。
 */
public final class ConsensusEngine {

    /** 高共识阈值 {@code avg >= 1.5}（契约 {@code 01} §1.10）。 */
    public static final BigDecimal HIGH_CONSENSUS_THRESHOLD = new BigDecimal("1.5");

    /** 门槛的绝对下限：无论如何至少 2 人（规则「投票门槛」）。 */
    public static final int MIN_PARTICIPANTS = 2;

    /** 硬性排除项的固定输出分（契约 {@code 01} §2.8：不得 null / 省略）。 */
    public static final BigDecimal EXCLUDED_SCORE = new BigDecimal("0.00");

    private ConsensusEngine() {
    }

    // ==================================================================
    // §8 · 投票门槛
    // ==================================================================

    /**
     * {@code requiredParticipants = max(2, ceil(memberCount / 2))}（契约 {@code 01} §2.8 v1.9.0 E-e）。
     *
     * <p>与 {@code 04} §8 的「{@code participantCount >= 2 AND participantCount >= ceil(n/2)}」
     * 两个条件<b>完全等价</b>：两个下界取最大值即是合取。
     *
     * <p>只输出 {@code ceil(n/2)} 会导致 {@code memberCount = 1} 时前端显示「还差 1 人」
     * 而实际需要 2 人（少算一人）。因此这个数必须和 {@link #checkQuorum} 同源。
     *
     * <p><b>改哪一行会红</b>：把 {@code Math.max(MIN_PARTICIPANTS, ...)} 改成直接
     * {@code (memberCount + 1) / 2}，{@code requiredParticipants(1)} 会从 2 变成 1。
     */
    public static int requiredParticipants(int memberCount) {
        if (memberCount <= 0) {
            // 空周期（没有任何用餐成员）仍沿用绝对下限，避免返回 0 让门槛恒真
            return MIN_PARTICIPANTS;
        }
        // 整数向上取整：ceil(n/2) == (n + 1) / 2，全程 int，不引入浮点
        int halfCeil = (memberCount + 1) / 2;
        return Math.max(MIN_PARTICIPANTS, halfCeil);
    }

    /**
     * {@code quorumMet = participantCount >= requiredParticipants}（契约 {@code 01} §2.8）。
     *
     * <p><b>改哪一行会红</b>：把 {@code >=} 写成 {@code >}，
     * {@link #checkQuorum(int, int)} {@code (2, 3)} 会从 {@code true} 变 {@code false}。
     */
    public static boolean checkQuorum(int participantCount, int memberCount) {
        return participantCount >= requiredParticipants(memberCount);
    }

    // ==================================================================
    // §7 · 分类与平均分
    // ==================================================================

    /**
     * 共识分类（契约 {@code 01} §1.10 / {@code 04} §7）：
     * {@code >= 1.5 → HIGH_CONSENSUS}；{@code > 0 → DISPUTED}；否则 {@code NOT_RECOMMENDED}。
     *
     * <p><b>三个边界都要精确</b>：
     * <ul>
     *   <li>{@code 1.5} 属于 {@code HIGH_CONSENSUS}（{@code >=} 不是 {@code >}）；</li>
     *   <li>{@code 0} 属于 {@code NOT_RECOMMENDED}（{@code >} 不是 {@code >=}）；</li>
     *   <li>{@code null}（无人投票）按 {@code 0} 处理 → {@code NOT_RECOMMENDED}。</li>
     * </ul>
     *
     * <p><b>改哪一行会红</b>：把 {@code compareTo(ZERO) > 0} 改成 {@code >= 0}，
     * {@code classify(0)} 会从 {@code NOT_RECOMMENDED} 变 {@code DISPUTED}
     * （这正是契约 {@code 15} §1.1 点名「测试不会红」的那个 bug，现在会红）。
     */
    public static ConsensusLevel classify(BigDecimal avgScore) {
        if (avgScore == null) {
            return ConsensusLevel.NOT_RECOMMENDED;
        }
        if (avgScore.compareTo(HIGH_CONSENSUS_THRESHOLD) >= 0) {
            return ConsensusLevel.HIGH_CONSENSUS;
        }
        if (avgScore.compareTo(BigDecimal.ZERO) > 0) {
            return ConsensusLevel.DISPUTED;
        }
        return ConsensusLevel.NOT_RECOMMENDED;
    }

    /**
     * 有效票平均分（契约 {@code 04} §7）：分母<b>只算实际投票数</b>，空票返回 {@code 0}。
     *
     * <p>硬否决票（{@code vetoType == HARD}）<b>不参与计分</b>，在求和与计数时都跳过
     * ——调用方通常已把整道菜标记 {@code EXCLUDED_HARD}，但这里再防一次：
     * 若将来有人只把单票当 HARD 而不排除整道菜，平均分也不会被 0 分稀释。
     *
     * <p>结果为 2 位小数（{@link ScoreSerializer#round}），
     * 未投票成员<b>不进入分母</b>（{@code 04} §16 #8）。
     *
     * <p><b>改哪一行会红</b>：把 {@code votes.size()} 的分母换成 {@code memberCount}
     * 需要改签名，但把 {@code count} 的自增放进 {@code isHardVeto()} 分支会让
     * 「3 成员 2 票」算出 0.5 而不是 1.5。
     */
    public static BigDecimal computeAvg(List<Vote> votes) {
        if (votes == null || votes.isEmpty()) {
            return EXCLUDED_SCORE.setScale(ScoreSerializer.SCALE, RoundingMode.HALF_UP);
        }
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        for (Vote vote : votes) {
            if (vote == null || vote.isHardVeto()) {
                continue; // 硬否决不计分（04 §7：硬性否决不参与统计）
            }
            sum = sum.add(BigDecimal.valueOf(vote.scoredValue()));
            count++;
        }
        if (count == 0) {
            return EXCLUDED_SCORE.setScale(ScoreSerializer.SCALE, RoundingMode.HALF_UP);
        }
        BigDecimal avg = sum.divide(BigDecimal.valueOf(count), 6, RoundingMode.HALF_UP);
        return ScoreSerializer.round(avg);
    }

    // ==================================================================
    // §7 · 完整结果（两道防线 + 排除原因）
    // ==================================================================

    /**
     * 单道菜的输入：候选 ID + 该菜食材 ID 集合 + 该菜的全部有效票。
     *
     * @param recipeId         候选菜品 ID
     * @param ingredientIds    该菜配方用到的食材主数据 ID（{@code systemHard} 的判定依据）
     * @param votes            该菜的有效票（唯一键保证每成员至多一条）
     */
    public record CandidateVotes(String recipeId,
                                 Set<String> ingredientIds,
                                 List<Vote> votes) {
    }

    /**
     * 成员硬限制：{@code allergies ∪ longTermAvoids}，并记住每个食材是<b>谁</b>的限制。
     *
     * <p>用 {@code ingredientId → memberIds} 的反向索引而不是逐成员遍历：
     * 结算时要同时输出 {@code excludedBy}，逐成员遍历会变成 O(菜 × 成员 × 食材)，
     * 且同一食材被多人过敏时容易只记一个人。
     */
    public static final class HardForbidden {
        private final Map<String, Set<String>> membersByIngredient = new LinkedHashMap<>();

        /** 追加一个成员的硬限制食材集合；成员无偏好行时传空集即可（不得 NPE）。 */
        public void addMember(String memberId, Collection<String> ingredientIds) {
            if (memberId == null || ingredientIds == null) {
                return;
            }
            for (String ingredientId : ingredientIds) {
                if (ingredientId == null || ingredientId.isBlank()) {
                    continue;
                }
                membersByIngredient
                        .computeIfAbsent(ingredientId, k -> new LinkedHashSet<>())
                        .add(memberId);
            }
        }

        /** 某食材的全部受限成员（无则空集）。 */
        public Set<String> membersFor(String ingredientId) {
            return membersByIngredient.getOrDefault(ingredientId, Set.of());
        }

        /** 是否为空（无任何成员设置过敏/忌口）。 */
        public boolean isEmpty() {
            return membersByIngredient.isEmpty();
        }

        /** 全部受限食材 ID（供批量取食材名，禁止逐条 N+1）。 */
        public Set<String> ingredientIds() {
            return membersByIngredient.keySet();
        }
    }

    /**
     * 计算单道菜的统计行（{@code 04} §7 的完整分支）。
     *
     * <h3>两个硬性否决来源取并集</h3>
     * <ol>
     *   <li>{@code systemHard}：菜品食材 ∩ 成员过敏/忌口 ≠ ∅。与投票<b>无关，始终生效</b>
     *       （v1.1 A1 的核心修复）。</li>
     *   <li>{@code voteHard}：任一票 {@code vetoType == HARD}。</li>
     * </ol>
     *
     * @param hardForbidden 成员过敏/忌口反向索引
     * @param ingredientNames {@code ingredientId → 可读名}；缺失时降级为 ID，
     *                        但调用方<b>必须</b>尽量补齐（模块 D 踩过这个坑：
     *                        {@code "Allergy: i_01M90..."} 会被前端原样展示给用户）
     */
    public static VoteResult.Item computeItem(CandidateVotes candidate,
                                              HardForbidden hardForbidden,
                                              Map<String, String> ingredientNames) {
        List<Vote> votes = candidate.votes() == null ? List.of() : candidate.votes();

        // ---- ① systemHard：与投票无关 ----
        Set<String> hitIngredientIds = new LinkedHashSet<>();
        Set<String> systemExcludedBy = new LinkedHashSet<>();
        Set<String> ingredients = candidate.ingredientIds() == null
                ? Set.of() : candidate.ingredientIds();
        for (String ingredientId : ingredients) {
            Set<String> members = hardForbidden == null
                    ? Set.of() : hardForbidden.membersFor(ingredientId);
            if (!members.isEmpty()) {
                hitIngredientIds.add(ingredientId);
                systemExcludedBy.addAll(members);
            }
        }
        boolean systemHard = !systemExcludedBy.isEmpty();

        // ---- ② voteHard ----
        Set<String> voteExcludedBy = new LinkedHashSet<>();
        for (Vote vote : votes) {
            if (vote != null && vote.isHardVeto()) {
                voteExcludedBy.add(vote.getMemberId());
            }
        }
        boolean voteHard = !voteExcludedBy.isEmpty();

        if (systemHard || voteHard) {
            Set<String> excludedBy = new LinkedHashSet<>();
            // systemHard 优先（契约 04 §7 的三元表达式），但两者的成员都应可见
            excludedBy.addAll(systemExcludedBy);
            excludedBy.addAll(voteExcludedBy);
            String reason = systemHard
                    ? buildReason(hitIngredientIds, hardForbidden, ingredientNames)
                    : "Hard veto by member";
            return new VoteResult.Item(
                    candidate.recipeId(),
                    EXCLUDED_SCORE,
                    ConsensusLevel.EXCLUDED_HARD,
                    null,
                    List.copyOf(excludedBy),
                    reason);
        }

        // ---- ③ 未投票 → 0.00 / NOT_RECOMMENDED（不计入分母，也不撒谎说“都反对”）----
        if (votes.isEmpty()) {
            return new VoteResult.Item(
                    candidate.recipeId(), EXCLUDED_SCORE, ConsensusLevel.NOT_RECOMMENDED,
                    List.of(), null, null);
        }

        // ---- ④ 正常计分 ----
        BigDecimal avg = computeAvg(votes);
        return new VoteResult.Item(
                candidate.recipeId(),
                avg,
                classify(avg),
                toLines(votes),
                null,
                null);
    }

    /**
     * 生成可读排除原因，如 {@code "Allergy: Peanut"}。
     *
     * <p><b>必须用食材可读名</b>：契约 {@code 01} §2.8 的示例是 {@code "Allergy: peanut"}，
     * 而 {@code ingredientNames} 里查不到时降到原始 ID（{@code "Allergy: i_01M90..."}）
     * 会被前端原样渲染给用户 —— 模块 D 已经为这个坑付过一次代价。
     * 因此 {@code DecisionService} 有责任把「菜品配方用到的食材」全部批量查名。
     */
    public static String buildReason(Set<String> hitIngredientIds,
                                     HardForbidden hardForbidden,
                                     Map<String, String> ingredientNames) {
        if (hitIngredientIds == null || hitIngredientIds.isEmpty()) {
            return "Excluded by dietary restriction";
        }
        String firstId = hitIngredientIds.iterator().next();
        String name = ingredientNames == null ? null : ingredientNames.get(firstId);
        if (name == null || name.isBlank()) {
            name = firstId;
        }
        return "Allergy: " + name;
    }

    /** 转成对外投票明细（保持票的顺序 = 仓储返回顺序）。 */
    public static List<VoteResult.VoteLine> toLines(List<Vote> votes) {
        List<VoteResult.VoteLine> lines = new ArrayList<>();
        for (Vote vote : votes) {
            if (vote == null) {
                continue;
            }
            lines.add(new VoteResult.VoteLine(
                    vote.getMemberId(), vote.getChoice(), vote.getVetoType(), vote.getReason()));
        }
        return List.copyOf(lines);
    }

    /**
     * 完整结果（契约 {@code 04} §7 的 {@code computeResults}）。
     *
     * @param decisionId      周期 ID（{@code VoteResult.decisionId}）
     * @param memberIds       用餐成员集合 → {@code memberCount} 与门槛分母
     * @param candidates      候选顺序即输出顺序（创建后只读，见契约 02 v1.9.0 E-a）
     * @param votesByRecipe   {@code recipeId → 有效票}
     * @param hardForbidden   成员过敏/忌口反向索引
     * @param ingredientNames {@code ingredientId → 可读名}
     * @param settled         周期是否已处于 {@code SETTLED}/{@code CONFIRMED}
     */
    public static VoteResult computeResults(String decisionId,
                                            Collection<String> memberIds,
                                            List<CandidateVotes> candidates,
                                            Map<String, List<Vote>> votesByRecipe,
                                            HardForbidden hardForbidden,
                                            Map<String, String> ingredientNames,
                                            boolean settled) {
        List<String> members = memberIds == null ? List.of() : List.copyOf(memberIds);
        Set<String> voters = new LinkedHashSet<>();

        // 参与人数必须覆盖<b>两个来源</b>：外部票表 与 候选自带的票。
        // 只数 votesByRecipe 会在「测试/内部调用直接把票挂在候选上」时得到
        // participantCount=0，于是 quorumMet 恒为 false —— 结算永远被判成 40903，
        // 而且这个错误不会抛异常，只会让「2 人已投」的周期再也结算不了。
        if (votesByRecipe != null) {
            for (List<Vote> votes : votesByRecipe.values()) {
                collectVoters(voters, votes);
            }
        }
        if (candidates != null) {
            for (CandidateVotes candidate : candidates) {
                collectVoters(voters, candidate.votes());
            }
        }
        // participantCount = 周期内去重投票人数（04 §8），与 memberCount 无关
        int participantCount = voters.size();
        int memberCount = members.size();

        List<VoteResult.Item> items = new ArrayList<>();
        if (candidates != null) {
            for (CandidateVotes candidate : candidates) {
                // 优先用外部票表；没有票表时退化为 candidate 自带的票
                // （测试常直接构造候选+票，不必再拼一次 Map）
                List<Vote> votes;
                if (votesByRecipe == null) {
                    votes = candidate.votes() == null ? List.of() : candidate.votes();
                } else {
                    votes = votesByRecipe.getOrDefault(candidate.recipeId(), List.of());
                }
                CandidateVotes resolved = new CandidateVotes(
                        candidate.recipeId(), candidate.ingredientIds(), votes);
                items.add(computeItem(resolved, hardForbidden, ingredientNames));
            }
        }

        return new VoteResult(decisionId, settled, participantCount,
                requiredParticipants(memberCount), checkQuorum(participantCount, memberCount),
                items);
    }

    // ==================================================================
    // §9 · 建议菜单
    // ==================================================================

    /**
     * {@code neededCount = min(items.size, max(1, memberCount))}（契约 {@code 04} §9 v1.9.0 E-f）。
     *
     * <p>上限用候选总数，避免要求超过可推荐的数量；{@code memberCount = 0} 时退化为 1，
     * 保证不返回空菜单。
     *
     * <p><b>改哪一行会红</b>：把 {@code Math.max(1, memberCount)} 改成 {@code memberCount}，
     * {@code neededCount(4, 0)} 会从 1 变成 0，建议菜单退化为空。
     */
    public static int neededCount(int itemCount, int memberCount) {
        if (itemCount <= 0) {
            return 1; // 契约要求「不返回空菜单」，下限仍为 1
        }
        return Math.min(itemCount, Math.max(1, memberCount));
    }

    /**
     * {@code suggestMenu(results)}（契约 {@code 04} §9）：高共识优先补争议，
     * <b>永不包含 {@code EXCLUDED_HARD}</b>。
     *
     * <ol>
     *   <li>取 {@code HIGH_CONSENSUS} 按 {@code avgScore} 降序，取 {@code neededCount} 个；</li>
     *   <li>不足则用 {@code DISPUTED} 按 {@code avgScore} 降序补齐；</li>
     *   <li>{@code EXCLUDED_HARD} 与 {@code NOT_RECOMMENDED} 不进入结果。</li>
     * </ol>
     *
     * <p><b>改哪一行会红</b>：把 {@code eligible} 的过滤条件去掉，
     * {@code suggestMenuExcludesExcludedHard()} 会拿到 {@code EXCLUDED_HARD} 的 recipeId。
     */
    public static List<String> suggestMenu(VoteResult results, int memberCount) {
        if (results == null || results.items() == null || results.items().isEmpty()) {
            return List.of();
        }
        int needed = neededCount(results.items().size(), memberCount);

        List<VoteResult.Item> high = new ArrayList<>();
        List<VoteResult.Item> disputed = new ArrayList<>();
        for (VoteResult.Item item : results.items()) {
            // 硬性排除永远不进入建议菜单（过敏/长期忌口的菜不能因为分数被选中）
            if (item.consensus() == ConsensusLevel.EXCLUDED_HARD) {
                continue;
            }
            if (item.consensus() == ConsensusLevel.HIGH_CONSENSUS) {
                high.add(item);
            } else if (item.consensus() == ConsensusLevel.DISPUTED) {
                disputed.add(item);
            }
            // NOT_RECOMMENDED 不参与（契约 04 §9 只说 HIGH_CONSENSUS + DISPUTED 补位）
        }

        List<String> chosen = new ArrayList<>();
        for (VoteResult.Item item : sortedByAvgDesc(high)) {
            if (chosen.size() >= needed) {
                break;
            }
            chosen.add(item.recipeId());
        }
        for (VoteResult.Item item : sortedByAvgDesc(disputed)) {
            if (chosen.size() >= needed) {
                break;
            }
            // 理论上 high/disputed 互斥，这里仍去重，避免将来分类改动引入重复菜
            if (!chosen.contains(item.recipeId())) {
                chosen.add(item.recipeId());
            }
        }
        return List.copyOf(chosen);
    }

    /** 按 {@code avgScore} 降序，同分用 {@code recipeId} 兜底（保证顺序可重放）。 */
    public static List<VoteResult.Item> sortedByAvgDesc(List<VoteResult.Item> items) {
        List<VoteResult.Item> copy = new ArrayList<>(items);
        copy.sort(Comparator
                .comparing((VoteResult.Item item) -> item.avgScore() == null
                        ? EXCLUDED_SCORE : item.avgScore(), Comparator.reverseOrder())
                .thenComparing(VoteResult.Item::recipeId,
                        Comparator.nullsFirst(Comparator.naturalOrder())));
        return copy;
    }

    // ==================================================================
    // §9 · 结算校验顺序
    // ==================================================================

    /**
     * 结算前的门槛与可用候选判定（契约 {@code 04} §9 v1.9.0 E-b，<b>顺序不可颠倒</b>）。
     *
     * <pre>
     * IF NOT results.quorumMet:          THROW 40903   // 先判门槛
     * eligible = items WHERE consensus != EXCLUDED_HARD
     * IF eligible.isEmpty:               THROW 40904   // 再判可用候选
     * IF NOT eligible.any(canBeRecommended): THROW 40904
     * </pre>
     *
     * <p>为什么顺序重要：如果先判 {@code 40904}，「2 人投票但全是差评」会被报成
     * 「没有候选」，而真正的问题是「票数不够」——两者的用户动作完全不同
     * （前者重新选菜，后者再叫人来投票）。
     *
     * <p><b>返回枚举而不是直接抛异常</b>：这样测试可以断言「门槛不足时得到
     * {@code INSUFFICIENT_PARTICIPANTS} 而<b>不是</b> {@code NO_VALID_CANDIDATES}」，
     * 同时在生成建议菜单的场景（不抛错）里复用同一判定。
     */
    public enum SettleBlocker {
        /** 可以结算。 */
        NONE,
        /** {@code 40903}：参与人数未达门槛。 */
        INSUFFICIENT_PARTICIPANTS,
        /** {@code 40904}：可用候选为空，或全部为 {@code NOT_RECOMMENDED}。 */
        NO_VALID_CANDIDATES
    }

    /**
     * 判定结算阻断原因。<b>先门槛后候选</b>（E-b）。
     *
     * <p><b>改哪一行会红</b>：把两个 {@code if} 的顺序对调，
     * {@code settleBlockerChecksQuorumBeforeCandidates()} 会得到
     * {@code NO_VALID_CANDIDATES} 而不是 {@code INSUFFICIENT_PARTICIPANTS}。
     */
    public static SettleBlocker settleBlocker(VoteResult results) {
        if (results == null) {
            return SettleBlocker.NO_VALID_CANDIDATES;
        }
        // ① 先判门槛
        if (!results.quorumMet()) {
            return SettleBlocker.INSUFFICIENT_PARTICIPANTS;
        }
        // ② 再判可用候选
        List<VoteResult.Item> eligible = eligibleItems(results);
        if (eligible.isEmpty()) {
            return SettleBlocker.NO_VALID_CANDIDATES;
        }
        // ③ 全是 NOT_RECOMMENDED 也算「无可推荐」（契约 04 §9 的 canBeRecommended）
        boolean anyRecommendable = false;
        for (VoteResult.Item item : eligible) {
            if (canBeRecommended(item)) {
                anyRecommendable = true;
                break;
            }
        }
        return anyRecommendable ? SettleBlocker.NONE : SettleBlocker.NO_VALID_CANDIDATES;
    }

    /**
     * 收集一组票里的投票人（去重）。
     *
     * <p>{@code HARD} 票也算「已参与」：投了硬否决的成员确实表达了意见，
     * 把他排除在 {@code participantCount} 之外会让门槛虚高（且与
     * {@code VoteRepository.findDistinctVoterIds} 的 SQL 口径不一致）。
     */
    private static void collectVoters(Set<String> voters, List<Vote> votes) {
        if (votes == null) {
            return;
        }
        for (Vote vote : votes) {
            if (vote != null && vote.getMemberId() != null) {
                voters.add(vote.getMemberId());
            }
        }
    }

    /** 可用候选 = 非 {@code EXCLUDED_HARD}。 */
    public static List<VoteResult.Item> eligibleItems(VoteResult results) {
        if (results == null || results.items() == null) {
            return List.of();
        }
        List<VoteResult.Item> eligible = new ArrayList<>();
        for (VoteResult.Item item : results.items()) {
            if (item.consensus() != ConsensusLevel.EXCLUDED_HARD) {
                eligible.add(item);
            }
        }
        return List.copyOf(eligible);
    }

    /** {@code canBeRecommended}：{@code HIGH_CONSENSUS} 或 {@code DISPUTED}。 */
    public static boolean canBeRecommended(VoteResult.Item item) {
        if (item == null) {
            return false;
        }
        return item.consensus() == ConsensusLevel.HIGH_CONSENSUS
                || item.consensus() == ConsensusLevel.DISPUTED;
    }
}
