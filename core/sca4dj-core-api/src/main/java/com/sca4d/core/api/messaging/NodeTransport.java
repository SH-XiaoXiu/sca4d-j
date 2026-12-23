package com.sca4d.core.api.messaging;

import java.time.Duration;

/** 对应用实例发送允许丢失且有时限的数据，节点退出后释放订阅。 */
public interface NodeTransport {

    /** 只在目标节点接收尚未过期的消息。 */
    @FunctionalInterface
    interface Listener {
        /** 按当前节点的连接状态投递一份消息。 */
        void accept(byte[] body);
    }

    /** 注册本实例接收器，返回用于注销的句柄。 */
    AutoCloseable listen(String node, Duration ttl, Listener receiver) throws Exception;

    /** 向指定在线节点发送数据，过期后允许丢弃。 */
    void send(String node, Duration ttl, byte[] body);

    /** @return 当前部署是否支持 RabbitMQ STOMP Relay */
    default boolean supportsStompRelay() {
        return false;
    }
}
