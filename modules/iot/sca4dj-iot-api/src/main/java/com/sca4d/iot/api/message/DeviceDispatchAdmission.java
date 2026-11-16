package com.sca4d.iot.api.message;

import org.jetbrains.annotations.NotNull;

import java.time.Instant;

/** 在发送事务中检查共享传输资源是否允许本次尝试；延后不会消耗发送次数或 ACK 等待时间。 */
@FunctionalInterface
public interface DeviceDispatchAdmission {
    /** @return 本次消息的发送准入结果；实现方可在当前事务内持久化资源占用 */
    @NotNull
    DeviceDispatchDecision admit(@NotNull DeviceDownlink message, int attempt, @NotNull Instant now);

    /**
     * 一次发送尝试结束后释放资源：消息已经离开 SENDING 和 WAITING_ACK，进入终态或回到 PENDING 等待重试。
     *
     * <p>与 {@link #admit} 成对使用，在改变下行状态的同一事务内调用，实现可以在该事务内更新占用记录。
     * 实现必须保持轻量，失败会让整个下行状态变化回滚。未实现时没有占用需要释放。
     *
     * @param message 状态变化后重新读取的下行消息，可能不是本实现占用过资源的消息
     * @param now 当前时间
     * @return 需要重新检查准入的其他消息；没有时返回 {@link DeviceDispatchRelease#none()}
     */
    default @NotNull DeviceDispatchRelease released(@NotNull DeviceDownlink message, @NotNull Instant now) {
        return DeviceDispatchRelease.none();
    }
}
