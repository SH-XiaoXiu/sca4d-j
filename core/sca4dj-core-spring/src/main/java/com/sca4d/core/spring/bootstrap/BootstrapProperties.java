package com.sca4d.core.spring.bootstrap;

import org.jetbrains.annotations.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

/** 控制当前节点是否是指定初始化节点，以及初始化节点等待集群启动锁的时间。 */
@ConfigurationProperties("sca4dj.bootstrap")
public class BootstrapProperties {

    /** 配置键 {@code sca4dj.bootstrap.enabled}，默认 {@code false}；为 {@code true} 时本节点启动后执行全部启动步骤。 */
    private boolean enabled;

    /** 配置键 {@code sca4dj.bootstrap.lock-wait}，默认 5 分钟；其他初始化节点正在执行时，本节点最多等待这么久。 */
    private @NotNull Duration lockWait = Duration.ofMinutes(5);

    public BootstrapProperties() {
    }

    /** @return 当前节点负责执行启动步骤时返回 {@code true} */
    public boolean isEnabled() {
        return enabled;
    }

    /** @param enabled 是否让当前节点成为指定初始化节点 */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /** @return 等待集群启动锁的最长时间 */
    public @NotNull Duration getLockWait() {
        return lockWait;
    }

    /**
     * @param lockWait 等待集群启动锁的最长时间，必须为正
     * @throws IllegalArgumentException 时间为零或负数时抛出
     */
    public void setLockWait(@NotNull Duration lockWait) {
        Objects.requireNonNull(lockWait, "启动锁等待时间不能为空");
        if (lockWait.isZero() || lockWait.isNegative()) {
            throw new IllegalArgumentException("启动锁等待时间必须为正: " + lockWait);
        }
        this.lockWait = lockWait;
    }
}
