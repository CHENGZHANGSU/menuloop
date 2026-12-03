package com.menuloop.config;

import com.menuloop.service.DemoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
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
 * <p>具体数据构造逻辑见 {@link DemoService#seed()}。
 *
 * <p><b>启动顺序：</b>显式声明 {@link Ordered#HIGHEST_PRECEDENCE}，
 * 保证本类在 {@link StartupReadiness}（{@code LOWEST_PRECEDENCE}）之前执行完。
 * 若不声明顺序，Spring 对 {@code CommandLineRunner} 与 {@code ApplicationRunner}
 * 的默认 order 都是 0，两者并列，{@code /api/health} 可能在种子完成前就报告就绪。
 */
@Component
@ConditionalOnProperty(name = "menuloop.demo.enabled", havingValue = "true", matchIfMissing = true)
public class DemoDataSeeder implements CommandLineRunner, Ordered {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final DemoService demoService;

    public DemoDataSeeder(DemoService demoService) {
        this.demoService = demoService;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public void run(String... args) {
        try {
            boolean created = demoService.seed();
            if (created) {
                log.info("[DemoDataSeeder] 演示数据已就绪：账号 {} / {}，邀请码 {}",
                        DemoService.DEMO_USERNAME, DemoService.DEMO_PASSWORD,
                        DemoService.DEMO_INVITE_CODE);
            }
        } catch (Exception ex) {
            // 种子失败不能让应用起不来 —— 评委至少还能手动注册体验。
            // 但必须打完整堆栈，否则排查时无从下手。
            log.error("[DemoDataSeeder] 演示数据初始化失败，应用仍会启动，"
                    + "但演示账号不可用（请检查上面的异常）", ex);
        }
    }
}
