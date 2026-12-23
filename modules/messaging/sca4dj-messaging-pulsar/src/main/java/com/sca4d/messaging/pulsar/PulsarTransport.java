package com.sca4d.messaging.pulsar;

import com.sca4d.core.api.id.Id;
import com.sca4d.core.api.isolation.AppName;
import com.sca4d.core.api.messaging.EventHandler;
import com.sca4d.core.api.messaging.MessageHandler;
import com.sca4d.core.api.messaging.NodeTransport;
import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.retry.RetryRule;
import com.sca4d.core.spring.retry.RetryRuleCodec;
import com.sca4d.messaging.HandlerBinding;
import com.sca4d.messaging.MessagePublisher;
import com.sca4d.messaging.MessageReceiver;
import com.sca4d.messaging.config.MessagingProperties;
import org.apache.pulsar.client.api.Consumer;
import org.apache.pulsar.client.api.Message;
import org.apache.pulsar.client.api.Producer;
import org.apache.pulsar.client.api.PulsarClient;
import org.apache.pulsar.client.api.PulsarClientException;
import org.apache.pulsar.client.api.SubscriptionInitialPosition;
import org.apache.pulsar.client.api.SubscriptionMode;
import org.apache.pulsar.client.api.SubscriptionType;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.SmartLifecycle;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** 每个处理者共享独立的持久订阅。定向重试和死信使用处理者专属主题。 */
public final class PulsarTransport
        implements
            MessagePublisher,
            SmartLifecycle,
            NodeTransport {
    private static final Logger LOG = LoggerFactory.getLogger(PulsarTransport.class);

    private final PulsarClient client;

    private final ObjectProvider<EventHandler<?>> events;

    private final ObjectProvider<MessageHandler<?>> handlers;

    private final MessagingProperties properties;

    private final MessageReceiver receiver;

    private final RetryRuleCodec rules;

    private final String prefix;

    private final Map<String, Producer<byte[]>> producers = new ConcurrentHashMap<>();

    private final List<Consumer<byte[]>> consumers = new ArrayList<>();

    private final Map<TreeCode, Consumer<byte[]>> routes = new ConcurrentHashMap<>();

    private volatile boolean running;

    PulsarTransport(
            PulsarClient client,
            String namespace,
            MessagingProperties properties,
            RetryRuleCodec rules,
            MessageReceiver receiver,
            ObjectProvider<EventHandler<?>> events,
            ObjectProvider<MessageHandler<?>> handlers) {
        this.client = client;
        this.prefix = "persistent://" + namespace + "/" + AppName.current().format(NameFormat.COLON) + "-";
        this.properties = properties;
        this.rules = rules;
        this.receiver = receiver;
        this.events = events;
        this.handlers = handlers;
    }

    /** 使用十六进制编码保留层级分隔符，避免主题名冲突。 */
    private static String name(@NotNull TreeCode code) {
        return HexFormat.of()
                .formatHex(code.format(NameFormat.SLASH).getBytes(StandardCharsets.UTF_8));
    }

    /** 同一主题共享批量发布器，发送队列已满时向调用者报告失败。 */
    private Producer<byte[]> producer(String topic) {
        return producers.computeIfAbsent(topic, key -> {
            try {
                return client.newProducer()
                        .topic(key.startsWith("node-") ? nodeTopic(key) : prefix + key)
                        .enableBatching(true)
                        .maxPendingMessages(256)
                        .blockIfQueueFull(false)
                        .sendTimeout(
                                Math.toIntExact(properties.getConfirmTimeout().toMillis()),
                                TimeUnit.MILLISECONDS)
                        .create();
            } catch (PulsarClientException failure) {
                throw new IllegalStateException("Pulsar 发布器创建失败", failure);
            }
        });
    }

    @Override
    public @NotNull CompletionStage<Void> publish(
            @NotNull Id id,
            @NotNull TreeCode code,
            byte @NotNull [] envelope,
            boolean requireRoute) {
        Consumer<byte[]> route = routes.get(code);
        if (requireRoute && (route == null || !route.isConnected())) {
            throw new IllegalStateException("Pulsar 消息订阅尚未就绪 " + code);
        }
        return producer("message-" + name(code)).newMessage()
                .property("id", id.toString())
                .value(envelope)
                .sendAsync()
                .thenAccept(ignored -> {
                });
    }

    @Override
    public @NotNull CompletionStage<Void> publishRetry(
            @NotNull Id outboxId,
            @NotNull Id id,
            @NotNull TreeCode handlerCode,
            byte @NotNull [] envelope,
            long attempt,
            @NotNull RetryRule rule) {
        return producer("retry-" + name(handlerCode)).newMessage()
                .property("id", id.toString())
                .property("attempt", Long.toString(attempt))
                .property("rule", rules.encode(rule))
                .value(envelope)
                .sendAsync()
                .thenAccept(ignored -> {
                });
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        List<HandlerBinding> bindings = new ArrayList<>();
        events.orderedStream().map(HandlerBinding::event).forEach(bindings::add);
        handlers.orderedStream().map(HandlerBinding::message).forEach(bindings::add);
        try {
            for (HandlerBinding binding : bindings) {
                String subscription = name(binding.code());

                // 预建持久游标，使无人在线检查时的死信也能保留。
                try (Consumer<byte[]> deadLetters = client.newConsumer()
                        .topic(prefix + "dlq-" + subscription)
                        .subscriptionName("dead-letters")
                        .subscriptionType(SubscriptionType.Shared)
                        .subscriptionInitialPosition(SubscriptionInitialPosition.Earliest)
                        .receiverQueueSize(1)
                        .subscribe()) {
                    LOG.trace("Pulsar 死信订阅已就绪 | topic={}", deadLetters.getTopic());
                }
                for (String topic : List.of("retry-" + subscription, "message-" + name(binding.messageCode()))) {
                    Consumer<byte[]> consumer = client.newConsumer()
                            .topic(prefix + topic)
                            .subscriptionName(subscription)
                            .subscriptionType(SubscriptionType.Shared)
                            .subscriptionInitialPosition(SubscriptionInitialPosition.Latest)
                            .receiverQueueSize(100)
                            .messageListener((source, message) -> receive(binding, source, message))
                            .subscribe();
                    consumers.add(consumer);
                    if (topic.startsWith("message-")) {
                        routes.put(binding.messageCode(), consumer);
                    }
                }
            }
            running = true;
            LOG.info("Pulsar 业务订阅已启动 | handlers={}", bindings.size());
        } catch (PulsarClientException | RuntimeException failure) {
            stop();
            throw new IllegalStateException("Pulsar 订阅启动失败", failure);
        }
    }

    /** 仅在业务提交、重试登记或死信保存完成后确认原始投递。 */
    private void receive(HandlerBinding binding, Consumer<byte[]> source, Message<byte[]> message) {
        try {
            long attempt;
            try {
                attempt = Long.parseLong(message.getProperties().getOrDefault("attempt", "1"));
            } catch (NumberFormatException invalid) {
                attempt = 0;
            }
            if (!receiver.receive(
                    binding,
                    message.getData(),
                    message.getProperty("id"),
                    message.getRedeliveryCount() > 0,
                    attempt,
                    message.getProperty("rule"))) {
                producer("dlq-" + name(binding.code())).newMessage()
                        .properties(message.getProperties())
                        .value(message.getData())
                        .send();
            }
            source.acknowledge(message);
        } catch (RuntimeException | PulsarClientException failure) {
            LOG.warn(
                    "Pulsar 消费交接失败，等待重新投递 | handler={} messageId={}",
                    binding.code(),
                    message.getMessageId(),
                    failure);
            source.negativeAcknowledge(message);
        }
    }

    @Override
    public void stop() {
        running = false;
        routes.clear();
        consumers.forEach(consumer -> consumer.closeAsync().join());
        consumers.clear();
        producers.values().forEach(producer -> producer.closeAsync().join());
        producers.clear();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** @return 随机节点标识对应的非持久主题 */
    private String nodeTopic(String key) {
        return prefix.replace("persistent://", "non-persistent://") + key;
    }

    @Override
    public AutoCloseable listen(String node, Duration ttl, Listener receiver)
            throws PulsarClientException {
        Consumer<byte[]> subscription = client.newConsumer()
                .topic(nodeTopic("node-" + node))
                .subscriptionName(node)
                .subscriptionMode(SubscriptionMode.NonDurable)
                .messageListener((source, message) -> {
                    try {
                        if (Long.parseLong(message.getProperty("expires")) > System.currentTimeMillis()) {
                            receiver.accept(message.getData());
                        }
                    } finally {
                        source.acknowledgeAsync(message);
                    }
                })
                .subscribe();
        return subscription::close;
    }

    @Override
    public void send(String node, Duration ttl, byte[] body) {
        producer("node-" + node).newMessage()
                .property("expires", Long.toString(System.currentTimeMillis() + ttl.toMillis()))
                .value(body)
                .sendAsync()
                .whenComplete((id, failure) -> {
                    if (failure != null) {
                        LOG.warn("节点消息发送失败 | node={}", node, failure);
                    }
                });
    }
}
