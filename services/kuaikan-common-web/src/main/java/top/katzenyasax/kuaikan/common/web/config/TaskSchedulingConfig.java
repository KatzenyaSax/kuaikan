package top.katzenyasax.kuaikan.common.web.config;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.autoconfigure.task.TaskSchedulingProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.TaskManagementConfigUtils;

import java.time.Duration;

/**
 * 定时任务调度器配置。
 *
 * Spring Boot 3.x 启用虚拟线程（{@code spring.threads.virtual.enabled=true}）后，
 * 默认会装配 {@code SimpleAsyncTaskScheduler} 并忽略 {@code spring.task.scheduling.pool.size}，
 * 且该调度器对所有 {@code fixedDelay} 任务仅使用单线程执行器，容易导致慢任务阻塞
 * OutboxRelay 等高频任务。
 *
 * 此处显式装配 {@link ThreadPoolTaskScheduler} 并标为 {@link Primary}，
 * 让各服务配置的 {@code spring.task.scheduling.pool.size} 真正生效，同时保留
 * {@code fixedDelay} 单任务不重入语义。
 */
@AutoConfiguration(
        before = TaskSchedulingAutoConfiguration.class,
        afterName = "top.katzenyasax.kuaikan.common.outbox.OutboxAutoConfiguration"
)
@ConditionalOnBean(name = TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME)
@EnableConfigurationProperties(TaskSchedulingProperties.class)
public class TaskSchedulingConfig {

    @Bean(name = "taskScheduler")
    @Primary
    @ConditionalOnMissingBean(name = "taskScheduler")
    public ThreadPoolTaskScheduler taskScheduler(TaskSchedulingProperties properties) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(Math.max(properties.getPool().getSize(), 1));
        scheduler.setThreadNamePrefix(properties.getThreadNamePrefix());
        TaskSchedulingProperties.Shutdown shutdown = properties.getShutdown();
        scheduler.setWaitForTasksToCompleteOnShutdown(shutdown.isAwaitTermination());
        Duration period = shutdown.getAwaitTerminationPeriod();
        if (period != null) {
            scheduler.setAwaitTerminationMillis(period.toMillis());
        }
        return scheduler;
    }
}
