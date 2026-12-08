package com.sca4d.core.spring.bootstrap;

import com.sca4d.core.api.bootstrap.BootstrapFailurePolicy;
import com.sca4d.core.api.bootstrap.BootstrapStep;
import com.sca4d.core.api.concurrent.DistributedLock;
import com.sca4d.core.api.concurrent.LockKey;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.spring.exception.CoreSpringException;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;

import java.time.Duration;
import java.util.Objects;

/** 在初始化节点执行启动计划。 */
final class BootstrapRunner implements ApplicationRunner, Ordered {

    private static final Logger LOG = LoggerFactory.getLogger(BootstrapRunner.class);

    /** 在 IAM（0）和初始密码（100）之后、依赖默认数据的运行器（200 起）之前执行。 */
    private static final int ORDER = 150;

    private static final LockKey BOOTSTRAP_LOCK = new LockKey(TreeCode.ofSegment("BOOTSTRAP"));

    private final @NotNull BootstrapPlan plan;

    private final @NotNull DistributedLock distributedLock;

    private final @NotNull Duration lockWait;

    /**
     * @param plan 已校验并排好顺序的启动步骤
     * @param distributedLock 多个初始化节点同时启动时的互斥锁
     * @param lockWait 等待启动锁的最长时间
     */
    BootstrapRunner(
            @NotNull BootstrapPlan plan,
            @NotNull DistributedLock distributedLock,
            @NotNull Duration lockWait) {
        this.plan = Objects.requireNonNull(plan, "启动计划不能为空");
        this.distributedLock = Objects.requireNonNull(distributedLock, "分布式锁不能为空");
        this.lockWait = Objects.requireNonNull(lockWait, "启动锁等待时间不能为空");
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    /**
     * 取得启动锁后顺序运行全部步骤。
     *
     * <p>{@link BusinessException} 按步骤的 {@link BootstrapFailurePolicy} 处理；
     * 其他异常和策略为 {@link BootstrapFailurePolicy#ABORT_STARTUP} 的失败包装为 {@link CoreSpringException}
     * 并使节点启动失败，消息带步骤编码。
     *
     * @throws CoreSpringException 步骤失败且不能放过，或等待启动锁超时之外的锁内任务失败时抛出
     */
    @Override
    public void run(@NotNull ApplicationArguments arguments) {
        if (plan.steps().isEmpty()) {
            LOG.debug("没有需要执行的启动步骤 | steps=0");
            return;
        }

        long started = System.nanoTime();
        distributedLock.execute(BOOTSTRAP_LOCK, lockWait, () -> {
            for (BootstrapStep step : plan.steps()) {
                long stepStarted = System.nanoTime();
                try {
                    step.run();
                } catch (BusinessException exception) {
                    // 只有声明了继续启动的步骤才放过业务拒绝，其他步骤的业务拒绝同样使节点启动失败。
                    if (step.failurePolicy() == BootstrapFailurePolicy.ABORT_STARTUP) {
                        throw failure(step, exception);
                    }
                    LOG.warn(
                            "启动步骤失败，已按策略继续启动 | step={} phase={} reason={}",
                            step.code(),
                            step.phase(),
                            exception.errorCode().code(),
                            exception);
                    continue;
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw failure(step, exception);
                } catch (Exception exception) {
                    throw failure(step, exception);
                }
                LOG.debug(
                        "启动步骤已完成 | step={} phase={} elapsedMs={}",
                        step.code(),
                        step.phase(),
                        elapsedMillis(stepStarted));
            }
            return null;
        });
        LOG.info("启动步骤已全部执行 | steps={} elapsedMs={}", plan.steps().size(), elapsedMillis(started));
    }

    private static @NotNull CoreSpringException failure(@NotNull BootstrapStep step, @NotNull Exception cause) {
        return new CoreSpringException("启动步骤失败: " + step.code(), cause);
    }

    private static long elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
