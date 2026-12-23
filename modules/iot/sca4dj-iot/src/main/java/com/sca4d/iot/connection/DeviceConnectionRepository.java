package com.sca4d.iot.connection;

import static com.sca4d.core.api.name.NameFormat.COLON;

import com.sca4d.core.api.authentication.SessionId;
import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.messaging.DispatchPolicy;
import com.sca4d.core.api.messaging.DispatchReceipt;
import com.sca4d.core.api.messaging.MessageBus;
import com.sca4d.core.api.name.Key;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.spring.redis.KeyRedisSerializer;
import com.sca4d.core.spring.redis.RedisBatches;
import com.sca4d.iot.api.DeviceAccessMethod;
import com.sca4d.iot.api.change.DeviceChangeArea;
import com.sca4d.iot.api.connection.DeviceConnection;
import com.sca4d.iot.api.connection.DeviceConnectionId;
import com.sca4d.iot.api.connection.DeviceConnectionProtocol;
import com.sca4d.iot.api.connection.DeviceConnectionQueryService;
import com.sca4d.iot.api.connection.DeviceConnectionReceiver;
import com.sca4d.iot.api.connection.DeviceOnlinePolicy;
import com.sca4d.iot.api.event.DeviceConnectionChanged;
import com.sca4d.iot.api.message.IotMessageTypes;
import com.sca4d.iot.change.DeviceChangeNotifier;
import com.sca4d.iot.exception.IotException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** 使用 Redis 保存可由设备接入实现重建的当前连接信息。 */
public class DeviceConnectionRepository implements DeviceConnectionReceiver, DeviceConnectionQueryService {

    private static final DefaultRedisScript<Long> CONNECT = script("connect.lua");

    private static final DefaultRedisScript<Long> DISCONNECT = script("disconnect.lua");

    private static final DefaultRedisScript<List<Object>> FIND_BY_DEVICE;

    static {
        DefaultRedisScript<List<Object>> script = new DefaultRedisScript<>();
        script.setLocation(
                new ClassPathResource(
                        "redis/iot/connection/find-by-device.lua",
                        DeviceConnectionRepository.class.getClassLoader()));
        @SuppressWarnings("unchecked")
        Class<List<Object>> resultType = (Class<List<Object>>) (Class<?>) List.class;
        script.setResultType(resultType);
        FIND_BY_DEVICE = script;
    }

    private static final Logger LOG = LoggerFactory.getLogger(DeviceConnectionRepository.class);

    /** 一次批量查询脚本处理的 Device 数量，限制单次脚本占用 Redis 单线程的时间。 */
    private static final int FIND_BATCH_SIZE = 200;

    private final @NotNull Clock clock;

    private final @NotNull Duration ttl;

    private final @NotNull RedisTemplate<Key, String> redis;

    private final @NotNull Key connectionPrefix;

    private final @NotNull Key devicePrefix;

    private final @NotNull Key protocolPrefix;

    private final @NotNull DeviceOnlinePolicy onlinePolicy;

    private final @NotNull DeviceChangeNotifier changes;

    private final @NotNull DeviceOnlineIndex onlineIndex;

    private final @NotNull MessageBus messages;

    private final @NotNull RedisBatches redisBatches;

    private final boolean onlineIndexReadable;

