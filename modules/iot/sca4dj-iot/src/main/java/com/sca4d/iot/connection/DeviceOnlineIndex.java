package com.sca4d.iot.connection;

import com.sca4d.core.api.name.Key;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.spring.redis.RedisBatches;
import com.sca4d.iot.api.connection.DeviceOnlinePolicy;
import org.jetbrains.annotations.NotNull;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 全局在线设备索引：Redis ZSET，成员为 Device 标识，score 为 {@link DeviceOnlinePolicy#onlineUntil} 给出的在线截止毫秒。
 *
 * <p>索引只在连接证据变化时由写路径更新，读取只做 ZMSCORE 或 ZRANGEBYSCORE，不执行 Lua、不写 Redis。
 * 索引与协议无关，具体在线含义完全来自策略。
 */
class DeviceOnlineIndex {

    /** 索引更新模式。 */
    enum Mode {
        /** 证据增加（登记、续期）：截止时间只升不降。 */
        RAISE,
        /** 证据减少（断开、重建）：按策略结果覆盖，但不覆盖更晚的并发登记。 */
        SET
    }

    private static final int READ_BATCH = 1_000;

    private static final DefaultRedisScript<Long> UPDATE = new DefaultRedisScript<>();

    static {
        UPDATE.setLocation(new ClassPathResource("redis/iot/online/update.lua"));
        UPDATE.setResultType(Long.class);
    }

    private final @NotNull DeviceOnlinePolicy policy;

    private final @NotNull Clock clock;

    private final @NotNull Key devicePrefix;

    private final @NotNull RedisBatches redisBatches;

    private final @NotNull RedisTemplate<Key, String> redis;

    private final @NotNull Key indexKey;

    /**
     * @param redis IoT 共享 Redis
     * @param clock 计算当前时刻的时钟
     * @param redisBatches Redis pipeline 批处理器
     * @param policy 决定在线截止时间的策略
     * @param devicePrefix Device 连接反向索引的 key 前缀，与连接写入脚本使用同一份
     */
    DeviceOnlineIndex(
            @NotNull RedisTemplate<Key, String> redis,
            @NotNull Clock clock,
            @NotNull RedisBatches redisBatches,
            @NotNull DeviceOnlinePolicy policy,
            @NotNull Key devicePrefix) {
        this.redis = Objects.requireNonNull(redis, "Online Redis 不能为空");
        this.clock = Objects.requireNonNull(clock, "Online 时钟不能为空");
        this.redisBatches = Objects.requireNonNull(redisBatches, "Redis 批处理器不能为空");
        this.policy = Objects.requireNonNull(policy, "Device 在线策略不能为空");
        this.devicePrefix = Objects.requireNonNull(devicePrefix, "Device 连接索引前缀不能为空");
        this.indexKey = Key.of(TreeCode.ofColon("IOT:ONLINE_DEVICES"));
    }

    /** @return 当前在线策略是否能表达为截止时间，即索引是否可以维护和读取 */
    boolean supported() {
        return policy.supportsOnlineUntil();
    }

    /**
     * 批量原子更新索引。
     *
     * @param mode 更新模式
     * @param validUntil 每个 Device 的在线截止时间，不晚于当前时刻表示不在线
     * @param evidenceUntil 计算 {@code validUntil} 时观察到的连接证据最晚失效时刻
     */
    void apply(
            @NotNull Mode mode,
            @NotNull Map<Long, Instant> validUntil,
            @NotNull Map<Long, Instant> evidenceUntil) {
        if (validUntil.isEmpty()) {
            return;
        }
        String now = Long.toString(clock.millis());
        redisBatches.forEach(List.copyOf(validUntil.keySet()), 1, batch -> {
            List<Object> results = redis.executePipelined(new SessionCallback<>() {
                @Override
                @SuppressWarnings("unchecked")
                public <K, V> Object execute(@NotNull RedisOperations<K, V> operations) {
                    for (long deviceId : batch) {
                        operations.execute(
                                UPDATE,
                                List.of((K) devicePrefix.part(deviceId), (K) indexKey),
                                Long.toString(deviceId),
                                Long.toString(validUntil.get(deviceId).toEpochMilli()),
                                Long.toString(evidenceUntil.get(deviceId).toEpochMilli()),
                                mode.name(),
                                now);
                    }
                    return null;
                }
            });
            if (results.size() != batch.size()) {
                throw new IllegalStateException("Online Redis pipeline 返回数量与请求不一致");
            }
        });
    }

    /** @return 请求的 Device 中索引仍判定在线的标识；每 1000 个标识一次 ZMSCORE，不写 Redis */
    @NotNull
    Set<Long> online(@NotNull Collection<Long> deviceIds) {
        double now = clock.millis();
        Set<Long> result = new LinkedHashSet<>();
        List<Long> ordered = List.copyOf(new LinkedHashSet<>(deviceIds));
        for (int offset = 0; offset < ordered.size(); offset += READ_BATCH) {
            List<Long> batch = ordered.subList(offset, Math.min(offset + READ_BATCH, ordered.size()));
            List<Double> scores = redis.opsForZSet()
                    .score(indexKey, batch.stream().map(String::valueOf).toArray());
            if (scores == null || scores.size() != batch.size()) {
                throw new IllegalStateException("Online Redis ZMSCORE 返回数量与请求不一致");
            }
            for (int index = 0; index < batch.size(); index++) {
                Double score = scores.get(index);
                if (score != null && score > now) {
                    result.add(batch.get(index));
                }
            }
        }
        return Set.copyOf(result);
    }

    /** @return 索引中全部截止时间晚于当前时刻的 Device 标识；一次 ZRANGEBYSCORE，不写 Redis */
    @NotNull
    Set<Long> all() {
        Set<String> members = redis.opsForZSet()
                .rangeByScore(indexKey, Math.nextUp((double) clock.millis()), Double.POSITIVE_INFINITY);
        if (members == null || members.isEmpty()) {
            return Set.of();
        }
        List<Long> result = new ArrayList<>(members.size());
        for (String member : members) {
            result.add(Long.parseLong(member));
        }
        return Set.copyOf(result);
    }
}
