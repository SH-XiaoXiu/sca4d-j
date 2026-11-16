package com.sca4d.iot.api.message;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Instant;
import java.util.List;

/** 描述一条下行消息释放共享传输资源后，需要重新检查准入的其他下行消息。 */
public class DeviceDispatchRelease {

    private static final DeviceDispatchRelease NONE = new DeviceDispatchRelease(List.of());

    /** 需要重新登记发送的一条下行消息。 */
    public static class Wakeup {

        private final @Nullable Instant notBefore;

        private final int attempt;

        private final long messageId;

        private Wakeup(long messageId, int attempt, @Nullable Instant notBefore) {
            if (messageId <= 0 || attempt <= 0) {
                throw new IllegalArgumentException("唤醒的下行消息标识和尝试序号必须为正数");
            }
            this.messageId = messageId;
            this.attempt = attempt;
            this.notBefore = notBefore;
        }

        /** @return 需要重新登记发送的下行消息标识 */
        public long messageId() {
            return messageId;
        }

        /** @return 重新登记发送时使用的尝试序号 */
        public int attempt() {
            return attempt;
        }

        /** @return 最早发送时间；为空表示立即发送 */
        public @Nullable Instant notBefore() {
            return notBefore;
        }
    }

    private final @NotNull List<Wakeup> wakeups;

    private DeviceDispatchRelease(@NotNull List<Wakeup> wakeups) {
        this.wakeups = List.copyOf(wakeups);
    }

    /** @return 不需要唤醒其他消息的释放结果 */
    public static @NotNull DeviceDispatchRelease none() {
        return NONE;
    }

    /**
     * @param messageId 需要重新登记发送的下行消息标识
     * @param attempt 重新登记发送时使用的尝试序号
     * @param notBefore 最早发送时间；为空表示立即发送
     * @return 唤醒一条下行消息的释放结果
     */
    public static @NotNull DeviceDispatchRelease wake(long messageId, int attempt, @Nullable Instant notBefore) {
        return new DeviceDispatchRelease(List.of(new Wakeup(messageId, attempt, notBefore)));
    }

    /** @return 需要重新登记发送的下行消息，不可修改，可能为空 */
    public @NotNull @Unmodifiable List<Wakeup> wakeups() {
        return wakeups;
    }
}
