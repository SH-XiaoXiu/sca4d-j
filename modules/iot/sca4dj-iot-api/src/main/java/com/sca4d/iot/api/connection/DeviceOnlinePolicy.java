package com.sca4d.iot.api.connection;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.List;

/**
 * 根据具体应用已经选择的当前连接信息判断 Device 是否在线。
 *
 * <p>{@link #isOnline(List)} 是读取时的精确判断。策略还可以通过 {@link #supportsOnlineUntil()} 声明自己的结论
 * 能表达为“在线到某个时刻”，这样连接登记、续期、断开和对账等证据变化时，IoT 模块可以把
 * {@link #onlineUntil(List, Instant)} 的结果维护进全局在线设备索引，批量读取方只读索引而不再逐 Device 判断。
 * 结论无法表达为截止时间的策略保持默认值即可，调用方此时继续使用 {@link #isOnline(List)} 的精确路径。
 */
public interface DeviceOnlinePolicy {

    /**
     * @param connections 当前仍有效的连接信息
     * @return 当前证据是否满足在线条件
     */
    @CheckReturnValue
    boolean isOnline(@NotNull List<DeviceConnection> connections);

    /**
     * @return 策略的在线结论是否可以表达为截止时间；为 {@code false} 时不会维护在线设备索引，
     *         调用方必须使用 {@link #isOnline(List)}
     */
    @CheckReturnValue
    default boolean supportsOnlineUntil() {
        return false;
    }

    /**
     * 返回当前证据下在线结论有效到的时刻；只有 {@link #supportsOnlineUntil()} 为 {@code true} 时才会被调用。
     *
     * <p>返回值必须与 {@link #isOnline(List)} 一致：不在线时返回不晚于当前时刻的值（例如 {@link Instant#EPOCH}），
     * 在线时返回仍然在线的最晚时刻，且不得晚于连接证据本身失效的时刻。
     *
     * @param connections 当前仍有效的连接信息
     * @param connectionsValidUntil 这些连接信息中最晚失效的时刻，没有连接时为 {@link Instant#EPOCH}
     * @return 在线结论有效到的时刻
     * @throws UnsupportedOperationException 策略不支持截止时间时抛出
     */
    @CheckReturnValue
    default @NotNull Instant onlineUntil(
            @NotNull List<DeviceConnection> connections,
            @NotNull Instant connectionsValidUntil) {
        throw new UnsupportedOperationException("当前在线策略的结论不能表达为截止时间");
    }
}
