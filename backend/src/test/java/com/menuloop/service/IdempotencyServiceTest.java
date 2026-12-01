package com.menuloop.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.enums.IdempotencyStatus;
import com.menuloop.domain.model.IdempotencyRecord;
import com.menuloop.repository.IdempotencyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 幂等执行器的集成测试（契约 {@code 03 §幂等策略} v1.3）。
 *
 * <p><b>为什么必须是集成测试而非纯单元测试</b>：
 * 幂等的全部价值都建立在「数据库唯一索引」和「事务传播」上。
 * mock 掉 Repository 就测不出唯一约束冲突、也测不出占位行是否真的对并发可见 ——
 * 那样测试会永远通过，而线上仍然重复扣库存。
 */
@SpringBootTest
class IdempotencyServiceTest {

    private static final String FAMILY = "f_test_idem";
    private static final String OP = IdempotencyService.OP_MEAL_COMPLETE;
    private static final TypeReference<Map<String, Object>> MAP_TYPE =
            new TypeReference<Map<String, Object>>() {
            };

    @Autowired
    private IdempotencyService idempotencyService;

    @Autowired
    private IdempotencyRepository repository;

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    // ------------------------------------------------------------------
    // ① 同 key 重复调用 → 只执行一次，返回同一结果
    // ------------------------------------------------------------------

