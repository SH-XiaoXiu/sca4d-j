package com.sca4d.iot.api.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.sca4d.core.api.utils.TextUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/** 记录一条下行消息首次接受的一次 ACK 阶段，每个 ACK 事件标识只发布一次。 */
@SuppressWarnings("ClassCanBeRecord")
public class DeviceDownlinkAcknowledged {

    private final @NotNull Instant acknowledgedAt;

    private final @NotNull Instant receivedAt;

    private final @NotNull Map<String, Object> data;

    private final @NotNull String ackCode;

    private final @NotNull String acknowledgementIdentity;

    private final @NotNull String source;

    private final @Nullable String sourceAcknowledgementId;

    private final long bindingGeneration;

    private final long deviceId;

    private final long messageId;

    /**
     * @param deviceId Device 标识
     * @param bindingGeneration 下行消息创建时的物模型绑定代数
     * @param messageId 被确认的下行消息标识
     * @param ackCode 业务 ACK 阶段编码
     * @param source ACK 来源，例如 DEVICE 或 REPORTED
     * @param sourceAcknowledgementId 来源提供的稳定 ACK 标识；没有时为空
     * @param acknowledgementIdentity 平台为该 ACK 事件计算的去重标识
     * @param data ACK 携带的业务数据
     * @param acknowledgedAt 来源确认的时间
     * @param receivedAt 平台接收时间
     */
    @JsonCreator
    @SuppressWarnings("ParameterNumber")
    public DeviceDownlinkAcknowledged(
            @JsonProperty("deviceId") long deviceId,
            @JsonProperty("bindingGeneration") long bindingGeneration,
            @JsonProperty("messageId") long messageId,
            @JsonProperty("ackCode") @NotNull String ackCode,
            @JsonProperty("source") @NotNull String source,
            @JsonProperty("sourceAcknowledgementId") @Nullable String sourceAcknowledgementId,
            @JsonProperty("acknowledgementIdentity") @NotNull String acknowledgementIdentity,
            @JsonProperty("data") @NotNull Map<String, ?> data,
            @JsonProperty("acknowledgedAt") @NotNull Instant acknowledgedAt,
            @JsonProperty("receivedAt") @NotNull Instant receivedAt) {
        if (deviceId <= 0 || bindingGeneration <= 0 || messageId <= 0) {
            throw new IllegalArgumentException("ACK 事件的 Device、绑定代数和消息标识必须为正数");
        }
        this.deviceId = deviceId;
        this.bindingGeneration = bindingGeneration;
        this.messageId = messageId;
        this.ackCode = TextUtils.requireText(ackCode, "ACK 编码");
        this.source = TextUtils.requireText(source, "ACK 来源");
        this.sourceAcknowledgementId = sourceAcknowledgementId;
        this.acknowledgementIdentity = TextUtils.requireText(acknowledgementIdentity, "ACK 去重标识");
        this.data = Map.copyOf(Objects.requireNonNull(data, "ACK 数据不能为空"));
        this.acknowledgedAt = Objects.requireNonNull(acknowledgedAt, "ACK 确认时间不能为空");
        this.receivedAt = Objects.requireNonNull(receivedAt, "ACK 接收时间不能为空");
    }

    /** @return Device 标识 */
    @JsonProperty("deviceId")
    public long deviceId() {
        return deviceId;
    }

    /** @return 下行消息创建时的物模型绑定代数 */
    @JsonProperty("bindingGeneration")
    public long bindingGeneration() {
        return bindingGeneration;
    }

    /** @return 被确认的下行消息标识 */
    @JsonProperty("messageId")
    public long messageId() {
        return messageId;
    }

    /** @return 业务 ACK 阶段编码 */
    @JsonProperty("ackCode")
    public @NotNull String ackCode() {
        return ackCode;
    }

    /** @return ACK 来源，例如 DEVICE 或 REPORTED */
    @JsonProperty("source")
    public @NotNull String source() {
        return source;
    }

    /** @return 来源提供的稳定 ACK 标识；没有时为空 */
    @JsonProperty("sourceAcknowledgementId")
    public @Nullable String sourceAcknowledgementId() {
        return sourceAcknowledgementId;
    }

    /** @return 平台为该 ACK 事件计算的去重标识 */
    @JsonProperty("acknowledgementIdentity")
    public @NotNull String acknowledgementIdentity() {
        return acknowledgementIdentity;
    }

    /** @return ACK 携带的业务数据，不可修改 */
    @JsonProperty("data")
    public @NotNull @Unmodifiable Map<String, Object> data() {
        return data;
    }

    /** @return 来源确认的时间 */
    @JsonProperty("acknowledgedAt")
    public @NotNull Instant acknowledgedAt() {
        return acknowledgedAt;
    }

    /** @return 平台接收时间 */
    @JsonProperty("receivedAt")
    public @NotNull Instant receivedAt() {
        return receivedAt;
    }
}
