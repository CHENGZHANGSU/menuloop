package com.menuloop.domain.enums;

/**
 * 偏好记忆类型（契约 {@code 01} §1.15 / {@code 模块G} G05）。
 *
 * <table border="1">
 *   <tr><th>值</th><th>时效</th><th>来源</th></tr>
 *   <tr><td>TEMPORARY_DISLIKE</td><td>14 天（activeUntil）</td><td>近期 NEVER + TIRED_OF_IT</td></tr>
 *   <tr><td>LONG_TERM_DISLIKE</td><td>长期，成员主动设置</td><td>成员手动</td></tr>
 *   <tr><td>PERMANENT_RESTRICTION</td><td>永久</td><td>A06 过敏 / 长期忌口</td></tr>
 * </table>
 *
 * <p>规则「长期偏好」：<b>普通差评不自动成为永久限制</b>。
 */
public enum MemoryType {
    TEMPORARY_DISLIKE,
    LONG_TERM_DISLIKE,
    PERMANENT_RESTRICTION
}
