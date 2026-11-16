package com.sca4d.iot.api.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.sca4d.core.api.utils.TextUtils;
import com.sca4d.iot.api.message.DeviceDownlinkKind;
import com.sca4d.iot.api.message.DeviceDownlinkStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

/**
 * 记录一条标准下行消息进入终态：已成功、失败、过期、被更新取代或被取消。
 *
 * <p>终态之后该消息不会再发送、等待 ACK 或重试，每条消息最多发布一次。
 */
@SuppressWarnings("ClassCanBeRecord")
public class DeviceDownlinkFinished {

    private final @NotNull DeviceDownlinkKind kind;

    private final @NotNull DeviceDownlinkStatus status;

    private final @NotNull Instant finishedAt;

    private final @Nullable Long desiredSequence;

    private final @Nullable Long scheduleId;

    private final @Nullable String failureCode;

    private final @NotNull String targetCode;

    private final int attemptCount;

    private final long bindingGeneration;

    private final long deviceId;

    private final long messageId;

    /**
     * @param deviceId Device 标识
     * @param bindingGeneration 消息创建时的物模型绑定代数
     * @param messageId 下行消息标识
     * @param kind 下行消息类别
     * @param targetCode 命令 code 或 desired 属性 code
     * @param status 终态，不能是未结束状态
     * @param failureCode 失败、过期时的失败码；其他终态为空
     * @param attemptCount 终态时已经执行的发送尝试次数
     * @param desiredSequence desired 消息对应的 desired 序号；其他消息为空
     * @param scheduleId 由定时规则触发时的规则标识；其他消息为空
     * @param finishedAt 进入终态的时间
     */
    @JsonCreator
    @SuppressWarnings("ParameterNumber")
    public DeviceDownlinkFinished(
            @JsonProperty("deviceId") long deviceId,
            @JsonProperty("bindingGeneration") long bindingGeneration,
            @JsonProperty("messageId") long messageId,
            @JsonProperty("kind") @NotNull DeviceDownlinkKind kind,
            @JsonProperty("targetCode") @NotNull String targetCode,
            @JsonProperty("status") @NotNull DeviceDownlinkStatus status,
            @JsonProperty("failureCode") @Nullable String failureCode,
            @JsonProperty("attemptCount") int attemptCount,
            @JsonProperty("desiredSequence") @Nullable Long desiredSequence,
            @JsonProperty("scheduleId") @Nullable Long scheduleId,
            @JsonProperty("finishedAt") @NotNull Instant finishedAt) {
        if (deviceId <= 0 || bindingGeneration <= 0 || messageId <= 0 || attemptCount < 0) {
            throw new IllegalArgumentException("下行终态的 Device、绑定代数、消息标识或尝试次数不合法");
        }
        this.status = Objects.requireNonNull(status, "下行终态不能为空");
        if (!status.terminal()) {
            throw new IllegalArgumentException("下行状态不是终态: " + status);
        }
        this.deviceId = deviceId;
        this.bindingGeneration = bindingGeneration;
        this.messageId = messageId;
        this.kind = Objects.requireNonNull(kind, "下行消息类别不能为空");
        this.targetCode = TextUtils.requireText(targetCode, "下行目标 code");
        this.failureCode = failureCode;
        this.attemptCount = attemptCount;
        this.desiredSequence = desiredSequence;
        this.scheduleId = scheduleId;
        this.finishedAt = Objects.requireNonNull(finishedAt, "下行终态时间不能为空");
    }

    /** @return Device 标识 */
    @JsonProperty("deviceId")
    public long deviceId() {
        return deviceId;
    }

    /** @return 消息创建时的物模型绑定代数 */
    @JsonProperty("bindingGeneration")
    public long bindingGeneration() {
        return bindingGeneration;
    }

    /** @return 下行消息标识 */
    @JsonProperty("messageId")
    public long messageId() {
        return messageId;
    }

    /** @return 下行消息类别 */
    @JsonProperty("kind")
    public @NotNull DeviceDownlinkKind kind() {
        return kind;
    }

    /** @return 命令 code 或 desired 属性 code */
    @JsonProperty("targetCode")
    public @NotNull String targetCode() {
        return targetCode;
    }

    /** @return 终态 */
    @JsonProperty("status")
    public @NotNull DeviceDownlinkStatus status() {
        return status;
    }

    /** @return 失败或过期时的失败码；其他终态为空 */
    @JsonProperty("failureCode")
    public @Nullable String failureCode() {
        return failureCode;
    }

    /** @return 终态时已经执行的发送尝试次数 */
    @JsonProperty("attemptCount")
    public int attemptCount() {
        return attemptCount;
    }

    /** @return desired 消息对应的 desired 序号；其他消息为空 */
    @JsonProperty("desiredSequence")
    public @Nullable Long desiredSequence() {
        return desiredSequence;
    }

    /** @return 由定时规则触发时的规则标识；其他消息为空 */
    @JsonProperty("scheduleId")
    public @Nullable Long scheduleId() {
        return scheduleId;
    }

    /** @return 进入终态的时间 */
    @JsonProperty("finishedAt")
    public @NotNull Instant finishedAt() {
        return finishedAt;
    }
}