    /**
     * 创建只保存共享运行事实的 Redis Repository。
     *
     * @param redis IoT 共享 Redis
     * @param clock 计算连接过期时间的时钟
     * @param ttl 未续期连接信息的保留时间
     * @param changes Device 运行区域变化通知器
     * @param redisBatches Redis pipeline 批处理器
     * @param messages 发布连接变化事件的消息总线
     * @param onlinePolicy 决定在线结论及其有效期的策略
     * @param onlineIndexEnabled 是否允许读取全局在线设备索引；写路径只要策略支持截止时间就始终维护索引，
     *         因此滚动升级完成并重建后再打开读取
     */
    public DeviceConnectionRepository(
            @NotNull RedisTemplate<Key, String> redis,
            @NotNull Clock clock,
            @NotNull Duration ttl,
            @NotNull DeviceChangeNotifier changes,
            @NotNull RedisBatches redisBatches,
            @NotNull MessageBus messages,
            @NotNull DeviceOnlinePolicy onlinePolicy,
            boolean onlineIndexEnabled) {
        this.messages = Objects.requireNonNull(messages, "MessageBus 不能为空");
        this.redis = Objects.requireNonNull(redis, "Connection Redis 不能为空");
        this.clock = Objects.requireNonNull(clock, "Connection 时钟不能为空");
        this.ttl = Objects.requireNonNull(ttl, "Connection TTL 不能为空");

        this.connectionPrefix = Key.of(TreeCode.ofColon("IOT:CONNECTION"));
        this.devicePrefix = Key.of(TreeCode.ofColon("IOT:DEVICE_CONNECTIONS"));
        this.protocolPrefix = Key.of(TreeCode.ofColon("IOT:PROTOCOL_CONNECTIONS"));
        this.changes = Objects.requireNonNull(changes, "Device 变化通知器不能为空");
        this.redisBatches = Objects.requireNonNull(redisBatches, "Redis 批处理器不能为空");
        this.onlinePolicy = Objects.requireNonNull(onlinePolicy, "Device 在线策略不能为空");
        this.onlineIndex = new DeviceOnlineIndex(redis, clock, redisBatches, onlinePolicy, devicePrefix);
        this.onlineIndexReadable = onlineIndexEnabled && onlineIndex.supported();
        if (onlineIndexEnabled && !onlineIndex.supported()) {
            LOG.warn("在线设备索引已启用，但当前 DeviceOnlinePolicy 不支持截止时间，读取继续使用逐 Device 精确路径");
        }
    }

    /** 相同 `DeviceConnectionId` 重复登记时刷新共享事实和索引有效期。 */
    @Override
    public void connected(@NotNull DeviceConnection connection) {
        DeviceConnection checked = Objects.requireNonNull(connection, "DeviceConnection 不能为空");
        long expiresAt = clock.millis() + ttl.toMillis();
        long changedDeviceId = Objects.requireNonNull(
                redis.execute(
                        CONNECT,
                        List.of(
                                connectionKey(checked.id()),
                                deviceKey(checked.deviceId()),
                                protocolKey(checked.protocol())),
                        Long.toString(checked.deviceId()),
                        checked.protocol().code(),
                        checked.sessionId().map(SessionId::value).orElse(""),
                        checked.accessMethod().code().format(COLON),
                        Long.toString(checked.connectedAt().toEpochMilli()),
                        Long.toString(ttl.toMillis()),
                        Long.toString(expiresAt),
                        checked.id().value()),
                "连接 Redis Lua 脚本没有返回设备标识");
        refreshOnlineIndex(checked.deviceId(), DeviceOnlineIndex.Mode.RAISE);
        if (changedDeviceId > 0) {
            Instant now = clock.instant();
            changes.changed(changedDeviceId, DeviceChangeArea.CONNECTION, now);
            publishChanged(changedDeviceId, checked.id(), DeviceConnectionChanged.State.ONLINE, null, now);
        }
    }

    /** 只删除协议和 `DeviceConnectionId` 都与断线事实一致的当前连接。 */
    @Override
    public boolean disconnected(
            @NotNull DeviceConnectionProtocol protocol,
            @NotNull DeviceConnectionId connectionId) {
        return disconnected(protocol, connectionId, null);
    }

    /** 删除当前连接并在确实删除时发布下线事件；`reason` 说明下线来源，未知时为空。 */
    private boolean disconnected(
            @NotNull DeviceConnectionProtocol protocol,
            @NotNull DeviceConnectionId connectionId,
            @Nullable String reason) {
        DeviceConnectionProtocol checkedProtocol = Objects.requireNonNull(protocol, "DeviceConnectionProtocol 不能为空");
        DeviceConnectionId checkedId = Objects.requireNonNull(connectionId, "DeviceConnectionId 不能为空");
        Key connection = connectionKey(checkedId);
        long changedDeviceId = -1;
        for (int attempt = 0; attempt < 3; attempt++) {
            Object deviceId = redis.opsForHash().get(connection, "deviceId");
            if (deviceId == null) {
                return false;
            }

            // 断开前再次核对设备归属，避免误删已经移到其他设备的连接索引。
            changedDeviceId = Objects.requireNonNull(
                    redis.execute(
                            DISCONNECT,
                            List.of(
                                    connection,
                                    protocolKey(checkedProtocol),
                                    deviceKey(Long.parseLong(deviceId.toString()))),
                            checkedProtocol.code(),
                            deviceId.toString(),
                            checkedId.value()));
            if (changedDeviceId >= 0) {
                break;
            }
        }
        if (changedDeviceId < 0) {
            throw new IllegalStateException("连接所属设备持续变化，无法断开连接");
        }
        if (changedDeviceId > 0) {
            refreshOnlineIndex(changedDeviceId, DeviceOnlineIndex.Mode.SET);
            Instant now = clock.instant();
            changes.changed(changedDeviceId, DeviceChangeArea.CONNECTION, now);
            publishChanged(changedDeviceId, checkedId, DeviceConnectionChanged.State.OFFLINE, reason, now);
            return true;
        }
        return false;
    }

