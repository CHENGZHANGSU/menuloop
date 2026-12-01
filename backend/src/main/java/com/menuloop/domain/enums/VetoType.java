package com.menuloop.domain.enums;

/**
 * 否决类型（契约 {@code 01} §1.9）。
 *
 * <ul>
 *   <li>{@code NONE}：普通投票，按计分</li>
 *   <li>{@code HARD}：过敏 / 长期忌口，<b>强制排除</b>，不参与计分</li>
 *   <li>{@code SOFT}：吃腻 / 不喜欢，按 {@code NO} 计分并降权</li>
 * </ul>
 *
 * <p>注意：{@code HARD} 只是「硬性否决」的<b>投票来源</b>之一。
 * 契约 v1.1（{@code 04} §7）规定 {@code EXCLUDED_HARD} 有两个来源取并集：
 * <ol>
 *   <li>{@code systemHard}：菜品食材 ∩ (∪成员 allergies ∪ longTermAvoids) ≠ ∅，<b>与投票无关</b></li>
 *   <li>{@code voteHard}：任一 vote.vetoType == HARD</li>
 * </ol>
 */
public enum VetoType {
    NONE,
    HARD,
    SOFT
}
