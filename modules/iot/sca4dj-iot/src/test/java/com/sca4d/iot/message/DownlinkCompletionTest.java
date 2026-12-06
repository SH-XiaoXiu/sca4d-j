package com.sca4d.iot.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.messaging.DispatchPolicy;
import com.sca4d.core.api.messaging.MessageBus;
import com.sca4d.iot.api.event.DeviceDownlinkFinished;
import com.sca4d.iot.api.message.AcknowledgementPolicy;
import com.sca4d.iot.api.message.DeviceDispatchAdmission;
import com.sca4d.iot.api.message.DeviceDispatchDecision;
import com.sca4d.iot.api.message.DeviceDispatchRelease;
import com.sca4d.iot.api.message.DeviceDownlink;
import com.sca4d.iot.api.message.DeviceDownlinkKind;
import com.sca4d.iot.api.message.DeviceDownlinkStatus;
import com.sca4d.iot.api.message.IotMessageTypes;
import com.sca4d.iot.api.message.RetryPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

class DownlinkCompletionTest {

    private static final Instant NOW = Instant.parse("2026-11-14T08:00:00Z");

    private final DownlinkRepository downlinks = mock(DownlinkRepository.class);

    private final MessageBus messages = mock(MessageBus.class);

    private final DeviceDeliveryScheduler scheduler = mock(DeviceDeliveryScheduler.class);

    private DeviceDispatchRelease release = DeviceDispatchRelease.none();

    private final DownlinkCompletion completion = new DownlinkCompletion(
            downlinks,
            messages,
            scheduler,
            () -> new DeviceDispatchAdmission() {
                @Override
                public DeviceDispatchDecision admit(DeviceDownlink message, int attempt, Instant now) {
                    return DeviceDispatchDecision.allow();
                }

                @Override
                public DeviceDispatchRelease released(DeviceDownlink message, Instant now) {
                    return release;
                }
            });

    @Test
    @DisplayName("写入终态成功时通过 Outbox 登记终态事件，携带失败码和尝试次数")
    @SuppressWarnings("unchecked")
    void publishesFinishedFactThroughOutbox() {
        DeviceDownlink message = command(DeviceDownlinkStatus.WAITING_ACK);
        when(downlinks.complete(10, DeviceDownlinkStatus.FAILED, "ACK_TIMEOUT", NOW)).thenReturn(true);

        boolean finished = completion.complete(message, DeviceDownlinkStatus.FAILED, "ACK_TIMEOUT", NOW);

        assertThat(finished).isTrue();
        ArgumentCaptor<Event<DeviceDownlinkFinished>> event = ArgumentCaptor.forClass(Event.class);
        verify(messages).dispatch(
                event.capture(),
                argThat(policy -> policy.mode() == DispatchPolicy.Mode.OUTBOX));
        assertThat(event.getValue().type()).isSameAs(IotMessageTypes.DOWNLINK_FINISHED);
        assertThat(event.getValue().businessKey()).isEqualTo("downlink-finished:10");
        DeviceDownlinkFinished payload = event.getValue().payload();
        assertThat(payload.messageId()).isEqualTo(10);
        assertThat(payload.deviceId()).isEqualTo(20);
        assertThat(payload.targetCode()).isEqualTo("reboot");
        assertThat(payload.status()).isEqualTo(DeviceDownlinkStatus.FAILED);
        assertThat(payload.failureCode()).isEqualTo("ACK_TIMEOUT");
        assertThat(payload.attemptCount()).isEqualTo(2);
        assertThat(payload.finishedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("消息已经结束时不重复登记终态事件")
    void ignoresMessageThatIsAlreadyFinished() {
        DeviceDownlink message = command(DeviceDownlinkStatus.SUCCEEDED);
        when(downlinks.complete(10, DeviceDownlinkStatus.CANCELLED, null, NOW)).thenReturn(false);

        assertThat(completion.complete(message, DeviceDownlinkStatus.CANCELLED, null, NOW)).isFalse();

        verify(messages, never()).dispatch(any(), any());
    }

    @Test
    @DisplayName("终态写入后通知准入实现释放资源，并按它要求的结果重新登记发送")
    void releasesDispatchResourceAndWakesNextMessage() {
        DeviceDownlink message = command(DeviceDownlinkStatus.FAILED);
        when(downlinks.complete(10, DeviceDownlinkStatus.FAILED, "ACK_TIMEOUT", NOW)).thenReturn(true);
        when(downlinks.find(10)).thenReturn(Optional.of(message));
        release = DeviceDispatchRelease.wake(11, 1, NOW.plusSeconds(5));

        completion.complete(message, DeviceDownlinkStatus.FAILED, "ACK_TIMEOUT", NOW);

        verify(scheduler).publishDispatch(11, 1, NOW.plusSeconds(5));
    }

    /** 创建已经发送两次的 COMMAND 下行消息。 */
    private static DeviceDownlink command(DeviceDownlinkStatus status) {
        return new DeviceDownlink(
                10,
                20,
                1,
                DeviceDownlinkKind.COMMAND,
                "reboot",
                null,
                null,
                null,
                Map.of(),
                mock(AcknowledgementPolicy.class),
                Duration.ofSeconds(30),
                mock(RetryPolicy.class),
                status,
                2,
                null,
                NOW.minusSeconds(60));
    }
}
