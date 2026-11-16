package com.sca4d.iot.api.state;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/** 保存一次 reported 写入中一个属性的值如何变化，新增或删除的属性用空值表示缺失的一侧。 */
@SuppressWarnings("ClassCanBeRecord")
public class ReportedValueChange {

    private final @Nullable Object current;

    private final @Nullable Object previous;

    /**
     * @param previous 写入前的属性值；属性此前没有值时为空
     * @param current 写入后的属性值；属性被快照覆盖移除时为空
     */
    @JsonCreator
    public ReportedValueChange(
            @JsonProperty("previous") @Nullable Object previous,
            @JsonProperty("current") @Nullable Object current) {
        this.previous = previous;
        this.current = current;
    }

    /** @return 写入前的属性值；属性此前没有值时为空 */
    @JsonProperty("previous")
    public @Nullable Object previous() {
        return previous;
    }

    /** @return 写入后的属性值；属性被快照覆盖移除时为空 */
    @JsonProperty("current")
    public @Nullable Object current() {
        return current;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ReportedValueChange value
                && Objects.equals(previous, value.previous)
                && Objects.equals(current, value.current);
    }

    @Override
    public int hashCode() {
        return Objects.hash(previous, current);
    }

    @Override
    public @NotNull String toString() {
        return "ReportedValueChange[previous=" + previous + ", current=" + current + "]";
    }
}
