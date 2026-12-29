package top.katzenyasax.kuaikan.content.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * 为计数对账提供专属单线程调度器，与 OutboxRelay、PostViewCounter 物理隔离。
 *
 * 即使对账执行耗时较长，也不会占用默认 {@code taskScheduler} 池中的线程。
 */
@Configuration
public class ReconcileSchedulerConfig {

    public static final String BEAN_NAME = "reconcileTaskScheduler";

    @Bean(name = BEAN_NAME)
    public ThreadPoolTaskScheduler reconcileTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("reconcile-");
        return scheduler;
    }
}
