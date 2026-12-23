package com.sca4d.messaging.rabbit;

import com.sca4d.core.api.messaging.NodeTransport;
import com.sca4d.core.api.name.Key;
import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.TreeCode;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;

import java.time.Duration;

/** 在每个节点声明独占临时队列，通过默认交换机直接寻址。 */
public final class RabbitNodeTransport implements NodeTransport {
    private final ConnectionFactory factory;

    private final RabbitTemplate template;

    /** 节点消息使用独立模板，避免影响持久发布的确认设置。 */
    public RabbitNodeTransport(ConnectionFactory factory) {
        this.factory = factory;
        this.template = new RabbitTemplate(factory);
    }

    /** @return 应用隔离的临时队列名称 */
    private static String queue(String node) {
        return Key.of(TreeCode.of("WEB_REALTIME:NODE:QUEUE"), node).format(NameFormat.COLON);
    }

    @Override
    public AutoCloseable listen(String node, Duration ttl, Listener receiver) {
        RabbitAdmin admin = new RabbitAdmin(factory);
        admin.setRedeclareManualDeclarations(true);
        admin.afterPropertiesSet();
        admin.declareQueue(
                QueueBuilder.nonDurable(queue(node))
                        .exclusive()
                        .autoDelete()
                        .ttl(Math.toIntExact(ttl.toMillis()))
                        .build());
        SimpleMessageListenerContainer listener = new SimpleMessageListenerContainer(factory);
        listener.setQueueNames(queue(node));
        listener.setAmqpAdmin(admin);
        listener.setDefaultRequeueRejected(false);
        listener.setMessageListener(message -> receiver.accept(message.getBody()));
        listener.start();
        return listener::stop;
    }

    @Override
    public void send(String node, Duration ttl, byte[] body) {
        template.send(
                "",
                queue(node),
                MessageBuilder.withBody(body)
                        .setDeliveryMode(MessageDeliveryMode.NON_PERSISTENT)
                        .setExpiration(Long.toString(ttl.toMillis()))
                        .build());
    }

    @Override
    public boolean supportsStompRelay() {
        return true;
    }
}
