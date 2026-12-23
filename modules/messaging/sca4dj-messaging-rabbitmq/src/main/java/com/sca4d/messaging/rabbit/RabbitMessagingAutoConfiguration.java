package com.sca4d.messaging.rabbit;

import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.messaging.EventHandler;
import com.sca4d.core.api.messaging.MessageHandler;
import com.sca4d.core.spring.retry.RetryRuleCodec;
import com.sca4d.messaging.MessageEnvelopeCodec;
import com.sca4d.messaging.config.MessagingProperties;
import com.sca4d.messaging.outbox.MessageOutboxRepository;
import org.jetbrains.annotations.NotNull;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.util.List;

/** 声明应用隔离的 RabbitMQ 队列、发布确认与手动消费容器。 */
@AutoConfiguration(after = RabbitAutoConfiguration.class)
public class RabbitMessagingAutoConfiguration {
    /** @return 确定当前应用 RabbitMQ exchange 和 Consumer 队列名称的拓扑 */
    @Bean
    RabbitMessageTopology messagingTopology() {
        return new RabbitMessageTopology();
    }

    /** @return 业务 exchange、Consumer 队列和各自 DLQ 的持久声明 */
    @Bean
    Declarables messagingDeclarables(
            @NotNull RabbitMessageTopology topology,
            @NotNull List<@NotNull EventHandler<?>> eventHandlers,
            @NotNull List<@NotNull MessageHandler<?>> messageHandlers) {
        return topology.declarables(eventHandlers, messageHandlers);
    }

    /**
     * 创建强制 mandatory return 和 correlated confirm 的 RabbitMQ 发布操作。
     *
     * @throws IllegalStateException ConnectionFactory 不是 Spring Boot 默认缓存实现时抛出
     */
    @Bean
    RabbitPublisher rabbitMessageSender(
            @NotNull ConnectionFactory connectionFactory,
            @NotNull RabbitMessageTopology topology,
            @NotNull MessagingProperties properties,
            @NotNull RetryRuleCodec retryRules) {
        if (!(connectionFactory instanceof CachingConnectionFactory caching)) {
            throw new IllegalStateException("Messaging 要求使用 CachingConnectionFactory 支持发布确认");
        }
        caching.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        caching.setPublisherReturns(true);
        RabbitTemplate rabbitTemplate = new RabbitTemplate(connectionFactory);
        return new RabbitPublisher(rabbitTemplate, topology, properties, retryRules);
    }

    /** @return 每个 EventHandler 和 MessageHandler 对应的竞争消费容器 */
    @Bean
    RabbitHandlerContainers messagingRabbitHandlerContainers(
            @NotNull ConnectionFactory connectionFactory,
            @NotNull RabbitMessageTopology topology,
            @NotNull MessageEnvelopeCodec codec,
            @NotNull MessageOutboxRepository outbox,
            @NotNull IdGenerator ids,
            @NotNull PlatformTransactionManager transactionManager,
            @NotNull Clock clock,
            @NotNull RetryRuleCodec retryRules,
            @NotNull List<@NotNull EventHandler<?>> eventHandlers,
            @NotNull List<@NotNull MessageHandler<?>> messageHandlers) {
        return new RabbitHandlerContainers(
                connectionFactory,
                topology,
                codec,
                outbox,
                ids,
                transactionManager,
                clock,
                retryRules,
                eventHandlers,
                messageHandlers);
    }

    /** 为在线节点提供独占的短期队列。 */
    @Bean
    RabbitNodeTransport rabbitNodeTransport(ConnectionFactory factory) {
        return new RabbitNodeTransport(factory);
    }
}
