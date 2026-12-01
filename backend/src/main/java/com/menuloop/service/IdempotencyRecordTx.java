package com.menuloop.service;

import com.menuloop.domain.model.IdempotencyRecord;
import com.menuloop.repository.IdempotencyRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

/**
 * 幂等记录的事务边界封装。
 *
 * <h3>为什么必须独立成 bean</h3>
 * 两点，都是「不报错但静默失效」的经典陷阱：
 * <ol>
 *   <li><b>自调用不走代理</b>：Spring 的 {@code @Transactional} 靠 AOP 代理生效，
 *       同一个类内部的自调用会被静默忽略。写在 {@link IdempotencyService} 里的
 *       {@code @Transactional} 方法自我调用时等于没有事务。</li>
 *   <li><b>无事务时 {@code flush()} 直接抛异常</b>：{@code DELETE ... flush}
 *       在无事务上下文会抛 {@code InvalidDataAccessApiUsageException}。
 *       而「释放占位」这一步若被 {@code try/catch} 吞掉，会让失败请求的占位
 *       永久残留 —— 用户重试永远收到「正在处理中」，功能直接废掉。</li>
 * </ol>
 *
 * <h3>为什么一律用 {@code REQUIRES_NEW}</h3>
 * 占位行的可见性必须<b>独立于</b>业务事务：
 * <ul>
 *   <li>占位要在业务开始<b>前</b>提交，其他线程才能看到并发冲突</li>
 *   <li>成功快照要在业务提交<b>后</b>单独落地，不能因业务回滚而丢失</li>
 * </ul>
 */
@Component
public class IdempotencyRecordTx {

    private final IdempotencyRepository repository;

    public IdempotencyRecordTx(IdempotencyRepository repository) {
        this.repository = repository;
    }

    /**
     * 写入占位行并立即提交。
     *
     * @throws org.springframework.dao.DataIntegrityViolationException 占位已被他人抢先
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void insertPlaceholder(IdempotencyRecord placeholder) {
        repository.saveAndFlush(placeholder);
    }

    /** 删除单条记录（过期或陈旧占位）。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void delete(String recordId) {
        repository.deleteById(recordId);
        repository.flush();
    }

    /**
     * 标记成功并写入快照。
     *
     * @return true = 本次更新成功；false = 占位已不存在（被清理或被接管）
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markSuccess(String familyId, String operation, String idemKey, String responseJson) {
        int updated = repository.markSuccessIfPending(
                familyId, operation, idemKey, responseJson, OffsetDateTime.now());
        return updated > 0;
    }

    /**
     * 释放占位，允许用户重试。
     *
     * @return true = 确实释放了一条 PENDING 占位
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean release(String familyId, String operation, String idemKey) {
        return repository.releasePending(familyId, operation, idemKey) > 0;
    }

    /** 清理过期记录。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int purgeExpired(OffsetDateTime now) {
        return repository.deleteExpired(now);
    }
}
