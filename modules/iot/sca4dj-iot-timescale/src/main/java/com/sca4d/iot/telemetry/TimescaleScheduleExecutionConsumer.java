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
import com.sca4d.iot.api.event.DeviceScheduleExecuted;
import com.sca4d.iot.api.history.DeviceEventMessage;
import com.sca4d.iot.api.message.IotMessageTypes;
import com.sca4d.iot.config.IotTimescale;
import com.sca4d.iot.timescale.persistence.TimescaleRepository;
import org.jetbrains.annotations.NotNull;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Objects;

/** 消费定时执行事件，并以 `$schedule.execution` 事件的存储格式幂等写入 TimescaleDB。 */
public class TimescaleScheduleExecutionConsumer implements EventHandler<DeviceScheduleExecuted> {

    private final @NotNull TimescaleRepository repository;

    /** @param repository TimescaleDB 持久化入口 */
    public TimescaleScheduleExecutionConsumer(@NotNull TimescaleRepository repository) {
        this.repository = Objects.requireNonNull(repository, "Timescale Repository 不能为空");
    }

    @Override
    public @NotNull TreeCode code() {
        return TreeCode.of("IOT/TIMESCALE/SCHEDULE/EXECUTED/HANDLER");
    }

    @Override
    public @NotNull EventType<DeviceScheduleExecuted> eventType() {
        return IotMessageTypes.SCHEDULE_EXECUTED;
    }

    /** 同一事件消息标识的重复投递不会产生重复记录。 */
    @Override
    @DS(IotTimescale.DATASOURCE)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @SystemExecution(IotCapabilities.SYSTEM_IDENTITY_VALUE)
    public void handleEvent(@NotNull IncomingMessage<Event<DeviceScheduleExecuted>> delivery) {
        IncomingMessage<Event<DeviceScheduleExecuted>> checked = Objects.requireNonNull(delivery, "定时执行事件投递不能为空");
        DeviceScheduleExecuted fact = checked.message().payload();
        LinkedHashMap<String, Object> data = new LinkedHashMap<>();
        data.put("scheduleId", fact.scheduleId());
        data.put("plannedAt", fact.plannedAt().toString());
        data.put("triggeredAt", fact.triggeredAt().toString());
        data.put("status", fact.status().name());
        if (fact.messageId() != null) {
            data.put("messageId", fact.messageId());
        }
        if (fact.failureCode() != null) {
            data.put("failureCode", fact.failureCode());
        }
        repository.addEvent(
                checked.messageId().value(),
                new DeviceEventMessage(
                        fact.deviceId(),
                        fact.bindingGeneration(),
                        "$schedule.execution",
                        fact.scheduleId() + ":" + fact.plannedAt(),
                        data,
                        fact.plannedAt(),
                        true,
                        fact.triggeredAt()));
    }

    /** 消息投递入口先选择历史库，再开启事务；事务提交后才能确认消息。 */
    @Override
    @DS(IotTimescale.DATASOURCE)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @SystemExecution(IotCapabilities.SYSTEM_IDENTITY_VALUE)
    public @NotNull HandlingDecision handle(@NotNull IncomingMessage<Event<DeviceScheduleExecuted>> delivery)
            throws Exception {
        return EventHandler.super.handle(delivery);
    }
}
