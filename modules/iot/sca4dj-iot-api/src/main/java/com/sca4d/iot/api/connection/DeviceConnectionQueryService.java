package com.sca4d.iot.api.connection;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** 批量读取 Device 当前连接信息，不解释业务在线状态。 */
public interface DeviceConnectionQueryService {

    /**
     * 批量读取当前连接；返回值包含全部去重后的请求标识，没有连接时对应空列表。
     *
     * @param deviceIds 正数 Device 标识；重复值按首次出现合并
     * @return 按请求顺序保存的不可修改 Device 到连接集合映射
     */
    @CheckReturnValue
    @NotNull
    @Unmodifiable
    Map<@NotNull Long, @NotNull List<@NotNull DeviceConnection>> connections(
            @NotNull Collection<@NotNull Long> deviceIds);

    /**
     * 使用批量查询实现读取一个 Device 的当前连接。
     *
     * @param deviceId 正数 Device 标识
     * @return 当前不可修改连接集合
     */
    @CheckReturnValue
    default @NotNull @Unmodifiable List<@NotNull DeviceConnection> connections(long deviceId) {
        if (deviceId <= 0) {
            throw new IllegalArgumentException("Device 标识必须为正数");
        }
        return Objects.requireNonNull(
                connections(List.of(deviceId)).get(deviceId),
                "批量连接查询必须返回请求的 Device 标识");
    }

    /**
     * 从全局在线设备索引批量读取在线 Device，不读取连接明细，也不写 Redis。
     *
     * <p>索引由 {@link DeviceOnlinePolicy#onlineUntil} 在连接证据变化时维护，因此结果与连接明细经同一策略判断的结果一致；
     * 唯一的差别是证据被外部提前清除（例如 Redis 淘汰了连接主记录）时，索引最多多报在线到连接 TTL 为止。
     * 需要据此做决定的调用方（例如下发测试、执行操作）应继续使用 {@link #connections(Collection)} 加
     * {@link DeviceOnlinePolicy#isOnline} 的精确路径。
     *
     * @param deviceIds 正数 Device 标识
     * @return 索引中仍在线的 Device 标识；索引不可用（功能关闭或策略不支持截止时间）时为空 Optional，
     *         调用方应回退到精确路径
     */
    @CheckReturnValue
    default @NotNull Optional<@NotNull @Unmodifiable Set<@NotNull Long>> onlineDeviceIds(
            @NotNull Collection<@NotNull Long> deviceIds) {
        return Optional.empty();
    }

    /**
     * 一次读取全局在线设备索引中全部仍在线的 Device，用于周期性刷新进程内快照。
     *
     * @return 全部在线 Device 标识；索引不可用时为空 Optional
     */
    @CheckReturnValue
    default @NotNull Optional<@NotNull @Unmodifiable Set<@NotNull Long>> allOnlineDeviceIds() {
        return Optional.empty();
    }
}
