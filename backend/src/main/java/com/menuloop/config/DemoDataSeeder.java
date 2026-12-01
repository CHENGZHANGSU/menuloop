package com.menuloop.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 演示数据种子器（需求 A07）。
 *
 * <p><b>为什么必须有这个类：</b><br>
 * 本地用 H2 内存库，进程重启数据即清空；生产用 Neon（方案 A）数据可持久化，
 * 但首次部署时数据库仍是空的。若不处理，评委打开链接会看到空白应用，
 * 直接导致验收项「评委无需安装软件，通过演示账号即可体验核心流程」失败。
 *
 * <p><b>幂等策略：</b><br>
 * 只在「演示家庭不存在」时初始化。因此：
 * <ul>
 *   <li>H2：每次启动都会重建（因为每次都是空库）</li>
 *   <li>Neon：仅首次部署时初始化，之后重启不会重复插入</li>
 * </ul>
 *
 * <p>可通过配置 {@code menuloop.demo.enabled=false} 或环境变量 {@code DEMO_SEED=false} 关闭。
 *
 * <p><b>种子数据设计要求</b>（每项都对应一条验收标准）：
 * <table border="1">
 *   <tr><th>数据</th><th>目的</th></tr>
 *   <tr><td>含临期批次</td><td>首页「临期食材」与清仓看板非空（C05/B02）</td></tr>
 *   <tr><td>含 1 个过期批次</td><td>验证过期批次不进入推荐与抵扣（规则「食材安全」）</td></tr>
 *   <tr><td>含过敏成员（花生）</td><td>验证硬性否决生效（E04/D05）</td></tr>
 *   <tr><td>含 NEVER + 吃腻 历史评价</td><td>验证第二轮推荐体现第一轮反馈（验收项 8）</td></tr>
 *   <tr><td>一个 VOTING 状态周期</td><td>评委进入即可投票，无需先走完整流程</td></tr>
 * </table>
 *
 * <p><b>待实现</b>：各模块 Repository 就绪后，在此填充具体数据。
 */
@Component
@ConditionalOnProperty(name = "menuloop.demo.enabled", havingValue = "true", matchIfMissing = true)
public class DemoDataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    @Override
    public void run(String... args) {
        // TODO: 注入各模块 Repository 后实现
        //
        // 1. 若演示家庭已存在 → 直接返回（幂等，保护 Neon 上的持久数据）
        // 2. 否则按以下顺序创建：
        //    a. 演示家庭 "The Demo Family"，邀请码固定 DEMO01，isDemo = true
        //    b. 演示账号 demo@menuloop.app（ADMIN）
        //       两个成员：member1@menuloop.app（MEMBER，过敏：花生）
        //                member2@menuloop.app（MEMBER）
        //    c. 食材库存（A/C 模块）：
        //       - 3 个 NEAR_EXPIRY 批次（2~3 天内到期）
        //       - 1 个 EXPIRED 批次（昨天到期）
        //       - 若干 NORMAL 批次
        //    d. 菜品库（D 模块）：8~10 道常见菜，含食材与用量
        //       其中至少 1 道含花生（用于验证硬性否决被排除）
        //    e. 历史菜单 + 历史评价（G 模块）：
        //       至少 1 条 NEVER + reason = TIRED_OF_IT（触发 14 天降权）
        //    f. 一个 VOTING 状态周期（E 模块），含 3~5 道候选菜品
        //
        // 完成后输出日志，便于确认种子是否生效
        log.info("[DemoDataSeeder] 演示数据初始化待实现（依赖各模块 Repository）");
    }
}
