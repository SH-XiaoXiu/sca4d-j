package com.sca4d.messaging.rabbit;

import static com.sca4d.core.api.name.NameFormat.COLON;

import com.rabbitmq.client.Channel;
import com.sca4d.core.api.codec.Codec;
import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.messaging.EventHandler;
import com.sca4d.core.api.messaging.MessageHandler;
import com.sca4d.core.api.retry.RetryRule;
import com.sca4d.core.api.retry.RetryStopReason;
import com.sca4d.messaging.HandlerBinding;
import com.sca4d.messaging.MessageEnvelopeCodec;
import com.sca4d.messaging.MessageReceiver;
import com.sca4d.messaging.outbox.MessageOutboxRepository;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpIOException;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import org.springframework.context.SmartLifecycle;
import org.springframework.transaction.PlatformTransactionManager;

import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 为每个 MessageHandler 启动手动确认的竞争消费容器。 */
@ApiStatus.Internal
public class RabbitHandlerContainers implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(RabbitHandlerContainers.class);

    private final MessageReceiver receiver;

    private final @NotNull List<@NotNull SimpleMessageListenerContainer> containers;

    private volatile boolean running;

    /**
     * @param connectionFactory RabbitMQ 连接工厂
     *
     * @param topology 消息拓扑
     * @param codec 消息信封 Codec
     * @param outbox 定向重试交接入口
     * @param ids 投递记录标识生成器
     * @param transactionManager 交接事务和 Handler 执行事务使用的事务管理器
     * @param clock 下次投递时间使用的时钟
     * @param rules 由脚手架 JSON 装配提供的重试规则 Codec
     * @param eventHandlers 已安装的 EventHandler
     * @param messageHandlers 已安装的 MessageHandler
     */
    @SuppressFBWarnings(value = "EI_EXPOSE_REP2", justification = "Outbox Repository 是注入的共享协作对象，容器不拥有其内部表示")
    public RabbitHandlerContainers(
            @NotNull ConnectionFactory connectionFactory,
            @NotNull RabbitMessageTopology topology,
            @NotNull MessageEnvelopeCodec codec,
            @NotNull MessageOutboxRepository outbox,
            @NotNull IdGenerator ids,
            @NotNull PlatformTransactionManager transactionManager,
            @NotNull Clock clock,
            @NotNull Codec<RetryRule, String> rules,
            @NotNull List<? extends @NotNull EventHandler<?>> eventHandlers,
            @NotNull List<? extends @NotNull MessageHandler<?>> messageHandlers) {
        ConnectionFactory checkedFactory = Objects.requireNonNull(connectionFactory, "RabbitMQ 连接工厂不能为空");
        RabbitMessageTopology checkedTopology = Objects.requireNonNull(topology, "Messaging 拓扑不能为空");
        receiver = new MessageReceiver(codec, outbox, ids, transactionManager, clock, rules);
        List<SimpleMessageListenerContainer> result = new ArrayList<>();
        for (HandlerBinding handler : checkedTopology.descriptors(eventHandlers, messageHandlers)) {
            SimpleMessageListenerContainer container = new SimpleMessageListenerContainer(checkedFactory);
            container.setQueueNames(checkedTopology.handlerQueueName(handler.code()).format(COLON));
            container.setAcknowledgeMode(AcknowledgeMode.MANUAL);
            container.setDefaultRequeueRejected(false);
            container.setAutoStartup(false);
            container.setMessageListener((ChannelAwareMessageListener) (message, channel) -> {
                if (channel == null) {
                    throw new IllegalStateException("RabbitMQ Handler 没有可用 Channel");
                }
                handle(handler, message, channel);
            });
            result.add(container);
        }
        this.containers = List.copyOf(result);
    }

    @Override
    public void start() {
        containers.forEach(SimpleMessageListenerContainer::start);
        running = true;
    }

    @Override
    public void stop() {
        containers.forEach(SimpleMessageListenerContainer::stop);
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return 0;
    }

    private void handle(
            @NotNull HandlerBinding handler,
            @NotNull Message rabbitMessage,
            @NotNull Channel channel) {
        long deliveryTag = rabbitMessage.getMessageProperties().getDeliveryTag();
        String id = rabbitMessage.getMessageProperties().getMessageId();
        long attempt;
        try {
            attempt = attempt(rabbitMessage);
        } catch (IllegalArgumentException invalid) {
            reject(channel, deliveryTag, handler, id, 0, "INVALID_ATTEMPT");
            return;
        }
        boolean accepted;
        try {
            Object snapshot = rabbitMessage.getMessageProperties()
                    .getHeaders()
                    .get(RabbitPublisher.RETRY_RULE.format(COLON));
            accepted = receiver.receive(
                    handler,
                    rabbitMessage.getBody(),
                    id,
                    rabbitMessage.getMessageProperties().isRedelivered(),
                    attempt,
                    Objects.toString(snapshot, null));
        } catch (RuntimeException failure) {
            requeue(channel, deliveryTag, failure);
            return;
        }
        if (accepted) {
            acknowledge(channel, deliveryTag, handler, id, attempt);
        } else {
            reject(channel, deliveryTag, handler, id, attempt, "REJECTED");
        }
    }

    private void acknowledge(
            Channel channel,
            long deliveryTag,
            HandlerBinding handler,
            String messageId,
            long attempt) {
        try {
            channel.basicAck(deliveryTag, false);
        } catch (IOException exception) {
            throw new AmqpIOException(exception);
        }
        LOG.trace(
                "业务消息处理完成 | handlerCode={} messageId={} messageCode={} attempt={}",
                handler.code(),
                messageId,
                handler.messageCode(),
                attempt);
    }

    private void reject(
            Channel channel,
            long deliveryTag,
            HandlerBinding handler,
            String messageId,
            long attempt,
            String detail) {
        try {
            channel.basicReject(deliveryTag, false);
        } catch (IOException exception) {
            throw new AmqpIOException(exception);
        }
        if (RetryStopReason.ATTEMPTS_EXHAUSTED.name().equals(detail)) {
            LOG.error(
                    "业务消息重试耗尽，已送入 Handler DLQ | handlerCode={} messageId={} messageCode={} attempt={}",
                    handler.code(),
                    messageId,
                    handler.messageCode(),
                    attempt);
        } else {
            LOG.warn(
                    "业务消息已送入 Handler DLQ | handlerCode={} messageId={} messageCode={} attempt={} detail={}",
                    handler.code(),
                    messageId,
                    handler.messageCode(),
                    attempt,
                    detail);
        }
    }

    /** 交接失败时保留原 Broker 消息，不能按业务拒绝丢入 DLQ。 */
    private static void requeue(Channel channel, long deliveryTag, RuntimeException failure) {
        try {
            channel.basicNack(deliveryTag, false, true);
        } catch (IOException nackFailure) {
            failure.addSuppressed(nackFailure);
            throw failure;
        }
        LOG.warn("消息重试交接无法确认，原消息保留等待再次交付 | failureType={}", failure.getClass().getSimpleName());
    }

    private static long attempt(Message message) {
        Object value = message.getMessageProperties().getHeaders().get(RabbitPublisher.ATTEMPT.format(COLON));
        if (value == null) {
            return 1;
        }
        if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) {
            long attempt = ((Number) value).longValue();
            if (attempt > 0) {
                return attempt;
            }
        }
        throw new IllegalArgumentException("Handler 尝试序号必须为正整数");
    }
}
