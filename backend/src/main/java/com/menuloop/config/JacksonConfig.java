package com.menuloop.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.math.BigDecimal;

/**
 * Jackson 配置：数量序列化为<b>十进制字符串</b>（铁律 6）。
 *
 * <p><b>为什么默认字符串、例外才是 number</b>：
 * 铁律 6 禁止 float 往返（{@code 0.1+0.2} 事故）。把 {@link BigDecimal} 的默认行为
 * 改成输出字符串，则<b>忘记加注解是安全的</b>；反之若默认输出 number，
 * 漏一处就是精度事故，且很难在测试中发现。
 *
 * <p><b>例外</b>：{@code avgScore} / {@code matchScore} 按契约 v1.1 必须是
 * JSON number 固定 2 位。它们用 {@link ScoreSerializer} 显式覆盖，
 * 只在这两个展示字段上生效，不参与后续运算。
 */
@Configuration
public class JacksonConfig {

    /**
     * 数量 → JSON 字符串。
     *
     * <p>{@code stripTrailingZeros().toPlainString()} 而非 {@code toString()}：
     * 后者对 {@code 1000} 可能输出 {@code 1E+3}，前端拿去 {@code parseFloat} 虽能解，
     * 但契约示例是 {@code "500"} 这种朴素形式，保持可读性。
     */
    static class QuantitySerializer extends JsonSerializer<BigDecimal> {
        @Override
        public void serialize(BigDecimal value, JsonGenerator gen, SerializerProvider serializers)
                throws IOException {
            if (value == null) {
                gen.writeNull();
                return;
            }
            BigDecimal normalized = value.stripTrailingZeros();
            // stripTrailingZeros 对 0 会留下 scale，统一成 "0"
            if (normalized.compareTo(BigDecimal.ZERO) == 0) {
                gen.writeString("0");
                return;
            }
            gen.writeString(normalized.toPlainString());
        }
    }

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer bigDecimalAsStringCustomizer() {
        return builder -> {
            SimpleModule module = new SimpleModule("menuloop-quantity");
            module.addSerializer(BigDecimal.class, new QuantitySerializer());
            builder.modulesToInstall(module);
        };
    }
}
