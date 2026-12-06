package com.sca4d.iot.api.message;

import com.sca4d.core.api.event.EventType;
import com.sca4d.iot.api.event.DeviceConnectionChanged;
import com.sca4d.iot.api.event.DeviceDownlinkAcknowledged;
import com.sca4d.iot.api.event.DeviceDownlinkFinished;
import com.sca4d.iot.api.event.DeviceReportedChanged;
import com.sca4d.iot.api.event.DeviceScheduleExecuted;
import com.sca4d.iot.api.history.DeviceEventMessage;
import com.sca4d.iot.api.telemetry.TelemetryBatch;
import org.jetbrains.annotations.NotNull;

/** 声明 IoT 模块发布和消费的消息类型。 */
public class IotMessageTypes {

    /** reported 中标记为 Telemetry 的属性样本批次。 */
    public static final @NotNull EventType<TelemetryBatch> TELEMETRY_REPORTED = new EventType<>(
            "IOT/TELEMETRY/REPORTED",
            1,
            TelemetryBatch.class);

    /** 物模型或 IoT 状态机产生的离散 Device 事件。 */
    public static final @NotNull EventType<DeviceEventMessage> DEVICE_EVENT_OCCURRED = new EventType<>(
            "IOT/DEVICE/EVENT/OCCURRED",
            1,
            DeviceEventMessage.class);

    /** 一条标准下行消息首次接受了一次 ACK 阶段。 */
    public static final @NotNull EventType<DeviceDownlinkAcknowledged> DOWNLINK_ACKNOWLEDGED = new EventType<>(
            "IOT/DOWNLINK/ACKNOWLEDGED",
            1,
            DeviceDownlinkAcknowledged.class);

    /** 一条定时规则在计划时间产生了执行结果。 */
    public static final @NotNull EventType<DeviceScheduleExecuted> SCHEDULE_EXECUTED = new EventType<>(
            "IOT/SCHEDULE/EXECUTED",
            1,
            DeviceScheduleExecuted.class);

    /** 一条标准下行消息进入终态：成功、失败、过期、被取代或被取消。 */
    public static final @NotNull EventType<DeviceDownlinkFinished> DOWNLINK_FINISHED = new EventType<>(
            "IOT/DOWNLINK/FINISHED",
            1,
            DeviceDownlinkFinished.class);

    /** reported 字段组被接受且至少一个非遥测属性的值发生变化。 */
    public static final @NotNull EventType<DeviceReportedChanged> REPORTED_CHANGED = new EventType<>(
            "IOT/REPORTED/CHANGED",
            1,
            DeviceReportedChanged.class);

    /** Device 的当前连接上线或下线。 */
    public static final @NotNull EventType<DeviceConnectionChanged> CONNECTION_CHANGED = new EventType<>(
            "IOT/CONNECTION/CHANGED",
            1,
            DeviceConnectionChanged.class);

    /** 禁止实例化只声明稳定消息类型的类。 */
    private IotMessageTypes() {
    }
}
