package com.menuloop.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.enums.IdempotencyStatus;
import com.menuloop.domain.model.IdempotencyRecord;
import com.menuloop.repository.IdempotencyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 幂等执行器（需求 I10，契约 {@code 03 §幂等策略} 策略 A）。
 *
 * <h3>核心语义</h3>
 * <ul>
 *   <li>同 key 首次成功 → 后续原样返回首次响应，<b>业务不再执行</b></li>
 *   <li>同 key 首次失败 → 占位被释放，<b>允许重试重新执行</b>（失败不占用 key）</li>
 *   <li>同 key 超过 TTL（24h）→ 视为全新 key，正常执行</li>
 *   <li>无 key → 直接执行，不做幂等</li>
 * </ul>
 *
 * <h3>为什么是「先占位、再执行」，而不是契约伪代码的「先查、后执行」</h3>
 * 契约 v1.3 的伪代码在并发下有漏洞：
 * <pre>
 * A: 查 → 无记录        B: 查 → 无记录      ← 两个都进来了
 * A: 扣库存 3 份        B: 扣库存 3 份      ← 副作用发生两次
 * A: 写快照             B: 写快照 → 唯一冲突 → 捕获后回查 A 的结果
 * </pre>
 * 捕获冲突只能让 B「不报错」，<b>无法撤销 B 已经造成的副作用</b>。
 * 这恰恰是验收项「重复提交不会造成重复入库或库存扣减」要防的场景。
 *
 * <p>因此本实现用唯一索引 {@code (family_id, operation, idem_key)} 做<b>抢占</b>：
 * 先插入 {@link IdempotencyStatus#PENDING} 占位行，插入成功者才有权执行业务；
 * 插入冲突者等待其结果复用，<b>绝不重复执行</b>。
 *
 * <h3>事务</h3>
 * 本类方法<b>不加</b> {@code @Transactional}：占位、快照、释放都要独立于调用方的
 * 业务事务提交，否则并发方看不到占位、或业务回滚会连带丢失快照。
 * 所有事务边界集中在 {@link IdempotencyRecordTx}（独立 bean，避免自调用失效）。
 */
@Service
public class IdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);

    // ================= operation 常量（契约要求的稳定字符串） =================

    public static final String OP_MEAL_COMPLETE = "MEAL_COMPLETE";
    public static final String OP_PURCHASE_ITEM = "PURCHASE_ITEM";
    public static final String OP_VOTE_SUBMIT = "VOTE_SUBMIT";
    public static final String OP_MENU_CONFIRM = "MENU_CONFIRM";
    public static final String OP_DEMO_RESET = "DEMO_RESET";

    /** 快照 TTL（契约：24 小时）。 */
    public static final Duration TTL = Duration.ofHours(24);

    /** 占位者崩溃后允许他人接管的阈值。 */
    public static final Duration STALE_AFTER = Duration.ofMinutes(2);

    private static final long POLL_INTERVAL_MS = 50L;
    private static final long MAX_WAIT_MS = 10_000L;

    private final IdempotencyRepository repository;
    private final IdempotencyRecordTx tx;
    private final ObjectMapper objectMapper;

    public IdempotencyService(IdempotencyRepository repository,
                              IdempotencyRecordTx tx,
                              ObjectMapper objectMapper) {
        this.repository = repository;
        this.tx = tx;
        this.objectMapper = objectMapper;
    }

    /**
     * 带幂等地执行一次业务操作。
     *
     * @param familyId   所属家庭（隔离维度）
     * @param operation  稳定操作标识，用本类常量
     * @param idemKey    客户端幂等键；null/空白表示不做幂等
     * @param resultType 结果类型（用于反序列化快照）
     * @param supplier   真实业务逻辑
     */
    public <T> T execute(String familyId, String operation, String idemKey,
                         TypeReference<T> resultType, Supplier<T> supplier) {

        if (idemKey == null || idemKey.isBlank()) {
            return supplier.get();
        }
        if (familyId == null || familyId.isBlank()) {
            log.warn("[Idem] operation={} 缺少 familyId，跳过幂等", operation);
            return supplier.get();
        }

        // ---------- ① 可复用的成功结果？ ----------
        Optional<IdempotencyRecord> existing =
                repository.findByFamilyIdAndOperationAndIdemKey(familyId, operation, idemKey);

        if (existing.isPresent()) {
            IdempotencyRecord record = existing.get();
            OffsetDateTime now = OffsetDateTime.now();

            if (record.isExpired()) {
                log.debug("[Idem] key 已过期，重新执行 op={} key={}", operation, idemKey);
                tx.delete(record.getId());
            } else if (record.isSuccess()) {
                log.debug("[Idem] 命中快照 op={} key={}", operation, idemKey);
                return deserialize(record.getResponseJson(), resultType);
            } else if (record.isStalePending(now, STALE_AFTER)) {
                log.warn("[Idem] 占位陈旧，接管重试 op={} key={}", operation, idemKey);
                tx.delete(record.getId());
            } else {
                // 别人正在处理 → 等它的结果，绝不重复执行
                return awaitOtherResult(familyId, operation, idemKey, resultType);
            }
        }

        // ---------- ② 抢占占位行 ----------
        if (!tryClaim(familyId, operation, idemKey)) {
            return awaitOtherResult(familyId, operation, idemKey, resultType);
        }

        // ---------- ③ 独占执行权 ----------
        try {
            T result = supplier.get();
            String snapshot = serialize(result);
            if (!tx.markSuccess(familyId, operation, idemKey, snapshot)) {
                log.warn("[Idem] 占位在执行业务期间已失效 op={} key={}（结果仍正常返回）",
                        operation, idemKey);
            }
            return result;

        } catch (RuntimeException ex) {
            // 关键：失败必须释放 key，否则用户重试永远拿到同一个失败结果
            try {
                tx.release(familyId, operation, idemKey);
            } catch (RuntimeException relEx) {
                log.warn("[Idem] 释放占位失败 op={} key={}", operation, idemKey, relEx);
            }
            throw ex;
        }
    }

    /** 抢占占位行：true = 抢到执行权。 */
    private boolean tryClaim(String familyId, String operation, String idemKey) {
        try {
            tx.insertPlaceholder(IdempotencyRecord.pending(
                    familyId, operation, idemKey, OffsetDateTime.now().plus(TTL)));
            return true;
        } catch (DataIntegrityViolationException ex) {
            // 唯一索引冲突 = 别人已抢到，不是错误
            log.debug("[Idem] 占位冲突，等待持有者 op={} key={}", operation, idemKey);
            return false;
        }
    }

    /** 等待并发持有者写入结果。 */
    private <T> T awaitOtherResult(String familyId, String operation, String idemKey,
                                   TypeReference<T> resultType) {
        long deadline = System.currentTimeMillis() + MAX_WAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            sleep(POLL_INTERVAL_MS);

            Optional<IdempotencyRecord> record =
                    repository.findByFamilyIdAndOperationAndIdemKey(familyId, operation, idemKey);
            if (record.isEmpty()) {
                // 持有者失败并释放了占位 → 让调用方重试（不能静默执行两次）
                throw new ApiException(ErrorCode.DUPLICATE_SUBMISSION,
                        "The same request is being processed, please retry");
            }
            if (record.get().isSuccess()) {
                return deserialize(record.get().getResponseJson(), resultType);
            }
        }
        throw new ApiException(ErrorCode.DUPLICATE_SUBMISSION,
                "The same request is still in progress, please retry");
    }

    private String serialize(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            log.warn("[Idem] 响应快照序列化失败，将不缓存响应体", ex);
            return null;
        }
    }

    private <T> T deserialize(String json, TypeReference<T> type) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception ex) {
            log.warn("[Idem] 快照反序列化失败", ex);
            return null;
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new ApiException(ErrorCode.DUPLICATE_SUBMISSION,
                    "Request interrupted while waiting for the first result");
        }
    }

    /** 清理过期快照（定时任务调用）。 */
    public int purgeExpired() {
        int removed = tx.purgeExpired(OffsetDateTime.now());
        if (removed > 0) {
            log.info("[Idem] 清理过期快照 {} 条", removed);
        }
        return removed;
    }

    /** 供测试观测。 */
    public long countByStatus(IdempotencyStatus status) {
        return repository.countByStatus(status);
    }
}
