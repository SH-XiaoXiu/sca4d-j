package com.sca4d.iot.connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.data.redis.serializer.StringRedisSerializer.UTF_8;

import com.sca4d.core.api.isolation.AppName;
import com.sca4d.core.api.messaging.MessageBus;
import com.sca4d.core.api.name.Key;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.spring.redis.KeyRedisSerializer;
import com.sca4d.core.spring.redis.RedisBatches;
import com.sca4d.core.spring.redis.RedisHashTag;
import com.sca4d.core.spring.redis.RedisPipelineProperties;
import com.sca4d.iot.api.DeviceAccessMethod;
import com.sca4d.iot.api.connection.DeviceConnection;
import com.sca4d.iot.api.connection.DeviceConnectionId;
import com.sca4d.iot.api.connection.DeviceConnectionProtocol;
import com.sca4d.iot.change.DeviceChangeNotifier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.LongStream;

/** 使用真实 Redis 验证 Device 连接从登记、续期、断开到过期的完整生命周期。 */
@Testcontainers
class DeviceConnectionOnlineIndexIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-08-27T02:00:00Z");

    private static final Duration TTL = Duration.ofMinutes(1);

    @Container
    @SuppressWarnings("resource") // Testcontainers 扩展负责测试类结束时停止静态容器。
    private static final GenericContainer<?> REDIS = new GenericContainer<>(
            DockerImageName.parse("redis:7.2.14-alpine"))
            .withExposedPorts(6379);

    private static LettuceConnectionFactory connectionFactory;

    private static RedisTemplate<Key, String> redis;

    private final TestClock clock = new TestClock(NOW);

    private DeviceConnectionRepository repository;

    @BeforeAll
    static void connectRedis() {
        connectionFactory = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379)));
        connectionFactory.afterPropertiesSet();
        AppName.publish("sca4d-test");
        redis = new RedisTemplate<>();
        redis.setConnectionFactory(connectionFactory);
        redis.setKeySerializer(new KeyRedisSerializer(List.of(new RedisHashTag(TreeCode.of("IOT")))));
        redis.setDefaultSerializer(UTF_8);
        redis.afterPropertiesSet();
    }

    @AfterAll
    static void disconnectRedis() {
        connectionFactory.destroy();
    }

    @BeforeEach
    void clearRedis() {
        redis.execute((RedisCallback<Void>) connection -> {
            connection.serverCommands().flushDb();
            return null;
        });
        repository = repository(true, TTL);
    }

    @Test
    @DisplayName("登记连接后 Device 有连接，重复登记同一连接不产生第二个连接")
    void connectsAndRefreshesTheSameConnection() {
        repository.connected(connection(71L, "a"));
        clock.advance(Duration.ofSeconds(40));
        repository.connected(connection(71L, "a"));

        assertThat(connectionIds(71L)).containsExactly("a");

        // 第一次登记的 TTL 已经过去，但续期后连接仍然有效。
        clock.advance(Duration.ofSeconds(30));
        assertThat(connectionIds(71L)).containsExactly("a");
    }

    @Test
    @DisplayName("同一 Device 的第二个连接和另一个 Device 互不影响")
    void keepsConnectionsOfEachDeviceSeparate() {
        repository.connected(connection(71L, "a"));
        repository.connected(connection(71L, "b"));
        repository.connected(connection(72L, "c"));

        assertThat(connectionIds(71L)).containsExactlyInAnyOrder("a", "b");
        assertThat(connectionIds(72L)).containsExactly("c");
        assertThat(indexScore(72L)).isEqualTo(clock.millis() + TTL.toMillis());
        assertThat(connectionIds(73L)).isEmpty();
    }

    @Test
    @DisplayName("断开两个连接中的一个后 Device 仍有连接，断开最后一个后没有连接")
    void disconnectsOneThenTheLastConnection() {
        repository.connected(connection(71L, "a"));
        repository.connected(connection(71L, "b"));

        assertThat(repository.disconnected(DeviceConnectionProtocol.MQTT, new DeviceConnectionId("a"))).isTrue();
        assertThat(connectionIds(71L)).containsExactly("b");

        assertThat(repository.disconnected(DeviceConnectionProtocol.MQTT, new DeviceConnectionId("b"))).isTrue();
        assertThat(connectionIds(71L)).isEmpty();
        assertThat(repository.disconnected(DeviceConnectionProtocol.MQTT, new DeviceConnectionId("b"))).isFalse();
    }

    @Test
    @DisplayName("连接超过 TTL 未续期后 Device 没有连接")
    void expiresConnectionsAfterTtl() {
        repository.connected(connection(71L, "a"));
        clock.advance(Duration.ofSeconds(30));
        repository.connected(connection(71L, "b"));

        clock.advance(Duration.ofSeconds(31));
        assertThat(connectionIds(71L)).containsExactly("b");

        clock.advance(Duration.ofSeconds(30));
        assertThat(connectionIds(71L)).isEmpty();
    }

    @Test
    @DisplayName("索引 score 是 Device 全部连接过期时间的最大值，断开后回落到剩余连接")
    void keepsTheLatestExpiryAsScore() {
        repository.connected(connection(71L, "a"));
        clock.advance(Duration.ofSeconds(20));
        repository.connected(connection(71L, "b"));
        assertThat(indexScore(71L)).isEqualTo(clock.millis() + TTL.toMillis());

        // 较晚的连接断开后，score 回落到仍然有效的较早连接。
        clock.advance(Duration.ofSeconds(5));
        repository.disconnected(DeviceConnectionProtocol.MQTT, new DeviceConnectionId("b"));
        assertThat(indexScore(71L)).isEqualTo(NOW.toEpochMilli() + TTL.toMillis());

        repository.disconnected(DeviceConnectionProtocol.MQTT, new DeviceConnectionId("a"));
        assertThat(indexScore(71L)).isNull();
    }

    @Test
    @DisplayName("写路径有界清理已过期的索引成员，读路径不写 Redis")
    void cleansExpiredMembersOnWriteOnly() {
        repository.connected(connection(71L, "a"));
        clock.advance(TTL.plusSeconds(1));

        assertThat(repository.onlineDeviceIds(List.of(71L))).hasValue(Set.of());
        assertThat(repository.allOnlineDeviceIds()).hasValue(Set.of());
        assertThat(redis.opsForZSet().size(onlineKey())).isEqualTo(1);

        repository.connected(connection(72L, "b"));
        assertThat(indexScore(71L)).isNull();
        assertThat(repository.allOnlineDeviceIds()).hasValue(Set.of(72L));
    }

    @Test
    @DisplayName("索引关闭时返回空 Optional，开启时与精确路径在同一数据上结果一致")
    void indexAndExactPathsAgreeOnTheSameData() {
        DeviceConnectionRepository disabled = repository(false, TTL);
        for (long deviceId = 1; deviceId <= 60; deviceId++) {
            repository.connected(connection(deviceId, "c" + deviceId));
            if (deviceId % 3 == 0) {
                repository.connected(connection(deviceId, "d" + deviceId));
            }
        }
        for (long deviceId = 1; deviceId <= 60; deviceId += 4) {
            repository.disconnected(DeviceConnectionProtocol.MQTT, new DeviceConnectionId("c" + deviceId));
            if (deviceId % 3 == 0) {
                repository.disconnected(DeviceConnectionProtocol.MQTT, new DeviceConnectionId("d" + deviceId));
            }
        }
        clock.advance(Duration.ofSeconds(30));
        for (long deviceId = 2; deviceId <= 60; deviceId += 5) {
            repository.connected(connection(deviceId, "c" + deviceId));
        }
        clock.advance(Duration.ofSeconds(35));
        List<Long> ids = LongStream.rangeClosed(1, 70).boxed().toList();

        assertThat(disabled.onlineDeviceIds(ids)).isEmpty();
        assertThat(disabled.allOnlineDeviceIds()).isEmpty();
        Set<Long> exact = exactOnline(ids);
        assertThat(exact).isNotEmpty().hasSizeLessThan(60);
        assertThat(repository.onlineDeviceIds(ids)).hasValue(exact);
        assertThat(repository.allOnlineDeviceIds()).hasValue(exact);
    }

    @Test
    @DisplayName("连接主记录被提前淘汰时索引最多多报到 TTL，精确路径立即为离线")
    void overReportsUntilTtlWhenTheConnectionHashIsEvicted() {
        repository.connected(connection(71L, "a"));
        redis.delete(Key.of(TreeCode.of("IOT:CONNECTION"), "a"));

        assertThat(repository.connections(71L)).isEmpty();
        assertThat(repository.onlineDeviceIds(List.of(71L))).hasValue(Set.of(71L));

        clock.advance(TTL.plusSeconds(1));
        assertThat(repository.onlineDeviceIds(List.of(71L))).hasValue(Set.of());
    }

    @Test
    @DisplayName("证据减少的写入不覆盖计算期间新登记的更晚连接")
    void doesNotLowerTheIndexBelowAConcurrentlyRegisteredConnection() {
        repository.connected(connection(71L, "a"));
        DeviceOnlineIndex index = new DeviceOnlineIndex(
                redis,
                clock,
                new RedisBatches(new RedisPipelineProperties()),
                new ConnectionPresentDeviceOnlinePolicy(),
                Key.of(TreeCode.ofColon("IOT:DEVICE_CONNECTIONS")));

        // 计算时没有看到任何连接（证据为 EPOCH），但 Redis 中已有连接，写入应被忽略。
        index.apply(DeviceOnlineIndex.Mode.SET, Map.of(71L, Instant.EPOCH), Map.of(71L, Instant.EPOCH));

        assertThat(repository.onlineDeviceIds(List.of(71L))).hasValue(Set.of(71L));
    }

    @Test
    @DisplayName("重建按当前连接幂等填充索引，并忽略已过期和没有连接的 Device")
    void rebuildsTheIndexFromDeviceConnectionIndexes() {
        repository.connected(connection(71L, "a"));
        repository.connected(connection(71L, "b"));
        repository.connected(connection(72L, "c"));
        clock.advance(Duration.ofSeconds(40));
        repository.connected(connection(73L, "d"));
        redis.delete(onlineKey());
        assertThat(repository.onlineDeviceIds(List.of(71L, 72L, 73L))).hasValue(Set.of());

        assertThat(repository.rebuildOnlineIndex()).isEqualTo(3);
        Set<Long> rebuilt = Set.copyOf(repository.onlineDeviceIds(List.of(71L, 72L, 73L)).orElseThrow());
        assertThat(rebuilt).containsExactlyInAnyOrder(71L, 72L, 73L);
        assertThat(indexScore(71L)).isEqualTo(NOW.toEpochMilli() + TTL.toMillis());

        // 重复执行结果不变；过期后重建会把没有有效连接的 Device 移出索引。
        assertThat(repository.rebuildOnlineIndex()).isEqualTo(3);
        assertThat(repository.allOnlineDeviceIds()).hasValue(rebuilt);
        clock.advance(Duration.ofSeconds(30));
        repository.rebuildOnlineIndex();
        assertThat(repository.allOnlineDeviceIds()).hasValue(Set.of(73L));
    }

    @Test
    @DisplayName("5800 台 Device：逐 Device Lua 精确路径与索引 ZMSCORE/ZRANGEBYSCORE 结果一致并输出耗时")
    void measuresExactPathAgainstTheIndex() {
        // 大批量写入可能超过一分钟，确保测量时最早写入的连接仍在租约内。
        repository = repository(true, Duration.ofMinutes(10));
        List<Long> ids = LongStream.rangeClosed(1, 5_800).boxed().toList();
        for (long deviceId : ids) {
            if (deviceId % 10 != 0) {
                repository.connected(connection(deviceId, "c" + deviceId));
            }
        }

        // 预热 JIT 和连接。
        exactOnline(ids);
        repository.onlineDeviceIds(ids).orElseThrow();
        repository.allOnlineDeviceIds().orElseThrow();

        long evalsBefore = commandCalls("evalsha") + commandCalls("eval");
        long exactStart = System.nanoTime();
        Set<Long> exact = exactOnline(ids);
        long exactNanos = System.nanoTime() - exactStart;
        long exactEvalCalls = commandCalls("evalsha") + commandCalls("eval") - evalsBefore;

        long scoreStart = System.nanoTime();
        Set<Long> byScore = repository.onlineDeviceIds(ids).orElseThrow();
        long scoreNanos = System.nanoTime() - scoreStart;
        long allStart = System.nanoTime();
        Set<Long> all = repository.allOnlineDeviceIds().orElseThrow();
        long allNanos = System.nanoTime() - allStart;

        System.out.printf(
                "online-index benchmark devices=5800 exact(batched EVAL)=%.1f ms (%d EVAL) "
                        + "onlineDeviceIds(ZMSCORE)=%.1f ms allOnlineDeviceIds(ZRANGEBYSCORE)=%.1f ms%n",
                exactNanos / 1e6,
                exactEvalCalls,
                scoreNanos / 1e6,
                allNanos / 1e6);
        assertThat(exact).hasSize(5_220);
        assertThat(byScore).isEqualTo(exact);
        assertThat(all).isEqualTo(exact);

        // 精确路径已按每 200 个设备合并为一次脚本调用，5800 个设备约 29 次。
        assertThat(exactEvalCalls).isGreaterThanOrEqualTo(5_800 / 200);
    }

    /** 用连接明细和同一策略计算在线 Device，即索引关闭时的精确路径。 */
    private Set<Long> exactOnline(List<Long> deviceIds) {
        ConnectionPresentDeviceOnlinePolicy policy = new ConnectionPresentDeviceOnlinePolicy();
        Set<Long> result = new HashSet<>();
        repository.connections(deviceIds).forEach((deviceId, values) -> {
            if (policy.isOnline(values)) {
                result.add(deviceId);
            }
        });
        return result;
    }

    /** 读取 Redis commandstats 中某条命令累计调用次数。 */
    private static long commandCalls(String command) {
        Properties stats = redis.execute(
                (RedisCallback<Properties>) connection -> connection.serverCommands().info("commandstats"));
        if (stats == null) {
            return 0;
        }

        // Lettuce 为集群中各节点的统计字段加上地址前缀。
        String field = "cmdstat_" + command;
        return stats.stringPropertyNames()
                .stream()
                .filter(name -> name.equals(field) || name.endsWith("." + field))
                .map(stats::getProperty)
                .mapToLong(line -> Long.parseLong(line.substring(line.indexOf('=') + 1, line.indexOf(','))))
                .sum();
    }

    /** 读取 Device 在线索引 score，不在索引中时为空。 */
    private Long indexScore(long deviceId) {
        Double score = redis.opsForZSet().score(onlineKey(), Long.toString(deviceId));
        return score == null ? null : score.longValue();
    }

    /** 返回全局在线设备索引 key。 */
    private static Key onlineKey() {
        return Key.of(TreeCode.of("IOT:ONLINE_DEVICES"));
    }

    /** 读取 Device 当前连接标识，并断言在线设备索引与精确路径在同一时刻一致。 */
    private List<String> connectionIds(long deviceId) {
        List<String> ids = repository.connections(deviceId).stream().map(item -> item.id().value()).toList();
        assertThat(repository.onlineDeviceIds(List.of(deviceId)).orElseThrow().contains(deviceId))
                .as("在线设备索引与连接明细一致 deviceId=%s", deviceId)
                .isEqualTo(!ids.isEmpty());
        assertThat(repository.allOnlineDeviceIds().orElseThrow().contains(deviceId)).isEqualTo(!ids.isEmpty());
        return ids;
    }

    /** 创建指定在线设备索引读取开关的 Repository。 */
    private DeviceConnectionRepository repository(boolean indexEnabled, Duration ttl) {
        return new DeviceConnectionRepository(
                redis,
                clock,
                ttl,
                new DeviceChangeNotifier(List::of),
                new RedisBatches(new RedisPipelineProperties()),
                mock(MessageBus.class),
                new ConnectionPresentDeviceOnlinePolicy(),
                indexEnabled);
    }

    /** 创建指定 Device 的不使用 Session 的 MQTT 连接信息。 */
    private DeviceConnection connection(long deviceId, String id) {
        return new DeviceConnection(
                new DeviceConnectionId(id),
                deviceId,
                DeviceConnectionProtocol.MQTT,
                null,
                DeviceAccessMethod.anonymous(),
                clock.instant());
    }

    /** 只能向前推进的测试时钟。 */
    private static final class TestClock extends Clock {

        private Instant current;

        private TestClock(Instant current) {
            this.current = current;
        }

        private void advance(Duration duration) {
            current = current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
