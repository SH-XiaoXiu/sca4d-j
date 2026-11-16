package com.sca4d.web.realtime.connection;

import com.sca4d.core.api.connection.ConnectionId;
import com.sca4d.core.api.connection.ConnectionProtocol;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;

/** 表示当前 JVM 无法迁移的一个 SSE 或 WebSocket 句柄。 */
@ApiStatus.Internal
public interface LocalConnection {

    /** @return 部署范围内唯一的连接标识 */
    @NotNull
    ConnectionId id();

    /** @return 连接使用的协议编码，用于日志区分 SSE 和 STOMP */
    @NotNull
    ConnectionProtocol protocol();

    /** @return 建立连接时 Session 的过期时间；到期后续约循环关闭连接 */
    @NotNull
    Instant sessionExpiresAt();

    /** 把一次投递加入有界写出缓冲；缓冲已满时实现关闭连接。 */
    void offer(@NotNull BrowserWrite delivery);

    /** 关闭连接句柄并删除共享索引。 */
    void close();
}
