package com.sca4d.iot.connection;

import com.sca4d.iot.api.connection.DeviceConnection;
import com.sca4d.iot.api.connection.DeviceOnlinePolicy;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** 只要当前连接投影中存在一条连接信息，就把 Device 判定为在线。 */
public class ConnectionPresentDeviceOnlinePolicy implements DeviceOnlinePolicy {

    /** @return 连接集合非空时为 {@code true} */
    @Override
    public boolean isOnline(@NotNull List<DeviceConnection> connections) {
        return !Objects.requireNonNull(connections, "Device 连接集合不能为空").isEmpty();
    }

    /** 连接信息的有效期就是在线结论的有效期。 */
    @Override
    public boolean supportsOnlineUntil() {
        return true;
    }

    /** @return 有连接时为连接信息最晚失效的时刻，没有连接时为 {@link Instant#EPOCH} */
    @Override
    public @NotNull Instant onlineUntil(
            @NotNull List<DeviceConnection> connections,
            @NotNull Instant connectionsValidUntil) {
        return isOnline(connections) ? Objects.requireNonNull(connectionsValidUntil, "连接有效期不能为空") : Instant.EPOCH;
    }
}
