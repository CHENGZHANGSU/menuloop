package com.menuloop.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link ScoreSerializer} 的序列化断言。
 *
 * <p>对应契约 {@code 03}「JSON 数值类型契约」与 {@code 01} §2.8：
 * {@code avgScore} / {@code matchScore} / {@code rate} 必须是 <b>JSON number</b>，
 * 其余 {@code BigDecimal}（数量类）必须仍是 <b>字符串</b>。
 *
 * <p>刻意用<b>真实的</b> {@link Jackson2ObjectMapperBuilder} 而不是裸 {@code new ObjectMapper()}：
 * 这个 bug 的成因正是「全局 BigDecimal → 字符串」与「字段级覆盖」的相互作用，
 * 用裸 mapper 测出来的绿色是假绿色。
 */
class ScoreSerializerTest {

    /** 与生产同构的最小对象：一个评分字段 + 一个数量字段。 */
    record Sample(
            @JsonSerialize(using = ScoreSerializer.class) BigDecimal avgScore,
            @JsonSerialize(using = ScoreSerializer.class) BigDecimal matchScore,
            @JsonSerialize(using = ScoreSerializer.class) BigDecimal rate,
            BigDecimal quantity
    ) {
    }

    /**
     * 复刻 {@code JacksonConfig} 的全局规则：所有 BigDecimal → 十进制字符串。
     * 只保留这条规则，不引入 Spring 上下文，保证测试在毫秒级完成。
     */
    private static ObjectMapper mapperLikeProduction() {
        Jackson2ObjectMapperBuilder builder = new Jackson2ObjectMapperBuilder();
        builder.modulesToInstall(new com.fasterxml.jackson.databind.module.SimpleModule("test-quantity") {{
            addSerializer(BigDecimal.class, new QuantityAsStringSerializer());
        }});
        return builder.build();
    }

    /** 与 {@code JacksonConfig.QuantitySerializer} 行为一致的最小实现。 */
    static class QuantityAsStringSerializer extends com.fasterxml.jackson.databind.JsonSerializer<BigDecimal> {
        @Override
        public void serialize(BigDecimal value, com.fasterxml.jackson.core.JsonGenerator gen,
                              com.fasterxml.jackson.databind.SerializerProvider sp)
                throws java.io.IOException {
            if (value == null) {
                gen.writeNull();
                return;
            }
            BigDecimal n = value.stripTrailingZeros();
            gen.writeString(n.compareTo(BigDecimal.ZERO) == 0 ? "0" : n.toPlainString());
        }
    }

    @Test
    @DisplayName("avgScore 是 JSON number，不是字符串")
    void avgScoreIsNumber() throws Exception {
        String json = mapperLikeProduction()
                .writeValueAsString(new Sample(new BigDecimal("1.67"), null, null, null));
        JsonNode node = mapperLikeProduction().readTree(json);

        assertThat(node.get("avgScore").isNumber())
                .as("avgScore 必须是 number —— 否则前端表格按字符串排序，\"10.00\" < \"9.00\" 会成立")
                .isTrue();
        assertThat(node.get("avgScore").asDouble()).isEqualTo(1.67);
    }

    @Test
    @DisplayName("EXCLUDED_HARD 的 0.00 原样输出，不被 stripTrailingZeros 压成 0")
    void excludedHardKeepsTwoDecimals() throws Exception {
        String json = mapperLikeProduction()
                .writeValueAsString(new Sample(new BigDecimal("0.00"), null, null, null));

        assertThat(json).contains("\"avgScore\":0.00");
    }

    @Test
    @DisplayName("matchScore / rate 同样是 number")
    void matchScoreAndRateAreNumbers() throws Exception {
        String json = mapperLikeProduction()
                .writeValueAsString(new Sample(null, new BigDecimal("82.5"), new BigDecimal("0.75"), null));
        JsonNode node = mapperLikeProduction().readTree(json);

        assertThat(node.get("matchScore").isNumber()).isTrue();
        assertThat(node.get("rate").isNumber()).isTrue();
        assertThat(node.get("matchScore").decimalValue()).isEqualByComparingTo("82.50");
        assertThat(node.get("rate").decimalValue()).isEqualByComparingTo("0.75");
    }

    @Test
    @DisplayName("数量字段仍然必须是字符串（铁律 6 未被破坏）")
    void quantityStaysString() throws Exception {
        String json = mapperLikeProduction()
                .writeValueAsString(new Sample(null, null, null, new BigDecimal("500.000")));
        JsonNode node = mapperLikeProduction().readTree(json);

        assertThat(node.get("quantity").isTextual())
                .as("数量字段一旦变成 number，就是铁律 6 的回归")
                .isTrue();
        assertThat(node.get("quantity").asText()).isEqualTo("500");
    }

    @Test
    @DisplayName("null 评分输出 null，不吞字段（契约 v1.1 A4）")
    void nullScoreStaysNull() throws Exception {
        String json = mapperLikeProduction()
                .writeValueAsString(new Sample(null, null, null, null));
        JsonNode node = mapperLikeProduction().readTree(json);

        assertThat(node.has("avgScore")).as("字段必须存在且为 null，不能整个消失").isTrue();
        assertThat(node.get("avgScore").isNull()).isTrue();
    }

    @Test
    @DisplayName("round() 用 HALF_UP 而非默认的 HALF_EVEN")
    void roundUsesHalfUp() {
        assertThat(ScoreSerializer.round(new BigDecimal("0.125"))).isEqualByComparingTo("0.13");
        assertThat(ScoreSerializer.round(new BigDecimal("1.6699999"))).isEqualByComparingTo("1.67");
        assertThat(ScoreSerializer.round(new BigDecimal("-1.005"))).isEqualByComparingTo("-1.01");
    }
}
