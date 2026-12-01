package com.menuloop.domain.enums;

/**
 * 幂等记录状态（契约 {@code 03 §幂等策略} v1.3）。
 *
 * <p>为什么必须区分「处理中」与「已完成」：
 * <b>只靠「查到记录就返回快照」无法防止并发重复执行</b>。
 * 两个线程同时到达同一个 key 时，它们都查不到记录 → <b>都会执行业务逻辑</b>
 * → 库存被扣两次，然后只有一个能写入快照。捕获冲突只能消掉报错，
 * 消不掉「副作用已经发生两次」这个事实。
 *
 * <p>正确做法是「先占位再执行」：
 * <ol>
 *   <li>先用唯一索引 {@code (family_id, operation, idem_key)} 插入一条 {@link #PENDING} 占位行</li>
 *   <li>插入成功者获得执行权；插入冲突者说明别人正在处理 → 等待其结果</li>
 *   <li>执行成功后把占位行改成 {@link #SUCCESS} 并写入响应快照</li>
 *   <li>执行失败则删除占位行，<b>释放 key 以便重试</b></li>
 * </ol>
 */
public enum IdempotencyStatus {

    /** 已有请求取得该 key 的执行权，业务尚未完成。 */
    PENDING,

    /**
     * 业务已成功完成，{@code responseJson} 是可直接返回给客户端的快照。
     *
     * <p><b>失败的请求永不进入此状态</b>（契约：只缓存已成功的结果）。
     */
    SUCCESS
}
