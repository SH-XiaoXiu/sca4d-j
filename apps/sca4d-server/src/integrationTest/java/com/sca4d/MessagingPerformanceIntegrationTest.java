package com.sca4d;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.sca4d.app.server.Sca4dApplication;
import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.event.EventType;
import com.sca4d.core.api.id.Id;
import com.sca4d.core.api.messaging.DispatchPolicy;
import com.sca4d.core.api.messaging.EventHandler;
import com.sca4d.core.api.messaging.IncomingMessage;
import com.sca4d.core.api.messaging.MessageBus;
import com.sca4d.core.api.name.code.TreeCode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;

/** 比较两种 Broker 在单个独立订阅下的确认耗时和业务消息到达延迟。 */
@Testcontainers
@EnabledIfEnvironmentVariable(named = "SCA4DJ_MQ_BENCHMARK", matches = "true")
@SpringBootTest(properties = {"sca4dj.iam.bootstrap.enabled=false",
        "sca4dj.auth.password.bootstrap.enabled=false"}, classes = {Sca4dApplication.class,
                MessagingPerformanceIntegrationTest.Probe.class}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MessagingPerformanceIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @Container
    static final GenericContainer<?> MQ = MessagingTestBroker.create();

    /** 使用容器随机端口，所有轮次共享同一个应用实例。 */
    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        MessagingTestBroker.register(MQ, registry);
    }

    /** 保存首次进入 Handler 的单调时钟读数，供发送者核对身份与延迟。 */
    static final class Probe implements EventHandler<String> {
        private static final EventType<String> TYPE = new EventType<>("BENCH/EVENT", 1, String.class);

        private final ConcurrentHashMap<Id, Long> arrivals = new ConcurrentHashMap<>();

        @Override
        public @NotNull TreeCode code() {
            return TreeCode.of("BENCH/RECEIVER");
        }

        @Override
        public @NotNull EventType<String> eventType() {
            return TYPE;
        }

        @Override
        public void handleEvent(@NotNull IncomingMessage<Event<String>> incoming) {
            arrivals.putIfAbsent(incoming.messageId(), System.nanoTime());
        }
    }

    /** 每种策略预热一轮、测量三轮，按消息 ID 验证所有投递。 */
    @Test
    void compareDelivery(@Autowired MessageBus bus, @Autowired Probe probe, @Autowired TransactionTemplate tx) {
        for (boolean reliable : new boolean[] {false, true}) {
            for (int round = 0; round < 4; round++) {
                var sent = new HashMap<Id, Long>();
                String payload = "a".repeat(1024);
                var policy = reliable ? DispatchPolicy.outbox() : DispatchPolicy.immediate();
                long start = System.nanoTime();
                Runnable publish = () -> {
                    for (int index = 0; index < 500; index++) {
                        long before = System.nanoTime();
                        var receipt = bus.publish(new Event<>(Probe.TYPE, null, Instant.now(), payload), policy);
                        sent.put(receipt.messageId(), before);
                    }
                };
                if (reliable) {
                    tx.executeWithoutResult(status -> publish.run());
                } else {
                    publish.run();
                }
                long returned = System.nanoTime();
                assertThat(sent).hasSize(500);
                await().atMost(Duration.ofSeconds(90)).until(() -> probe.arrivals.keySet().containsAll(sent.keySet()));
                long[] delays = sent.entrySet()
                        .stream()
                        .mapToLong(entry -> probe.arrivals.get(entry.getKey()) - entry.getValue())
                        .sorted()
                        .toArray();
                long end = Math
                        .max(returned, sent.keySet().stream().mapToLong(probe.arrivals::get).max().orElseThrow());
                System.out.printf(
                        "MQ_PERF broker=%s mode=%s round=%d count=500 rate=%.1f publishMs=%.2f p50=%.2f p95=%.2f p99=%.2f%n",
                        System.getProperty("sca4dj.test.mq"),
                        policy.mode(),
                        round,
                        500e9 / (end - start),
                        (returned - start) / 1e6,
                        delays[249] / 1e6,
                        delays[474] / 1e6,
                        delays[494] / 1e6);
            }
        }
    }
}
