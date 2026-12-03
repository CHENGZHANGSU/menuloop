package com.menuloop.common;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 评分字段的<b>字段级</b>序列化覆盖：{@code BigDecimal} → JSON <b>number</b>，固定 2 位小数。
 *
 * <h3>为什么必须有这个类</h3>
 *
 * {@link com.menuloop.config.JacksonConfig} 把<b>所有</b> {@code BigDecimal} 全局序列化成
 * <b>十进制字符串</b>（铁律 6：禁止 {@code float} 往返）。这对 {@code quantity} /
 * {@code purchaseQuantity} 这类参与后续运算的数量字段是正确的，但对<b>展示用评分</b>是错的。
 *
 * <p>契约 {@code 01} §2.8 与 {@code 03}「JSON 数值类型契约」明确要求
 * {@code avgScore} / {@code matchScore} / 统计 {@code rate} 三兄弟是 <b>JSON number</b>：
 *
 * <pre>
 * 正确：  { "avgScore": 1.67,  "matchScore": 82.5,  "rate": 0.75 }
 * 错误：  { "avgScore": "1.67", "matchScore": "82.5", "rate": "0.75" }
 * </pre>
 *
 * <p><b>字符串化的真实后果</b>（不是洁癖，是功能 bug）：
 * <ul>
 *   <li>前端 {@code typeof avgScore === 'number'} 判定失败；</li>
 *   <li>表格排序退化为<b>字符串比较</b>，于是 {@code "10.00" < "9.00"} 为 {@code true}，
 *       评分最高的菜会排到最后；</li>
 *   <li>契约 v1.1 的 A2 条款被直接违反。</li>
 * </ul>
 *
 * <h3>用法</h3>
 *
 * 只加在字段（或 record 组件）上，<b>不要</b>注册成全局模块——
 * 全局注册会把数量字段一起变成 number，等于反向破坏铁律 6：
 *
 * <pre>
 * public record VoteResultItem(
 *         String recipeId,
 *         &#64;JsonSerialize(using = ScoreSerializer.class) BigDecimal avgScore,
 *         ConsensusLevel consensus) { }
 * </pre>
 *
 * <h3>两个必须保留的行为</h3>
 * <ul>
 *   <li>{@code null} → 输出 {@code null}（不吞字段，见契约 v1.1 A4）；</li>
 *   <li>{@code EXCLUDED_HARD} 的 {@code 0.00} 必须原样输出成 {@code 0.00}，
 *       不能因为 {@code stripTrailingZeros()} 变成 {@code 0}——前端要按两位小数的
 *       定宽格式渲染徽章，且契约明确要求「不得省略、不得为 null」。</li>
 * </ul>
 *
 * @see <a href="../../../../../hackathon%20background/项目需求/contracts/03-错误码与校验契约.md">契约 03 · JSON 数值类型契约</a>
 */
public class ScoreSerializer extends JsonSerializer<BigDecimal> {

    /** 契约规定的展示精度：固定 2 位小数，{@link RoundingMode#HALF_UP}。 */
    public static final int SCALE = 2;

    /**
     * 供业务层统一取整，避免各处各写一遍 {@code setScale} 时把 {@code HALF_UP}
     * 误写成默认的 {@code HALF_EVEN}（{@code 0.125 → 0.12}，评分类会出现肉眼可见的偏差）。
     *
     * <p>一律先 {@code setScale} 再比较，<b>禁止</b>用 {@code double} 参与中间运算
     * （否则会出现 {@code 1.6699999999}）。
     */
    public static BigDecimal round(BigDecimal value) {
        return value == null ? null : value.setScale(SCALE, RoundingMode.HALF_UP);
    }

    @Override
    public void serialize(BigDecimal value, JsonGenerator gen, SerializerProvider serializers)
            throws IOException {
        if (value == null) {
            gen.writeNull();
            return;
        }
        BigDecimal rounded = round(value);
        // writeNumber(BigDecimal) 保持数值语义，同时保留 scale —— 输出 1.67 / 0.00 / 82.50
        gen.writeNumber(rounded);
    }
}
