package com.sca4d.messaging.pulsar;

import static org.assertj.core.api.Assertions.assertThat;

import com.sca4d.core.api.event.EventType;
import com.sca4d.core.api.id.Id;
import com.sca4d.core.api.isolation.AppName;
import com.sca4d.core.api.messaging.EventHandler;
import com.sca4d.core.api.messaging.MessageHandler;
import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.retry.RetryRule;
import com.sca4d.core.spring.json.Sca4djMapper;
import com.sca4d.core.spring.retry.RetryRuleCodec;
import com.sca4d.messaging.HandlerBinding;
import com.sca4d.messaging.MessageReceiver;
import com.sca4d.messaging.config.MessagingProperties;
import org.apache.pulsar.client.api.PulsarClient;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.core.ResolvableType;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** 在隔离的 Pulsar 实例验证广播、定向重试、临时投递与离线死信。 */
class PulsarTransportIntegrationTest {
    @Test
    void deliversToIndependentSubscriptionsAndRetainsDeadLetters() throws Exception {
        AppName.publish("mq-test");
        try (var broker = new GenericContainer<>("apachepulsar/pulsar:4.0.11")
                .withEnv("PULSAR_MEM", "-Xms256m -Xmx512m -XX:MaxDirectMemorySize=512m")
                .withCommand("bin/pulsar", "standalone", "--advertised-address", "localhost")
                .withExposedPorts(6650, 8080)
                .waitingFor(
                        Wait.forHttp("/admin/v2/namespaces/public/default")
                                .forPort(8080)
                                .forStatusCode(200))
                .withStartupTimeout(Duration.ofMinutes(3))) {
            broker.start();
            try (PulsarClient client = PulsarClient.builder()
                    .serviceUrl("pulsar://" + broker.getHost() + ":" + broker.getMappedPort(6650))
                    .build()) {
                var factory = new DefaultListableBeanFactory();
                var type = new EventType<>("TEST/EVENT", 1, String.class);
                for (String code : List.of("FIRST", "SECOND")) {
                    EventHandler<?> handler = Mockito.mock(EventHandler.class);
                    Mockito.when(handler.code()).thenReturn(TreeCode.of(code));
                    Mockito.doReturn(type).when(handler).eventType();
                    Mockito.when(handler.retryRule()).thenReturn(RetryRule.once());
                    factory.registerSingleton(code, handler);
                }
                var received = new LinkedBlockingQueue<String>();
                var receiver = Mockito.mock(MessageReceiver.class);
                Mockito.when(
                        receiver.receive(
                                ArgumentMatchers.any(),
                                ArgumentMatchers.any(),
                                ArgumentMatchers.anyString(),
                                ArgumentMatchers.anyBoolean(),
                                ArgumentMatchers.anyLong(),
                                ArgumentMatchers.nullable(String.class)))
                        .thenAnswer(call -> {
                            HandlerBinding binding = call.getArgument(0);
                            received.add(binding.code().format(NameFormat.SLASH));
                            return (long) call.getArgument(4) == 1L;
                        });
                var transport = new PulsarTransport(
                        client,
                        "public/default",
                        new MessagingProperties(),
                        new RetryRuleCodec(new Sca4djMapper()),
                        receiver,
                        factory.getBeanProvider(ResolvableType.forClass(EventHandler.class)),
                        factory.getBeanProvider(
                                ResolvableType.forClass(MessageHandler.class)));
                transport.start();
                try {
                    byte[] body = {1, 2, 3};
                    transport.publish(Id.of(1), type.code(), body, false)
                            .toCompletableFuture()
                            .get(20, TimeUnit.SECONDS);
                    assertThat(List.of(received.poll(15, TimeUnit.SECONDS), received.poll(15, TimeUnit.SECONDS)))
                            .containsExactlyInAnyOrder("FIRST", "SECOND");
                    transport.publishRetry(Id.of(2), Id.of(1), TreeCode.of("FIRST"), body, 2, RetryRule.once())
                            .toCompletableFuture()
                            .get(20, TimeUnit.SECONDS);
                    assertThat(received.poll(15, TimeUnit.SECONDS)).isEqualTo("FIRST");
                    try (var dlq = client.newConsumer()
                            .topic("persistent://public/default/MQ_TEST-dlq-4649525354")
                            .subscriptionName("dead-letters")
                            .subscribe()) {
                        assertThat(dlq.receive(15, TimeUnit.SECONDS).getData()).isEqualTo(body);
                    }
                    var nodes = new LinkedBlockingQueue<byte[]>();
                    try (var subscription = transport.listen("test", Duration.ofSeconds(20), nodes::add)) {
                        transport.send("test", Duration.ofSeconds(20), body);
                        assertThat(nodes.poll(15, TimeUnit.SECONDS)).isEqualTo(body);
                    }
                } finally {
                    transport.stop();
                }
            }
        }
    }
}
