package com.sca4d.iot.api.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.sca4d.iot.api.connection.DeviceConnectionId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

/** 记录一个 Device 的当前连接上线或下线，包含因为连接记录过期被对账清理的下线。 */
@SuppressWarnings("ClassCanBeRecord")
public class DeviceConnectionChanged {

    /** 连接变化后的状态。 */
    public enum State {
        /** 已经建立可用连接。 */
        ONLINE,
        /** 当前连接已经结束。 */
        OFFLINE
    }

    private final @NotNull DeviceConnectionId connectionId;

    private final @NotNull Instant occurredAt;

    private final @NotNull State state;

    private final @Nullable String reason;

    private final long deviceId;

    /**
     * @param deviceId Device 标识
     * @param connectionId 变化的连接标识
     * @param state 变化后的状态
     * @param reason 下线原因，例如 Broker 报告的断开原因或连接记录过期；上线时可为空
     * @param occurredAt 平台确认连接变化的时间
     */
    @JsonCreator
    public DeviceConnectionChanged(
            @JsonProperty("deviceId") long deviceId,
            @JsonProperty("connectionId") @NotNull DeviceConnectionId connectionId,
            @JsonProperty("state") @NotNull State state,
            @JsonProperty("reason") @Nullable String reason,
            @JsonProperty("occurredAt") @NotNull Instant occurredAt) {
        if (deviceId <= 0) {
            throw new IllegalArgumentException("连接变化的 Device 标识必须为正数");
        }
        this.deviceId = deviceId;
        this.connectionId = Objects.requireNonNull(connectionId, "连接标识不能为空");
        this.state = Objects.requireNonNull(state, "连接状态不能为空");
        this.reason = reason == null || reason.isBlank() ? null : reason.strip();
        this.occurredAt = Objects.requireNonNull(occurredAt, "连接变化时间不能为空");
    }

    /** @return Device 标识 */
    @JsonProperty("deviceId")
    public long deviceId() {
        return deviceId;
    }

    /** @return 变化的连接标识 */
    @JsonProperty("connectionId")
    public @NotNull DeviceConnectionId connectionId() {
        return connectionId;
    }

    /** @return 变化后的状态 */
    @JsonProperty("state")
    public @NotNull State state() {
        return state;
    }

    /** @return 下线原因；上线或原因未知时为空 */
    @JsonProperty("reason")
    public @Nullable String reason() {
        return reason;
    }

    /** @return 平台确认连接变化的时间 */
    @JsonProperty("occurredAt")
    public @NotNull Instant occurredAt() {
        return occurredAt;
    }
}
