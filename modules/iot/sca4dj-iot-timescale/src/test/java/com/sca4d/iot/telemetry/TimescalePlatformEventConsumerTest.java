package com.sca4d.iot.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.id.Id;
import com.sca4d.core.api.messaging.IncomingMessage;
import com.sca4d.core.api.name.Name;
import com.sca4d.iot.api.event.DeviceDownlinkAcknowledged;
import com.sca4d.iot.api.event.DeviceScheduleExecuted;
import com.sca4d.iot.api.history.DeviceEventMessage;
import com.sca4d.iot.api.message.IotMessageTypes;
import com.sca4d.iot.api.schedule.DeviceScheduleExecutionStatus;
import com.sca4d.iot.timescale.persistence.TimescaleRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Map;

class TimescalePlatformEventConsumerTest {

    private static final Instant NOW = Instant.parse("2026-11-14T08:00:00Z");

    private final TimescaleRepository repository = mock(TimescaleRepository.class);

    @Test
    @DisplayName("ACK 事件按原有 $downlink.ack 事件格式写入历史库")
    void storesAcknowledgementInLegacyEventFormat() {
        var fact = new DeviceDownlinkAcknowledged(
                20,
                3,
                10,
                "success",
                "DEVICE",
                "ack-1",
                "DEVICE:ack-1",
                Map.of("k", 1),
                NOW,
                NOW.plusSeconds(1));
        var delivery = new IncomingMessage<>(
                Id.of(500),
                new Event<>(IotMessageTypes.DOWNLINK_ACKNOWLEDGED, "key", NOW, fact),
                new Name("TEST"),
                NOW,
                false,
                1);

        new TimescaleDownlinkAcknowledgementConsumer(repository).handleEvent(delivery);

        ArgumentCaptor<DeviceEventMessage> stored = ArgumentCaptor.forClass(DeviceEventMessage.class);
        verify(repository).addEvent(eq(500L), stored.capture());
        assertThat(stored.getValue().eventCode()).isEqualTo("$downlink.ack");
        assertThat(stored.getValue().deviceId()).isEqualTo(20);
        assertThat(stored.getValue().sourceEventId()).isEqualTo("DEVICE:ack-1");
        assertThat(stored.getValue().data())
                .containsEntry("messageId", 10L)
                .containsEntry("ackCode", "success")
                .containsEntry("source", "DEVICE")
                .containsEntry("sourceAcknowledgementId", "ack-1")
                .containsEntry("data", Map.of("k", 1));
        assertThat(stored.getValue().occurredAt()).isEqualTo(NOW);
        assertThat(stored.getValue().receivedAt()).isEqualTo(NOW.plusSeconds(1));
    }

    @Test
    @DisplayName("定时执行事件按原有 $schedule.execution 事件格式写入历史库")
    void storesScheduleExecutionInLegacyEventFormat() {
        var fact = new DeviceScheduleExecuted(
                20,
                3,
                7,
                NOW,
                NOW.plusSeconds(2),
                DeviceScheduleExecutionStatus.ENQUEUED,
                99L,
                null);
        var delivery = new IncomingMessage<>(
                Id.of(501),
                new Event<>(IotMessageTypes.SCHEDULE_EXECUTED, "key", NOW, fact),
                new Name("TEST"),
                NOW,
                false,
                1);

        new TimescaleScheduleExecutionConsumer(repository).handleEvent(delivery);

        ArgumentCaptor<DeviceEventMessage> stored = ArgumentCaptor.forClass(DeviceEventMessage.class);
        verify(repository).addEvent(eq(501L), stored.capture());
        assertThat(stored.getValue().eventCode()).isEqualTo("$schedule.execution");
        assertThat(stored.getValue().sourceEventId()).isEqualTo("7:" + NOW);
        assertThat(stored.getValue().data())
                .containsEntry("scheduleId", 7L)
                .containsEntry("plannedAt", NOW.toString())
                .containsEntry("triggeredAt", NOW.plusSeconds(2).toString())
                .containsEntry("status", "ENQUEUED")
                .containsEntry("messageId", 99L)
                .doesNotContainKey("failureCode");
    }
}