    /**
     * 发布连接变化事件。连接记录保存在 Redis 中，没有数据库事务可以绑定，因此立即发布；
     * 发布失败只记录警告，连接对账会再次登记仍然存在的连接。
     */
    private void publishChanged(
            long deviceId,
            @NotNull DeviceConnectionId connectionId,
            @NotNull DeviceConnectionChanged.State state,
            @Nullable String reason,
            @NotNull Instant now) {
        try {
            DispatchReceipt receipt = messages.dispatch(
                    new Event<>(
                            IotMessageTypes.CONNECTION_CHANGED,
                            null,
                            now,
                            new DeviceConnectionChanged(deviceId, connectionId, state, reason, now)),
                    DispatchPolicy.immediate());
            if (LOG.isTraceEnabled()) {
                LOG.trace(
                        "设备连接事件分发结果 | deviceId={} messageId={} status={}",
                        deviceId,
                        receipt.messageId(),
                        receipt.status());
            }
        } catch (RuntimeException exception) {
            LOG.warn(
                    "Device 连接变化事件发布失败 | deviceId={} connectionId={} state={}",
                    deviceId,
                    connectionId.value(),
                    state,
                    exception);
        }
    }

    /** 对账只删除读取接入实现快照之前已经登记且快照中不存在的连接。 */
    @Override
    public void reconciled(
            @NotNull DeviceConnectionProtocol protocol,
            @NotNull List<DeviceConnection> connections,
            @NotNull Instant observedAt) {
        DeviceConnectionProtocol checkedProtocol = Objects.requireNonNull(protocol, "DeviceConnectionProtocol 不能为空");
        List<DeviceConnection> current = List.copyOf(Objects.requireNonNull(connections, "连接集合不能为空"));
        Instant cutoff = Objects.requireNonNull(observedAt, "连接对账时间不能为空");
        Set<DeviceConnectionId> retained = new HashSet<>();
        for (DeviceConnection connection : current) {
            if (!checkedProtocol.equals(connection.protocol())) {
                throw new IllegalArgumentException("连接对账包含其他 DeviceConnectionProtocol");
            }
            retained.add(connection.id());
            connected(connection);
        }
        for (DeviceConnection projected : find(protocolKey(checkedProtocol))) {
            if (!projected.connectedAt().isAfter(cutoff) && !retained.contains(projected.id())) {
                disconnected(checkedProtocol, projected.id(), "RECONCILED");
            }
        }
    }

