package com.sca4d.web.realtime.connection;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sca4d.core.api.authentication.SessionId;
import com.sca4d.core.api.authentication.SessionInvalidationListener;
import com.sca4d.core.api.connection.ConnectionId;
import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.event.EventType;
import com.sca4d.core.api.messaging.DispatchPolicy;
import com.sca4d.core.api.messaging.DispatchReceipt;
import com.sca4d.core.api.messaging.MessageBus;
import com.sca4d.core.api.webrealtime.WebRealtimeMessage;
import com.sca4d.core.api.webrealtime.WebRealtimePublisher;
import com.sca4d.core.api.webrealtime.WebRealtimeTarget;
import com.sca4d.core.spring.transaction.TransactionCallbacks;
import com.sca4d.web.realtime.config.WebRealtimeProperties;
import com.sca4d.web.realtime.stomp.WebRealtimeProtocol;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 把应用实时事件交给固定 MessageBus，并在 Session 或权限变化时撤销依据旧授权建立的连接。
 *
 * <p>撤销先同步删除 Redis 连接索引，之后的发布查不到这些连接，投递立即停止；再向持有节点发送
 * {@code AUTHENTICATION/SESSION/CHANGED} 并关闭连接，让浏览器重新读取 Session 并重新建连。关闭通知只走节点路由，
 * 允许丢失，丢失时连接在下一次租约续期时发现索引已删除并自行关闭。
 */
public class DefaultWebRealtimePublisher implements WebRealtimePublisher, SessionInvalidationListener {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultWebRealtimePublisher.class);

    private static final EventType<ObjectNode> SESSION_CHANGED = new EventType<>(
            WebRealtimeProtocol.AUTHENTICATION_SESSION_CHANGED_EVENT,
            1,
            ObjectNode.class);

    private final @NotNull RedisConnectionRegistry registry;

    private final @NotNull WebRealtimeProperties properties;

    private final @NotNull Clock clock;

    private final @NotNull MessageBus messages;

    private final @NotNull NodeRouter nodeRouter;

    /**
     * @param messages Web Realtime 消息总线
     * @param registry Redis 连接索引，撤销时同步删除
     * @param nodeRouter 向持有连接的节点发送关闭通知
     * @param properties Web Realtime 配置
     * @param clock Session 变化事件的时间来源
     */
    public DefaultWebRealtimePublisher(
            @NotNull MessageBus messages,
            @NotNull RedisConnectionRegistry registry,
            @NotNull NodeRouter nodeRouter,
            @NotNull WebRealtimeProperties properties,
            @NotNull Clock clock) {
        this.messages = Objects.requireNonNull(messages, "MessageBus 不能为空");
        this.registry = Objects.requireNonNull(registry, "Web Realtime 共享索引不能为空");
        this.nodeRouter = Objects.requireNonNull(nodeRouter, "Web Realtime 节点路由不能为空");
        this.properties = Objects.requireNonNull(properties, "Web Realtime 配置不能为空");
        this.clock = Objects.requireNonNull(clock, "Web Realtime 时钟不能为空");
    }

    @Override
    public @NotNull DispatchReceipt publish(
            @NotNull WebRealtimeTarget target,
            @NotNull Event<?> event,
            @NotNull DispatchPolicy policy) {
        Event<?> checkedEvent = Objects.requireNonNull(event, "Web Realtime 事件不能为空");
        return messages.dispatch(
                new WebRealtimeMessage(
                        target,
                        checkedEvent,
                        false,
                        checkedEvent.occurredAt().plus(properties.getNodeMessageTtl())),
                policy);
    }

    @Override
    public void revoke(@NotNull WebRealtimeTarget target) {
        WebRealtimeTarget checked = Objects.requireNonNull(target, "Web Realtime 目标不能为空");
        TransactionCallbacks.afterCommitOrNow(() -> revokeNow(checked));
    }

    @Override
    public void invalidated(long accountId) {
        revokeNow(WebRealtimeTarget.account(accountId));
    }

    @Override
    public void terminated(@NotNull SessionId sessionId) {
        revokeNow(WebRealtimeTarget.session(sessionId));
    }

    @Override
    public void permissionsChanged(@NotNull Collection<@NotNull Long> principalIds) {
        for (Long principalId : principalIds) {
            revokeNow(WebRealtimeTarget.principal(principalId));
        }
    }

    /**
     * 立即删除目标匹配的连接索引，再通知持有节点关闭连接。
     *
     * <p>索引删除失败时只记录 ERROR，不向调用方抛出：认证和权限变化已经提交，不能因为实时连接的清理失败而回滚或报错。
     * 此时连接索引可能残留，Redis 恢复后这些连接仍会收到推送，直到租约到期。
     */
    private void revokeNow(@NotNull WebRealtimeTarget target) {
        Map<String, List<ConnectionId>> byNode;
        try {
            byNode = registry.revoke(target);
        } catch (RuntimeException exception) {
            LOG.error(
                    "Web Realtime 连接索引撤销失败，这些连接可能继续收到推送 | target={}",
                    target,
                    exception);
            return;
        }
        if (byNode.isEmpty()) {
            LOG.trace("没有需要撤销的 Web Realtime 连接 | target={}", target);
            return;
        }

        // 索引已经删除；关闭通知只让浏览器尽快重连，节点不可达时连接会在续约时自行关闭。
        BrowserWrite write = new BrowserWrite(
                new BrowserEnvelope(
                        SESSION_CHANGED.code(),
                        SESSION_CHANGED.protocolVersion(),
                        clock.instant(),
                        JsonNodeFactory.instance.objectNode()),
                true);
        int batchSize = properties.getRoutingBatchSize();
        byNode.forEach((nodeId, connections) -> {
            for (int start = 0; start < connections.size(); start += batchSize) {
                int end = Math.min(connections.size(), start + batchSize);
                try {
                    nodeRouter.send(nodeId, List.copyOf(connections.subList(start, end)), write);
                } catch (RuntimeException exception) {
                    LOG.warn(
                            "Web Realtime 关闭通知发送失败，连接将在租约续期时关闭 | target={} nodeId={}",
                            target,
                            nodeId,
                            exception);
                }
            }
        });
        LOG.info(
                "Web Realtime 连接已撤销 | target={} connectionCount={} nodeCount={}",
                target,
                byNode.values().stream().mapToInt(List::size).sum(),
                byNode.size());
    }
}