    @Test
    @DisplayName("同 key 重复调用：业务只执行一次，两次返回同一结果")
    void sameKeyExecutesOnce() {
        AtomicInteger executions = new AtomicInteger();

        Map<String, Object> first = idempotencyService.execute(
                FAMILY, OP, "key-1", MAP_TYPE,
                () -> Map.of("status", "COMPLETED", "run", executions.incrementAndGet()));

        Map<String, Object> second = idempotencyService.execute(
                FAMILY, OP, "key-1", MAP_TYPE,
                () -> Map.of("status", "COMPLETED", "run", executions.incrementAndGet()));

        assertThat(executions.get())
                .as("业务逻辑必须只执行一次")
                .isEqualTo(1);
        assertThat(second).isEqualTo(first);
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("不同 key：各自独立执行")
    void differentKeysExecuteIndependently() {
        AtomicInteger executions = new AtomicInteger();
        java.util.function.Supplier<Map<String, Object>> logic =
                () -> Map.of("run", executions.incrementAndGet());

        idempotencyService.execute(FAMILY, OP, "key-a", MAP_TYPE, logic);
        idempotencyService.execute(FAMILY, OP, "key-b", MAP_TYPE, logic);

        assertThat(executions.get()).isEqualTo(2);
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("不同 operation 的同名 key：互不干扰（operation 是隔离维度）")
    void operationIsolation() {
        AtomicInteger executions = new AtomicInteger();
        java.util.function.Supplier<Map<String, Object>> logic =
                () -> Map.of("run", executions.incrementAndGet());

        idempotencyService.execute(FAMILY, IdempotencyService.OP_MEAL_COMPLETE, "same", MAP_TYPE, logic);
        idempotencyService.execute(FAMILY, IdempotencyService.OP_PURCHASE_ITEM, "same", MAP_TYPE, logic);

        assertThat(executions.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("不同 familyId 的同名 key：互不干扰（家庭隔离）")
    void familyIsolation() {
        AtomicInteger executions = new AtomicInteger();
        java.util.function.Supplier<Map<String, Object>> logic =
                () -> Map.of("run", executions.incrementAndGet());

        idempotencyService.execute("familyA", OP, "same", MAP_TYPE, logic);
        idempotencyService.execute("familyB", OP, "same", MAP_TYPE, logic);

        assertThat(executions.get()).isEqualTo(2);
    }

    // ------------------------------------------------------------------
    // ② 失败后同 key 重试 → 能重新执行（不被缓存阻塞）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("首次失败后：同 key 重试能重新执行（失败不占用 key，关键！）")
    void failureDoesNotBlockRetry() {
        AtomicInteger attempts = new AtomicInteger();

        // 第一次：抛业务异常
        assertThatThrownBy(() -> idempotencyService.execute(
                FAMILY, OP, "retry-key", MAP_TYPE,
                () -> {
                    attempts.incrementAndGet();
                    throw new ApiException(ErrorCode.INSUFFICIENT_STOCK);
                }))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Insufficient stock");

        // 失败不能留下占位记录，否则用户重试永远拿到同一个失败
        assertThat(repository.countByStatus(IdempotencyStatus.PENDING))
                .as("失败后不应残留 PENDING 占位行")
                .isZero();

        // 第二次：同 key 重试必须能真正执行
        Map<String, Object> result = idempotencyService.execute(
                FAMILY, OP, "retry-key", MAP_TYPE,
                () -> Map.of("run", attempts.incrementAndGet()));

        assertThat(attempts.get()).as("重试应重新执行").isEqualTo(2);
        assertThat(result).containsEntry("run", 2);
    }

    @Test
    @DisplayName("失败重试成功后再重复：改为返回重试后的结果，不再执行")
    void afterRetrySucceedsSubsequentCallsAreCached() {
        AtomicInteger attempts = new AtomicInteger();

        assertThatThrownBy(() -> idempotencyService.execute(
                FAMILY, OP, "k", MAP_TYPE, () -> {
                    attempts.incrementAndGet();
                    throw new IllegalStateException("boom");
                }))
                .isInstanceOf(IllegalStateException.class);

        idempotencyService.execute(FAMILY, OP, "k", MAP_TYPE,
                () -> Map.of("run", attempts.incrementAndGet()));

        idempotencyService.execute(FAMILY, OP, "k", MAP_TYPE,
                () -> Map.of("run", attempts.incrementAndGet()));

        assertThat(attempts.get()).isEqualTo(2);   // 失败1次 + 成功1次，第三次走缓存
    }

    // ------------------------------------------------------------------
    // ③ 超过 TTL → 重新执行
    // ------------------------------------------------------------------

    @Test
    @DisplayName("超过 TTL：视为全新 key，重新执行")
    void expiredRecordAllowsReexecution() {
        AtomicInteger executions = new AtomicInteger();
        java.util.function.Supplier<Map<String, Object>> logic =
                () -> Map.of("run", executions.incrementAndGet());

        idempotencyService.execute(FAMILY, OP, "ttl-key", MAP_TYPE, logic);
        assertThat(executions.get()).isEqualTo(1);

        // 把记录改成已过期（模拟 24h 后）
        IdempotencyRecord record = repository
                .findByFamilyIdAndOperationAndIdemKey(FAMILY, OP, "ttl-key")
                .orElseThrow();
        record.setExpiresAt(OffsetDateTime.now().minusHours(1));
        repository.saveAndFlush(record);

        idempotencyService.execute(FAMILY, OP, "ttl-key", MAP_TYPE, logic);

        assertThat(executions.get()).as("过期后应重新执行").isEqualTo(2);
    }

    // ------------------------------------------------------------------
    // ④ 并发同 key → 不抛异常给用户，且业务只执行一次
    // ------------------------------------------------------------------

    @Test
    @DisplayName("并发同 key：业务只执行一次，所有调用方拿到相同结果，不抛异常")
    void concurrentSameKeyExecutesOnce() throws Exception {
        int threads = 8;
        AtomicInteger executions = new AtomicInteger();
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch doneGate = new CountDownLatch(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        java.util.concurrent.ConcurrentLinkedQueue<Object> results =
                new java.util.concurrent.ConcurrentLinkedQueue<>();
        java.util.concurrent.ConcurrentLinkedQueue<Throwable> errors =
                new java.util.concurrent.ConcurrentLinkedQueue<>();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    startGate.await();
                    Map<String, Object> r = idempotencyService.execute(
                            FAMILY, OP, "concurrent-key", MAP_TYPE, () -> {
                                executions.incrementAndGet();
                                // 模拟真实业务耗时，放大并发窗口
                                sleepQuietly(120);
                                return Map.of("status", "COMPLETED");
                            });
                    results.add(r);
                } catch (Throwable t) {
                    errors.add(t);
                } finally {
                    doneGate.countDown();
                }
            });
        }

        startGate.countDown();
        assertThat(doneGate.await(30, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(errors).as("并发同 key 不应把异常抛给用户").isEmpty();
        assertThat(executions.get())
                .as("并发下业务必须只执行一次 —— 这是防重复扣库存的核心")
                .isEqualTo(1);
        assertThat(results).as("所有调用方都应拿到结果").hasSize(threads);
        assertThat(repository.count())
                .as("唯一索引保证只留一条记录")
                .isEqualTo(1);
    }

    // ------------------------------------------------------------------
    // 边界：无 key 不做幂等
    // ------------------------------------------------------------------

    @Test
    @DisplayName("无 key（null/空白）：每次直接执行，不写幂等表")
    void nullKeySkipsIdempotency() {
        AtomicInteger executions = new AtomicInteger();
        java.util.function.Supplier<Map<String, Object>> logic =
                () -> Map.of("run", executions.incrementAndGet());

        idempotencyService.execute(FAMILY, OP, null, MAP_TYPE, logic);
        idempotencyService.execute(FAMILY, OP, "", MAP_TYPE, logic);
        idempotencyService.execute(FAMILY, OP, "   ", MAP_TYPE, logic);

        assertThat(executions.get()).isEqualTo(3);
        assertThat(repository.count()).as("无 key 不应写幂等表").isZero();
    }

    @Test
    @DisplayName("清理任务：删除过期记录，保留有效记录")
    void purgeRemovesOnlyExpired() {
        idempotencyService.execute(FAMILY, OP, "keep", MAP_TYPE, () -> Map.of("a", 1));
        idempotencyService.execute(FAMILY, OP, "drop", MAP_TYPE, () -> Map.of("b", 2));

        IdempotencyRecord expired = repository
                .findByFamilyIdAndOperationAndIdemKey(FAMILY, OP, "drop").orElseThrow();
        expired.setExpiresAt(OffsetDateTime.now().minusDays(2));
        repository.saveAndFlush(expired);

        int removed = idempotencyService.purgeExpired();

        assertThat(removed).isEqualTo(1);
        assertThat(repository.findByFamilyIdAndOperationAndIdemKey(FAMILY, OP, "keep")).isPresent();
        assertThat(repository.findByFamilyIdAndOperationAndIdemKey(FAMILY, OP, "drop")).isEmpty();
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
