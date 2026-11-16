package com.sca4d.iot.api.state;

import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.Objects;

/** 返回 reported 更新是否改变 latest 投影、更新后的版本，以及被接受时各属性的值变化。 */
public class ReportedStateWriteResult {

    /** reported 顺序和内容比较结果。 */
    public enum Outcome {
        /** 新报文已经更新当前投影。 */
        ACCEPTED,
        /** 新报文与当前投影使用相同顺序和内容。 */
        DUPLICATE,
        /** 新报文顺序早于当前投影。 */
        OLDER
    }

    private final @NotNull Map<String, ReportedValueChange> changes;

    private final @NotNull Map<String, Object> values;

    private final @NotNull Outcome outcome;

    private final long previousVersion;

    private final long version;

    /** 创建没有值变化的写入结果，用于重复或较旧的报文。 */
    public ReportedStateWriteResult(@NotNull Outcome outcome, long version) {
        this(outcome, version, 0, Map.of(), Map.of());
    }

    /**
     * 创建被接受报文的写入结果。
     *
     * @param outcome 顺序和内容比较结果
     * @param version 写入后的 latest version
     * @param previousVersion 写入前的 latest version；字段组此前不存在时为 0
     * @param changes 值与写入前不同的属性；字段组此前不存在时包含全部写入的属性
     * @param values 写入后该字段组的完整属性值，包含遥测属性
     */
    public ReportedStateWriteResult(
            @NotNull Outcome outcome,
            long version,
            long previousVersion,
            @NotNull Map<String, ReportedValueChange> changes,
            @NotNull Map<String, Object> values) {
        if (version <= 0) {
            throw new IllegalArgumentException("reported version 必须为正数");
        }
        if (previousVersion < 0 || previousVersion >= version) {
            throw new IllegalArgumentException("reported 旧 version 必须小于当前 version");
        }
        this.outcome = Objects.requireNonNull(outcome, "reported outcome 不能为空");
        this.version = version;
        this.previousVersion = previousVersion;
        this.changes = Map.copyOf(Objects.requireNonNull(changes, "reported 值变化不能为空"));
        this.values = Map.copyOf(Objects.requireNonNull(values, "reported 完整值不能为空"));
    }

    /** @return 接受、重复或较旧 */
    public @NotNull Outcome outcome() {
        return outcome;
    }

    /** @return 当前 latest version */
    public long version() {
        return version;
    }

    /** @return 写入前的 latest version；字段组此前不存在、报文重复或较旧时为 0 */
    public long previousVersion() {
        return previousVersion;
    }

    /** @return 值与写入前不同的属性；只有被接受的报文才可能非空，不可修改 */
    public @NotNull Map<String, ReportedValueChange> changes() {
        return changes;
    }

    /** @return 写入后该字段组的完整属性值，包含遥测属性；只有被接受的报文才非空，不可修改 */
    public @NotNull Map<String, Object> values() {
        return values;
    }
}
