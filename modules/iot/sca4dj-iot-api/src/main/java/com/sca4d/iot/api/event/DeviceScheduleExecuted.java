package com.sca4d.iot.api.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.sca4d.iot.api.schedule.DeviceScheduleExecutionStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

/** 记录一条定时规则在计划时间的一次执行结果，同一规则同一计划时间只发布一次。 */
@SuppressWarnings("ClassCanBeRecord")
public class DeviceScheduleExecuted {

    private final @NotNull DeviceScheduleExecutionStatus status;

    private final @NotNull Instant plannedAt;

    private final @NotNull Instant triggeredAt;

    private final @Nullable Long messageId;

    private final @Nullable String failureCode;

    private final long bindingGeneration;

    private final long deviceId;

    private final long scheduleId;

    /**
     * @param deviceId Device 标识
     * @param bindingGeneration 执行时的物模型绑定代数
     * @param scheduleId 定时规则标识
     * @param plannedAt 规则计算出的计划时间
     * @param triggeredAt 平台实际触发时间
     * @param status 执行结果
     * @param messageId 已生成的下行消息标识；没有生成时为空
     * @param failureCode 过期或生成失败的原因；成功时为空
     */
    @JsonCreator
    @SuppressWarnings("ParameterNumber")
    public DeviceScheduleExecuted(
            @JsonProperty("deviceId") long deviceId,
            @JsonProperty("bindingGeneration") long bindingGeneration,
            @JsonProperty("scheduleId") long scheduleId,
            @JsonProperty("plannedAt") @NotNull Instant plannedAt,
            @JsonProperty("triggeredAt") @NotNull Instant triggeredAt,
            @JsonProperty("status") @NotNull DeviceScheduleExecutionStatus status,
            @JsonProperty("messageId") @Nullable Long messageId,
            @JsonProperty("failureCode") @Nullable String failureCode) {
        if (deviceId <= 0 || bindingGeneration <= 0 || scheduleId <= 0 || (messageId != null && messageId <= 0)) {
            throw new IllegalArgumentException("定时执行事件的标识不合法");
        }
        this.deviceId = deviceId;
        this.bindingGeneration = bindingGeneration;
        this.scheduleId = scheduleId;
        this.plannedAt = Objects.requireNonNull(plannedAt, "定时计划时间不能为空");
        this.triggeredAt = Objects.requireNonNull(triggeredAt, "定时触发时间不能为空");
        this.status = Objects.requireNonNull(status, "定时执行状态不能为空");
        this.messageId = messageId;
        this.failureCode = failureCode;
    }

    /** @return Device 标识 */
    @JsonProperty("deviceId")
    public long deviceId() {
        return deviceId;
    }

    /** @return 执行时的物模型绑定代数 */
    @JsonProperty("bindingGeneration")
    public long bindingGeneration() {
        return bindingGeneration;
    }

    /** @return 定时规则标识 */
    @JsonProperty("scheduleId")
    public long scheduleId() {
        return scheduleId;
    }

    /** @return 规则计算出的计划时间 */
    @JsonProperty("plannedAt")
    public @NotNull Instant plannedAt() {
        return plannedAt;
    }

    /** @return 平台实际触发时间 */
    @JsonProperty("triggeredAt")
    public @NotNull Instant triggeredAt() {
        return triggeredAt;
    }

    /** @return 执行结果 */
    @JsonProperty("status")
    public @NotNull DeviceScheduleExecutionStatus status() {
        return status;
    }

    /** @return 已生成的下行消息标识；没有生成时为空 */
    @JsonProperty("messageId")
    public @Nullable Long messageId() {
        return messageId;
    }

    /** @return 过期或生成失败的原因；成功时为空 */
    @JsonProperty("failureCode")
    public @Nullable String failureCode() {
        return failureCode;
    }
}
