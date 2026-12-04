package com.menuloop.decision;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.menuloop.common.ScoreSerializer;
import com.menuloop.domain.enums.ConsensusLevel;
import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.VetoType;
import com.menuloop.domain.enums.VoteChoice;

import java.math.BigDecimal;
import java.util.List;

/**
 * 共识统计结果（契约 {@code 01} §2.8 / {@code 02} §E，需求 E07）。
 *
 * <pre>
 * {
 *   "decisionId": "c_09", "settled": false,
 *   "participantCount": 2, "requiredParticipants": 2, "quorumMet": true,
 *   "items": [
 *     { "recipeId": "r_01", "avgScore": 1.67, "consensus": "HIGH_CONSENSUS",
 *       "votes": [ { "memberId": "u_01", "choice": "WANT", "vetoType": "NONE" } ] },
 *     { "recipeId": "r_02", "avgScore": 0.00, "consensus": "EXCLUDED_HARD",
 *       "excludedBy": ["u_03"], "excludeReason": "Allergy: Peanut" }
 *   ]
 * }
 * </pre>
 *
 * <h3>为什么 {@code avgScore} 必须挂 {@link ScoreSerializer}</h3>
 *
 * {@code config/JacksonConfig} 把<b>所有</b> {@code BigDecimal} 全局序列化成十进制字符串
 * （铁律 6）。若这里漏掉字段级覆盖，{@code avgScore} 会变成 {@code "1.67"}：
 * 前端 {@code typeof === 'number'} 判定失败，表格排序退化成字符串比较
 * （{@code "10.00" < "9.00"} 为 {@code true}），排序结果直接错。
 * 契约 {@code 03}「JSON 数值类型契约」明确要求它是 number。
 *
 * <p>该字段已是 {@code ScoreSerializer.round()} 的 2 位小数结果，
 * 所以 {@code EXCLUDED_HARD} 的 {@code 0.00} 会原样输出成 {@code 0.00}
 * （不是 {@code 0}、不是 {@code null}、不是 {@code "0.00"}）。
 */
public record VoteResult(
        String decisionId,
        boolean settled,
        int participantCount,
        int requiredParticipants,
        boolean quorumMet,
        List<Item> items) {

    public VoteResult {
        items = items == null ? List.of() : List.copyOf(items);
    }

    /** 就地换 {@code settled}：懒结算把状态改成 {@code SETTLED} 后无需重算全部平均分。 */
    public VoteResult withSettled(boolean flag) {
        return new VoteResult(decisionId, flag, participantCount, requiredParticipants, quorumMet, items);
    }

    /**
     * 单道菜的统计行。
     *
     * @param avgScore     {@code 04 §7} 的 {@code roundHalfUp(avg, 2)}；
     *                     {@code EXCLUDED_HARD} 固定 {@code 0.00}（不得 null / 省略）
     * @param votes        有效票明细；{@code EXCLUDED_HARD} 行为 {@code null}（不参与统计，
     *                     与契约 {@code 01} §2.8 的示例一致）
     * @param excludedBy   被谁排除：{@code systemHard} 时是命中过敏/忌口的成员，
     *                     {@code voteHard} 时是投了 {@code HARD} 的成员
     * @param excludeReason 可读原因，如 {@code "Allergy: Peanut"}
     *                     （<b>必须是食材可读名，不能是原始 ID</b>）
     */
    public record Item(
            String recipeId,
            @JsonSerialize(using = ScoreSerializer.class) BigDecimal avgScore,
            ConsensusLevel consensus,
            List<VoteLine> votes,
            List<String> excludedBy,
            String excludeReason) {
    }

    /** 单条投票明细。 */
    public record VoteLine(
            String memberId,
            VoteChoice choice,
            VetoType vetoType,
            FeedbackReason reason) {
    }
}
