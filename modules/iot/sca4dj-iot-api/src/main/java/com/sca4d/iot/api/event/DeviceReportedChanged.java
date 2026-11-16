package com.sca4d.iot.api.event;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.sca4d.core.api.utils.TextUtils;
import com.sca4d.iot.api.state.ReportedValueChange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * 记录一个 Device 的 reported 字段组被接受后值发生了变化的非遥测属性。
 *
 * <p>只有被接受并且至少一个非遥测属性值发生变化的写入才会发布；遥测属性变化通过 Telemetry 样本发布，
 * 重复或较旧的报文不发布。`version` 在同一 Device 同一字段组内单调递增，消费者可以据此丢弃乱序到达的旧事件。
 */
@SuppressWarnings("ClassCanBeRecord")
public class DeviceReportedChanged {

    private final @NotNull Instant observedAt;

    private final @NotNull Instant receivedAt;

    private final @Nullable Long previousVersion;

    private final @NotNull Map<String, ReportedValueChange> changes;

    private final @NotNull Map<String, Object> values;

    private final @NotNull String groupCode;

    private final long bindingGeneration;

    private final long deviceId;

    private final long version;

    /**
     * @param deviceId Device 标识
     * @param bindingGeneration 物模型绑定代数
     * @param groupCode reported 字段组编码
     * @param version 写入后的字段组版本
     * @param previousVersion 写入前的字段组版本；平台第一次收到该字段组时为空，此时 `changes` 的旧值全部缺失
     * @param changes 值发生变化的非遥测属性，不能为空
     * @param values 写入后该字段组的完整非遥测属性值，与 `version` 对应，不能为空
     * @param observedAt 设备报告的观测时间
     * @param receivedAt 平台接收时间
     */
    @JsonCreator
    public DeviceReportedChanged(
            @JsonProperty("deviceId") long deviceId,
            @JsonProperty("bindingGeneration") long bindingGeneration,
            @JsonProperty("groupCode") @NotNull String groupCode,
            @JsonProperty("version") long version,
            @JsonProperty("previousVersion") @Nullable Long previousVersion,
            @JsonProperty("changes") @NotNull Map<String, ReportedValueChange> changes,
            @JsonProperty("values") @NotNull Map<String, Object> values,
            @JsonProperty("observedAt") @NotNull Instant observedAt,
            @JsonProperty("receivedAt") @NotNull Instant receivedAt) {
        if (deviceId <= 0 || bindingGeneration <= 0 || version <= 0) {
            throw new IllegalArgumentException("reported 变化的 Device、绑定代数和版本必须为正数");
        }
        if (previousVersion != null && (previousVersion <= 0 || previousVersion >= version)) {
            throw new IllegalArgumentException("reported 变化的旧版本必须为小于当前版本的正数");
        }
        this.deviceId = deviceId;
        this.bindingGeneration = bindingGeneration;
        this.groupCode = TextUtils.requireText(groupCode, "reported 字段组编码");
        this.version = version;
        this.previousVersion = previousVersion;
        this.changes = Map.copyOf(Objects.requireNonNull(changes, "reported 值变化不能为空"));
        this.values = Map.copyOf(Objects.requireNonNull(values, "reported 完整属性值不能为空"));
        if (this.changes.isEmpty()) {
            throw new IllegalArgumentException("reported 变化必须至少包含一个属性");
        }
        this.observedAt = Objects.requireNonNull(observedAt, "reported 观测时间不能为空");
        this.receivedAt = Objects.requireNonNull(receivedAt, "reported 接收时间不能为空");
    }

    /** @return Device 标识 */
    @JsonProperty("deviceId")
    public long deviceId() {
        return deviceId;
    }

    /** @return 物模型绑定代数 */
    @JsonProperty("bindingGeneration")
    public long bindingGeneration() {
        return bindingGeneration;
    }

    /** @return reported 字段组编码 */
    @JsonProperty("groupCode")
    public @NotNull String groupCode() {
        return groupCode;
    }

    /** @return 写入后的字段组版本，同一 Device 同一字段组内单调递增 */
    @JsonProperty("version")
    public long version() {
        return version;
    }

    /** @return 写入前的字段组版本；平台第一次收到该字段组时为空 */
    @JsonProperty("previousVersion")
    public @Nullable Long previousVersion() {
        return previousVersion;
    }

    /** @return 值发生变化的非遥测属性，按属性编码索引，不可修改 */
    @JsonProperty("changes")
    public @NotNull @Unmodifiable Map<String, ReportedValueChange> changes() {
        return changes;
    }

    /**
     * 返回写入后该字段组的完整非遥测属性值，与 {@link #version()} 对应，消费者不必再回读快照。
     * 遥测属性不在其中，原因与 {@link #changes()} 相同。
     *
     * @return 完整属性值，不可修改
     */
    @JsonProperty("values")
    public @NotNull @Unmodifiable Map<String, Object> values() {
        return values;
    }

    /** @return 设备报告的观测时间 */
    @JsonProperty("observedAt")
    public @NotNull Instant observedAt() {
        return observedAt;
    }

    /** @return 平台接收时间 */
    @JsonProperty("receivedAt")
    public @NotNull Instant receivedAt() {
        return receivedAt;
    }
}