    /** 分批调用 Lua 脚本读取连接信息，每个脚本处理一批 Device 并清理它们的失效索引。 */
    @Override
    public @NotNull @Unmodifiable Map<@NotNull Long, @NotNull List<@NotNull DeviceConnection>> connections(
            @NotNull Collection<@NotNull Long> deviceIds) {
        // 校验并按首次出现顺序合并 Device，确保每个输入标识都有一个返回项。
        Set<Long> unique = distinctDeviceIds(deviceIds);
        if (unique.isEmpty()) {
            return Map.of();
        }
        List<Long> ordered = List.copyOf(unique);
        long observedAt = clock.millis();
        LinkedHashMap<Long, List<DeviceConnection>> result = new LinkedHashMap<>();

        // 批量预读索引，脚本只访问声明过的连接键。出现新连接时重新读取本批索引。
        for (int offset = 0; offset < ordered.size(); offset += FIND_BATCH_SIZE) {
            List<Long> batch = ordered.subList(offset, Math.min(offset + FIND_BATCH_SIZE, ordered.size()));
            List<Key> indexes = batch.stream().map(this::deviceKey).toList();
            List<Object> rows = List.of();
            for (int attempt = 0; attempt < 3; attempt++) {
                Set<String> ids = new LinkedHashSet<>();
                redisBatches.forEach(indexes, 1, group -> {
                    List<Object> members = redis.executePipelined((RedisCallback<Object>) connection -> {
                        for (Key key : group) {
                            connection.zSetCommands()
                                    .zRangeByScore(
                                            KeyRedisSerializer.keyBytes(redis, key),
                                            observedAt,
                                            Double.POSITIVE_INFINITY);
                        }
                        return null;
                    });
                    for (Object member : members) {
                        for (Object id : (Collection<?>) member) {
                            ids.add(id.toString());
                        }
                    }
                });
                List<Key> keys = new ArrayList<>(indexes);
                List<String> arguments = new ArrayList<>();
                arguments.add(Long.toString(observedAt));
                arguments.add(Integer.toString(batch.size()));
                for (String id : ids) {
                    keys.add(connectionKey(new DeviceConnectionId(id)));
                    arguments.add(id);
                }
                rows = redis.execute(FIND_BY_DEVICE, keys, arguments.toArray());
                if (!rows.isEmpty()) {
                    break;
                }
            }
            if (rows.size() != batch.size()) {
                throw new IllegalStateException("Connection Redis 批量脚本返回数量与请求不一致");
            }

            // 脚本结果顺序与 KEYS 顺序一致，按同一位置恢复 DeviceConnection 集合。
            for (int index = 0; index < batch.size(); index++) {
                result.put(batch.get(index), connections(rows.get(index)));
            }
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * 连接证据变化后，用策略重新计算该 Device 的在线截止时间并写入索引。
     *
     * <p>连接事实已经写入，索引更新失败只记录警告；连接对账会再次登记仍然存在的连接，使索引在 TTL 内自愈。
     */
    private void refreshOnlineIndex(long deviceId, @NotNull DeviceOnlineIndex.Mode mode) {
        if (!onlineIndex.supported()) {
            return;
        }
        try {
            List<Long> ids = List.of(deviceId);
            updateOnlineIndex(mode, ids, connections(ids));
        } catch (RuntimeException exception) {
            LOG.warn("在线设备索引更新失败 | deviceId={} mode={}", deviceId, mode, exception);
        }
    }

    /** 按已读取的连接信息和证据失效时刻，用策略计算截止时间并批量写入索引。 */
    private void updateOnlineIndex(
            @NotNull DeviceOnlineIndex.Mode mode,
            @NotNull List<Long> deviceIds,
            @NotNull Map<Long, List<DeviceConnection>> current) {
        Map<Long, Instant> evidence = evidenceValidUntil(deviceIds);
        Map<Long, Instant> validUntil = new LinkedHashMap<>();
        for (Long deviceId : deviceIds) {
            validUntil.put(deviceId, onlinePolicy.onlineUntil(current.get(deviceId), evidence.get(deviceId)));
        }
        onlineIndex.apply(mode, validUntil, evidence);
    }

    /** 读取每个 Device 连接反向索引中最晚的失效时刻，没有连接时为 {@link Instant#EPOCH}；只读 ZSET 头部，开销很小。 */
    private @NotNull Map<Long, Instant> evidenceValidUntil(@NotNull List<Long> deviceIds) {
        Map<Long, Instant> result = new LinkedHashMap<>();
        redisBatches.forEach(deviceIds, 1, batch -> {
            List<Object> rows = redis.executePipelined(new SessionCallback<>() {
                @Override
                @SuppressWarnings("unchecked")
                public <K, V> Object execute(@NotNull RedisOperations<K, V> operations) {
                    for (long deviceId : batch) {
                        operations.opsForZSet().reverseRangeWithScores((K) deviceKey(deviceId), 0, 0);
                    }
                    return null;
                }
            });
            if (rows.size() != batch.size()) {
                throw new IllegalStateException("Connection Redis 证据 pipeline 返回数量与请求不一致");
            }
            for (int index = 0; index < batch.size(); index++) {
                Set<?> top = (Set<?>) rows.get(index);
                Instant until = Instant.EPOCH;
                if (!top.isEmpty()) {
                    Double score = ((ZSetOperations.TypedTuple<?>) top.iterator().next()).getScore();
                    until = score == null ? Instant.EPOCH : Instant.ofEpochMilli(score.longValue());
                }
                result.put(batch.get(index), until);
            }
        });
        return result;
    }

    /** 按首次出现的顺序保留设备标识。遇到空值或非正数时，在访问 Redis 前拒绝整个请求。 */
    private static @NotNull Set<@NotNull Long> distinctDeviceIds(@NotNull Collection<@NotNull Long> deviceIds) {
        LinkedHashSet<Long> unique = new LinkedHashSet<>();
        for (Long deviceId : Objects.requireNonNull(deviceIds, "Device 标识集合不能为空")) {
            Long checkedId = Objects.requireNonNull(deviceId, "Device 标识不能为空");
            if (checkedId <= 0) {
                throw new IllegalArgumentException("Device 标识必须为正数");
            }
            unique.add(checkedId);
        }
        return unique;
    }

    /** 索引启用且策略支持截止时间时只读索引，否则返回空 Optional 让调用方走精确路径。 */
    @Override
    public @NotNull Optional<@Unmodifiable Set<Long>> onlineDeviceIds(@NotNull Collection<@NotNull Long> deviceIds) {
        Set<Long> unique = distinctDeviceIds(deviceIds);
        if (!onlineIndexReadable) {
            return Optional.empty();
        }
        return Optional.of(unique.isEmpty() ? Set.of() : onlineIndex.online(unique));
    }

    /** 索引启用且策略支持截止时间时一次读出全部在线 Device。 */
    @Override
    public @NotNull Optional<@Unmodifiable Set<Long>> allOnlineDeviceIds() {
        return onlineIndexReadable ? Optional.of(onlineIndex.all()) : Optional.empty();
    }

    /**
     * 扫描全部 Device 连接反向索引，用策略重新计算并写入在线设备索引；可重复执行，结果只取决于当前连接。
     *
     * <p>用于启用索引读取之前的初始构建，以及管理员发现索引与连接不一致后的修复。不会删除索引中没有连接索引的成员，
     * 这类成员最迟在各自截止时间后失效。使用 SCAN 不阻塞 Redis；策略不支持截止时间时不做任何事。
     *
     * @return 重新计算过的 Device 数量
     */
    public long rebuildOnlineIndex() {
        if (!onlineIndex.supported()) {
            return 0;
        }
        String pattern = KeyRedisSerializer.keyText(redis, devicePrefix) + ":*";
        List<Long> deviceIds = Objects.requireNonNull(
                redis.execute((RedisCallback<List<Long>>) connection -> {
                    List<Long> found = new ArrayList<>();
                    try (Cursor<byte[]> cursor = connection.keyCommands()
                            .scan(ScanOptions.scanOptions().match(pattern).count(1_000).build())) {
                        while (cursor.hasNext()) {
                            String key = new String(cursor.next(), StandardCharsets.UTF_8);
                            String suffix = key.substring(key.lastIndexOf(':') + 1);
                            if (!suffix.isEmpty() && suffix.chars().allMatch(Character::isDigit)) {
                                found.add(Long.parseLong(suffix));
                            }
                        }
                    }
                    return found;
                }),
                "扫描 Device 连接索引没有返回结果");
        redisBatches.forEach(
                deviceIds,
                1,
                batch -> updateOnlineIndex(DeviceOnlineIndex.Mode.SET, batch, connections(batch)));
        return deviceIds.size();
    }

    /** 清理过期索引，并忽略已经没有 Redis 主记录的 DeviceConnectionId。 */
    private @NotNull List<DeviceConnection> find(@NotNull Key indexKey) {
        redis.opsForZSet().removeRangeByScore(indexKey, Double.NEGATIVE_INFINITY, clock.millis());
        Set<String> ids = redis.opsForZSet().rangeByScore(indexKey, clock.millis(), Double.POSITIVE_INFINITY);
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<String> ordered = List.copyOf(ids);
        List<DeviceConnection> result = new ArrayList<>();
        redisBatches.forEach(ordered, 1, batch -> {
            List<Object> rows = redis.executePipelined(new SessionCallback<>() {
                @Override
                @SuppressWarnings("unchecked")
                public <K, V> Object execute(@NotNull RedisOperations<K, V> operations) {
                    for (String value : batch) {
                        operations.opsForHash().entries((K) connectionKey(new DeviceConnectionId(value)));
                    }
                    return null;
                }
            });
            if (rows.size() != batch.size()) {
                throw new IllegalStateException("Connection Redis protocol pipeline 返回数量与请求不一致");
            }
            List<String> missing = new ArrayList<>();
            for (int index = 0; index < batch.size(); index++) {
                @SuppressWarnings("unchecked")
                Map<Object, Object> fields = (Map<Object, Object>) rows.get(index);
                if (fields.isEmpty()) {
                    missing.add(batch.get(index));
                    continue;
                }
                DeviceConnectionId id = new DeviceConnectionId(batch.get(index));
                result.add(connection(id, fields));
            }
            if (!missing.isEmpty()) {
                redis.opsForZSet().remove(indexKey, missing.toArray());
            }
        });
        return List.copyOf(result);
    }

    /** 把 Redis Hash 恢复成协议无关的连接信息。 */
    private static @NotNull DeviceConnection connection(
            @NotNull DeviceConnectionId id,
            @NotNull Map<Object, Object> fields) {
        String sessionId = string(fields, "sessionId");
        return new DeviceConnection(
                id,
                Long.parseLong(string(fields, "deviceId")),
                new DeviceConnectionProtocol(string(fields, "protocol")),
                sessionId.isEmpty() ? null : new SessionId(sessionId),
                DeviceAccessMethod.parse(string(fields, "accessMethod")),
                Instant.ofEpochMilli(Long.parseLong(string(fields, "connectedAtMillis"))));
    }

    /** 把 Lua 返回的固定六字段平铺列表恢复为连接信息。 */
    private static @NotNull List<DeviceConnection> connections(@Nullable Object value) {
        if (!(value instanceof List<?> fields) || fields.isEmpty()) {
            return List.of();
        }
        if (fields.size() % 6 != 0) {
            throw new IllegalStateException("Connection Redis 批量查询返回字段数量错误");
        }
        List<DeviceConnection> result = new ArrayList<>(fields.size() / 6);
        for (int offset = 0; offset < fields.size(); offset += 6) {
            String connectionId = requiredText(fields.get(offset), "connectionId");
            String deviceId = requiredText(fields.get(offset + 1), "deviceId");
            String protocol = requiredText(fields.get(offset + 2), "protocol");
            String sessionId = text(fields.get(offset + 3));
            String accessMethod = requiredText(fields.get(offset + 4), "accessMethod");
            String connectedAtMillis = requiredText(fields.get(offset + 5), "connectedAtMillis");
            result.add(
                    new DeviceConnection(
                            new DeviceConnectionId(connectionId),
                            Long.parseLong(deviceId),
                            new DeviceConnectionProtocol(protocol),
                            sessionId.isEmpty() ? null : new SessionId(sessionId),
                            DeviceAccessMethod.parse(accessMethod),
                            Instant.ofEpochMilli(Long.parseLong(connectedAtMillis))));
        }
        return List.copyOf(result);
    }

    /** 返回 Redis 字段文本；缺失字段由调用方决定是否允许。 */
    private static @NotNull String text(@Nullable Object value) {
        if (value == null) {
            return "";
        }
        return value instanceof byte[] bytes
                ? new String(bytes, StandardCharsets.UTF_8)
                : value.toString();
    }

    /** 返回非空 Redis 必需字段。 */
    private static @NotNull String requiredText(@Nullable Object value, @NotNull String name) {
        String result = text(value);
        if (result.isEmpty()) {
            throw new IotException("Connection Redis 数据缺少字段: " + name);
        }
        return result;
    }

    /** 返回必需 Hash 字段。 */
    private static @NotNull String string(@NotNull Map<Object, Object> fields, @NotNull String name) {
        Object result = fields.get(name);
        if (result == null) {
            throw new IotException("Connection Redis 数据缺少字段: " + name);
        }
        return result.toString();
    }

    /** 返回 Connection 主记录 key。 */
    private @NotNull Key connectionKey(@NotNull DeviceConnectionId id) {
        return connectionPrefix.part(id.value());
    }

    /** 返回 Device 到 DeviceConnectionId 的反向索引 key。 */
    private @NotNull Key deviceKey(long deviceId) {
        return devicePrefix.part(deviceId);
    }

    /** 返回连接协议到 DeviceConnectionId 的反向索引 key。 */
    private @NotNull Key protocolKey(@NotNull DeviceConnectionProtocol protocol) {
        return protocolPrefix.part(protocol.code());
    }

    /** 从 classpath 加载返回 Long 的连接状态 Redis 脚本。 */
    private static @NotNull DefaultRedisScript<Long> script(@NotNull String fileName) {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(
                new ClassPathResource(
                        "redis/iot/connection/" + fileName,
                        DeviceConnectionRepository.class.getClassLoader()));
        script.setResultType(Long.class);
        return script;
    }
}
