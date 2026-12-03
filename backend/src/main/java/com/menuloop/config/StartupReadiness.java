package com.menuloop.config;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 启动就绪状态闩锁（readiness latch）。
 *
 * <h3>为什么需要这个类</h3>
 *
 * Spring Boot 的启动时序是「先起 Tomcat，再跑 {@code CommandLineRunner}」：
 *
 * <pre>
 * 23:40:50.024  Tomcat started on port 8088      ← 端口已开始接受请求
 * 23:40:50.049  Started MenuLoopApplication
 * 23:40:50.914  [DemoDataSeeder] 演示数据已就绪  ← 0.89 秒之后才种完数据
 * </pre>
 *
 * 在这约 0.9 秒的窗口里，{@code /api/health} 已经返回 200，但演示账号还不存在，
 * 此时任何登录请求都会得到 {@code 40102}（用户名或密码错误）。
 *
 * <p>这不是理论问题，已实测复现：
 * <pre>
 * HEALTH READY at t=+14.17s
 *   t=+14.36s  login code=40102   ← 假就绪，种子器还没跑完
 *   t=+14.93s  login code=0       ← 真正就绪
 * </pre>
 *
 * <p>后果有两个，都很实际：
 * <ol>
 *   <li><b>本地验证脚本偶发失败</b>：{@code verify-login.ps1} 轮询 {@code /api/health}
 *       判定「backend ready」，恰好落进这个窗口时 10 项检查会挂 7 项，
 *       看起来像代码坏了，实际只是起晚了一拍。
 *   <li><b>评委打开链接可能看到错误</b>：云平台冷启动（Render 休眠唤醒、Railway 重启）
 *       后立刻被访问时，演示账号尚不存在，评委登录失败就关掉了页面。
 *       这直接威胁验收项「评委无需安装软件，通过演示账号即可体验核心流程」。
 * </ol>
 *
 * <h3>做法</h3>
 *
 * 用一个原子布尔量把「进程活着」与「可以对外服务」分开：本类实现
 * {@link ApplicationRunner} 并取 {@link Ordered#LOWEST_PRECEDENCE}，
 * 因此<b>在所有其他 runner（含 {@link DemoDataSeeder}）之后</b>才标记就绪。
 * {@code /api/health} 未就绪时返回 HTTP 503，让健康探针与验证脚本自然等待，
 * 而不是拿到一个骗人的 200。
 *
 * <p>选 {@code ApplicationRunner} 而不是让种子器自己调 {@code markReady()}，是为了覆盖
 * {@code DEMO_SEED=false} 的情况——演示数据被关闭时也必须标记就绪，否则会永远 503。
 *
 * <p>注意：这里<b>不</b>查数据库。数据库挂起时不应该让容器被平台重启，
 * 所以本闩锁只反映「启动初始化是否完成」，不反映「Neon 是否存活」。
 */
@Component
public class StartupReadiness implements ApplicationRunner, Ordered {

    private final AtomicBoolean ready = new AtomicBoolean(false);

    /** 启动初始化（演示数据种子等）全部完成，可以对外提供完整服务。 */
    public void markReady() {
        ready.set(true);
    }

    public boolean isReady() {
        return ready.get();
    }

    @Override
    public void run(ApplicationArguments args) {
        markReady();
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
