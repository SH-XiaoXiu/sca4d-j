package com.sca4d.iot.message;

import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.messaging.DispatchPolicy;
import com.sca4d.core.api.messaging.MessageBus;
import com.sca4d.iot.api.event.DeviceDownlinkFinished;
import com.sca4d.iot.api.message.DeviceDispatchAdmission;
import com.sca4d.iot.api.message.DeviceDispatchRelease;
import com.sca4d.iot.api.message.DeviceDownlink;
import com.sca4d.iot.api.message.DeviceDownlinkStatus;
import com.sca4d.iot.api.message.IotMessageTypes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 把下行消息写成终态，并在同一事务内通过 Outbox 登记 `IOT/DOWNLINK/FINISHED` 事实。
 *
 * <p>事件随终态一起提交或回滚，消费者失败只重试消费者自己，不影响终态。必须在事务内调用。
 */
public class DownlinkCompletion {

    private static final Logger LOG = LoggerFactory.getLogger(DownlinkCompletion.class);

    private final @NotNull DownlinkRepository downlinks;

    private final @NotNull DeviceDeliveryScheduler scheduler;

    private final @NotNull MessageBus messages;

    private final @NotNull Supplier<DeviceDispatchAdmission> admission;

    /**
     * 创建下行终态写入、终态事件登记和发送资源释放入口。
     *
     * @param admission 发送准入实现的提供者；每次释放时才解析，避免与依赖下行服务的实现形成循环依赖
     */
    public DownlinkCompletion(
            @NotNull DownlinkRepository downlinks,
            @NotNull MessageBus messages,
            @NotNull DeviceDeliveryScheduler scheduler,
            @NotNull Supplier<DeviceDispatchAdmission> admission) {
        this.downlinks = Objects.requireNonNull(downlinks, "下行 Repository 不能为空");
        this.messages = Objects.requireNonNull(messages, "MessageBus 不能为空");
        this.scheduler = Objects.requireNonNull(scheduler, "下行发送调度器不能为空");
        this.admission = Objects.requireNonNull(admission, "发送准入提供者不能为空");
    }

    /**
     * 把仍在进行的下行消息转换成给定终态，写入成功时登记终态事件。
     *
     * @param message 终态之前读取的下行消息，用于补全事件中的目标、类别和尝试次数
     * @param status 终态
     * @param failureCode 失败或过期的失败码；成功、取消时为空
     * @param now 进入终态的时间
     * @return 本次调用是否把消息写成了终态；消息已经结束时返回 false 且不登记事件
     */
    public boolean complete(
            @NotNull DeviceDownlink message,
            @NotNull DeviceDownlinkStatus status,
            @Nullable String failureCode,
            @NotNull Instant now) {
        if (!downlinks.complete(message.messageId(), status, failureCode, now)) {
            return false;
        }
        publishFinished(message, status, failureCode, now);
        released(message.messageId(), now);
        return true;
    }

    /**
     * 通知发送准入实现一次发送尝试已经结束，并为它要求唤醒的消息重新登记发送。
     *
     * <p>消息进入终态或回到 PENDING 等待重试后调用；必须在写入状态的同一事务内调用。
     *
     * @param messageId 刚刚离开 SENDING 或 WAITING_ACK 的下行消息标识
     * @param now 当前时间
     */
    public void released(long messageId, @NotNull Instant now) {
        DeviceDownlink latest = downlinks.find(messageId).orElse(null);
        if (latest == null) {
            return;
        }
        for (DeviceDispatchRelease.Wakeup wakeup : admission.get().released(latest, now).wakeups()) {
            scheduler.publishDispatch(wakeup.messageId(), wakeup.attempt(), wakeup.notBefore());
        }
    }

    /**
     * 为已经写成终态的下行消息登记终态事件，用于不经过 {@link #complete} 的终态写入。
     *
     * @param message 终态之前读取的下行消息
     * @param status 终态，不能是进行中的状态
     * @param failureCode 失败或过期的失败码；其他终态为空
     * @param now 进入终态的时间
     */
    public void publishFinished(
            @NotNull DeviceDownlink message,
            @NotNull DeviceDownlinkStatus status,
            @Nullable String failureCode,
            @NotNull Instant now) {
        DeviceDownlinkFinished payload = new DeviceDownlinkFinished(
                message.deviceId(),
                message.bindingGeneration(),
                message.messageId(),
                message.kind(),
                message.targetCode(),
                status,
                failureCode,
                message.attemptCount(),
                message.desiredSequence().isPresent() ? message.desiredSequence().getAsLong() : null,
                message.scheduleId().isPresent() ? message.scheduleId().getAsLong() : null,
                now);
        messages.dispatch(
                new Event<>(
                        IotMessageTypes.DOWNLINK_FINISHED,
                        "downlink-finished:" + message.messageId(),
                        now,
                        payload),
                DispatchPolicy.outbox());
        LOG.trace(
                "下行终态事件已登记 | deviceId={} messageId={} status={}",
                message.deviceId(),
                message.messageId(),
                status);
    }
}
