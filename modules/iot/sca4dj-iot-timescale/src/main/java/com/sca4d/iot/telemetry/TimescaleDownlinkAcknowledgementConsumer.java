package com.sca4d.iot.telemetry;

import com.baomidou.dynamic.datasource.annotation.DS;
import com.sca4d.core.api.annotation.SystemExecution;
import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.event.EventType;
import com.sca4d.core.api.messaging.EventHandler;
import com.sca4d.core.api.messaging.HandlingDecision;
import com.sca4d.core.api.messaging.IncomingMessage;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.iot.api.IotCapabilities;
import com.sca4d.iot.api.event.DeviceDownlinkAcknowledged;
import com.sca4d.iot.api.history.DeviceEventMessage;
import com.sca4d.iot.api.message.IotMessageTypes;
import com.sca4d.iot.config.IotTimescale;
import com.sca4d.iot.timescale.persistence.TimescaleRepository;
import org.jetbrains.annotations.NotNull;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Objects;

/** 消费下行 ACK 事件，并以 `$downlink.ack` 事件的存储格式幂等写入 TimescaleDB。 */
public class TimescaleDownlinkAcknowledgementConsumer implements EventHandler<DeviceDownlinkAcknowledged> {

    private final @NotNull TimescaleRepository repository;

    /** @param repository TimescaleDB 持久化入口 */
    public TimescaleDownlinkAcknowledgementConsumer(@NotNull TimescaleRepository repository) {
        this.repository = Objects.requireNonNull(repository, "Timescale Repository 不能为空");
    }

    @Override
    public @NotNull TreeCode code() {
        return TreeCode.of("IOT/TIMESCALE/DOWNLINK/ACKNOWLEDGED/HANDLER");
    }

    @Override
    public @NotNull EventType<DeviceDownlinkAcknowledged> eventType() {
        return IotMessageTypes.DOWNLINK_ACKNOWLEDGED;
    }

    /** 同一事件消息标识的重复投递不会产生重复记录。 */
    @Override
    @DS(IotTimescale.DATASOURCE)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @SystemExecution(IotCapabilities.SYSTEM_IDENTITY_VALUE)
    public void handleEvent(@NotNull IncomingMessage<Event<DeviceDownlinkAcknowledged>> delivery) {
        IncomingMessage<Event<DeviceDownlinkAcknowledged>> checked = Objects.requireNonNull(delivery, "ACK 事件投递不能为空");
        DeviceDownlinkAcknowledged fact = checked.message().payload();
        LinkedHashMap<String, Object> data = new LinkedHashMap<>();
        data.put("messageId", fact.messageId());
        data.put("ackCode", fact.ackCode());
        data.put("source", fact.source());
        data.put("data", fact.data());
        if (fact.sourceAcknowledgementId() != null) {
            data.put("sourceAcknowledgementId", fact.sourceAcknowledgementId());
        }
        repository.addEvent(
                checked.messageId().value(),
                new DeviceEventMessage(
                        fact.deviceId(),
                        fact.bindingGeneration(),
                        "$downlink.ack",
                        fact.acknowledgementIdentity(),
                        data,
                        fact.acknowledgedAt(),
                        true,
                        fact.receivedAt()));
    }

    /** 消息投递入口先选择历史库，再开启事务；事务提交后才能确认消息。 */
    @Override
    @DS(IotTimescale.DATASOURCE)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @SystemExecution(IotCapabilities.SYSTEM_IDENTITY_VALUE)
    public @NotNull HandlingDecision handle(@NotNull IncomingMessage<Event<DeviceDownlinkAcknowledged>> delivery)
            throws Exception {
        return EventHandler.super.handle(delivery);
    }
}
