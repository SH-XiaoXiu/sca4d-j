package com.sca4d.core.api.bootstrap;

import org.jetbrains.annotations.NotNull;

import java.util.Set;

/**
 * 在启动期让持久数据达到声明状态的一个步骤，只在指定初始化节点
 * （{@code sca4dj.bootstrap.enabled=true}）执行。
 *
 * <p>只有结果保存在共享数据库或共享存储、集群里执行一次就足够的操作适合做成步骤，例如写入默认数据。
 * 创建线程、连接、注册实例等每个节点都必须各自完成的初始化，继续使用 Spring 的生命周期机制。
 *
 * <p>步骤必须可以重复执行：已经满足声明的数据保持不变。执行器在同一把分布式锁内串行运行全部步骤，
 * 顺序是阶段 {@link BootstrapPhase}，其次是 {@link #after()} 声明的依赖，最后按编码排序。
 * 执行器不开启事务，事务由步骤调用的服务或步骤自己声明。
 */
public interface BootstrapStep {

    /**
     * 返回在应用内唯一的步骤编码。
     *
     * @return 稳定编码，用于依赖声明、日志和失败信息
     */
    @NotNull
    BootstrapStepCode code();

    /**
     * 返回步骤的操作类型。
     *
     * @return 决定步骤所在阶段
     */
    @NotNull
    BootstrapPhase phase();

    /**
     * 返回必须先于本步骤执行的步骤。
     *
     * @return 依赖的步骤编码；每个都必须存在，且所在阶段不晚于本步骤。默认没有依赖
     */
    default @NotNull Set<BootstrapStepCode> after() {
        return Set.of();
    }

    /**
     * 返回步骤失败时节点的启动结果。
     *
     * @return 默认 {@link BootstrapFailurePolicy#ABORT_STARTUP}
     */
    default @NotNull BootstrapFailurePolicy failurePolicy() {
        return BootstrapFailurePolicy.ABORT_STARTUP;
    }

    /**
     * 执行步骤。
     *
     * <p>执行器已经持有集群启动锁。重复执行时，已经满足声明的数据不能被改写。
     *
     * @throws Exception 步骤失败时抛出；
     *     {@link com.sca4d.core.api.error.exception.BusinessException} 按 {@link #failurePolicy()} 处理，其他异常使节点启动失败
     */
    void run() throws Exception;
}
