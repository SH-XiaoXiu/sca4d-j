package com.sca4d.web.realtime.connection;

import com.sca4d.core.api.connection.ConnectionId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** 保存当前节点的实际连接句柄，并定时续租对应 Redis 共享索引。 */
@ApiStatus.Internal
public final class LocalConnectionRegistry implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(LocalConnectionRegistry.class);

    private final @NotNull RedisConnectionRegistry shared;

    private final @NotNull Clock clock;

    private final Map<ConnectionId, LocalConnection> connections = new ConcurrentHashMap<>();

    /** 创建本机连接句柄注册表，{@code clock} 用于判断连接对应的 Session 是否已经过期。 */
    public LocalConnectionRegistry(@NotNull RedisConnectionRegistry shared, @NotNull Clock clock) {
        this.shared = Objects.requireNonNull(shared, "Web Realtime 共享索引不能为空");
        this.clock = Objects.requireNonNull(clock, "Web Realtime 时钟不能为空");
    }

    /** 登记一个已完成 Redis 注册的本机连接。 */
    public void add(@NotNull LocalConnection connection) {
        LocalConnection checked = Objects.requireNonNull(connection, "本机连接不能为空");
        if (connections.putIfAbsent(checked.id(), checked) != null) {
            throw new IllegalStateException("本机 ConnectionId 重复: " + checked.id());
        }
    }

    /** 删除本机句柄并从 Redis 全部目标索引注销。 */
    public void remove(@NotNull ConnectionId connectionId) {
        connections.remove(connectionId);
        shared.unregister(connectionId);
    }

    /**
     * 把节点消息投递给当前仍存在的本机连接。单个连接投递失败时关闭该连接，不影响同一批消息中的其他连接。
     */
    public void deliver(@NotNull ConnectionId connectionId, @NotNull BrowserWrite delivery) {
        LocalConnection connection = connections.get(connectionId);
        if (connection == null) {
            return;
        }
        try {
            connection.offer(delivery);
        } catch (RuntimeException exception) {
            LOG.warn(
                    "Web Realtime 连接投递失败，连接已关闭 | connectionId={} protocol={} errorType={}",
                    connectionId,
                    connection.protocol(),
                    exception.getClass().getSimpleName());
            close(connection);
        }
    }

    /**
     * 续租全部本机连接。共享索引已经消失（连接被撤销或租约过期）或连接对应的 Session 已经过期时关闭连接；
     * 续租本身失败时保留连接并在下一轮重试，Redis 短暂不可用不会让全部连接同时掉线。
     */
    @Scheduled(initialDelayString = "${sca4dj.web-realtime.lease-renew-interval:PT30S}", fixedDelayString = "${sca4dj.web-realtime.lease-renew-interval:PT30S}")
    public void renew() {
        for (LocalConnection connection : connections.values()) {
            if (!connection.sessionExpiresAt().isAfter(clock.instant())) {
                LOG.debug(
                        "Web Realtime 连接对应的 Session 已过期，连接已关闭 | connectionId={} protocol={}",
                        connection.id(),
                        connection.protocol());
                close(connection);
                continue;
            }
            try {
                if (!shared.renew(connection.id())) {
                    LOG.debug(
                            "Web Realtime 共享索引已经删除，连接已关闭 | connectionId={} protocol={}",
                            connection.id(),
                            connection.protocol());
                    close(connection);
                }
            } catch (RuntimeException exception) {
                LOG.warn(
                        "Web Realtime 连接租约续期失败，保留连接等待下一轮 | connectionId={} protocol={} errorType={}",
                        connection.id(),
                        connection.protocol(),
                        exception.getClass().getSimpleName());
            }
        }
    }

    /** 关闭一个连接；关闭本身失败时只记录警告，不中断对其他连接的处理。 */
    private void close(@NotNull LocalConnection connection) {
        try {
            connection.close();
        } catch (RuntimeException exception) {
            LOG.warn(
                    "Web Realtime 连接关闭失败 | connectionId={} protocol={} errorType={}",
                    connection.id(),
                    connection.protocol(),
                    exception.getClass().getSimpleName());
        }
    }

    /** 关闭当前节点的全部实际连接。 */
    @Override
    public void close() {
        connections.values().forEach(LocalConnection::close);
    }
}
