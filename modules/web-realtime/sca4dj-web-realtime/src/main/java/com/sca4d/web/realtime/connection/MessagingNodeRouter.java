package com.sca4d.web.realtime.connection;

import com.sca4d.core.api.connection.ConnectionId;
import com.sca4d.core.api.messaging.NodeTransport;
import com.sca4d.web.realtime.config.WebRealtimeProperties;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** 通过当前节点的临时 消息通道收发允许丢失的 Web Realtime 投递。 */
@ApiStatus.Internal
public final class MessagingNodeRouter implements NodeRouter, SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(MessagingNodeRouter.class);

    private final @NotNull String nodeId = UUID.randomUUID().toString();

    private final NodeTransport transport;

    private AutoCloseable subscription;

    private final @NotNull LocalConnectionRegistry localConnections;

    private final @NotNull WebRealtimeProperties properties;

    private final @NotNull NodeMessageCodec codec;

    /** 每个实例注册独立的短期节点接收器。 */
    public MessagingNodeRouter(
            NodeTransport transport,
            @NotNull NodeMessageCodec codec,
            @NotNull LocalConnectionRegistry localConnections,
            @NotNull WebRealtimeProperties properties) {
        this.transport = transport;
        this.codec = codec;
        this.localConnections = localConnections;
        this.properties = properties;
    }

    @Override
    public String nodeId() {
        return nodeId;
    }

    @Override
    public void send(
            @NotNull String destinationNodeId,
            @NotNull List<@NotNull ConnectionId> connectionIds,
            @NotNull BrowserWrite delivery) {
        String destination = Objects.requireNonNull(destinationNodeId, "目标节点标识不能为空");
        List<ConnectionId> connections = List.copyOf(
                Objects.requireNonNull(connectionIds, "目标连接不能为空"));
        BrowserWrite checkedDelivery = Objects.requireNonNull(delivery, "连接投递不能为空");
        if (nodeId.equals(destination)) {
            connections.forEach(connectionId -> localConnections.deliver(connectionId, checkedDelivery));
            return;
        }
        byte[] body = codec.encode(connections, checkedDelivery);
        transport.send(destination, properties.getNodeMessageTtl(), body);
    }

    @Override
    public void start() {
        if (subscription == null) {
            try {
                subscription = transport.listen(nodeId, properties.getNodeMessageTtl(), this::receive);
            } catch (Exception failure) {
                throw new IllegalStateException("节点接收器启动失败", failure);
            }
        }
    }

    @Override
    public void stop() {
        if (subscription != null) {
            try {
                subscription.close();
            } catch (Exception failure) {
                throw new IllegalStateException("节点接收器关闭失败", failure);
            } finally {
                subscription = null;
            }
        }
    }

    @Override
    public boolean isRunning() {
        return subscription != null;
    }

    /** 按连接标识投递本机消息，丢弃损坏的节点信封。 */
    private void receive(byte @NotNull [] body) {
        try {
            NodeMessageCodec.NodeDelivery decoded = codec.decode(body);
            decoded.connections().forEach(id -> localConnections.deliver(id, decoded.delivery()));
        } catch (IllegalArgumentException exception) {
            LOG.warn("Web Realtime 节点消息格式无效，已丢弃 | error={}", exception.getMessage());
        }
    }
}
