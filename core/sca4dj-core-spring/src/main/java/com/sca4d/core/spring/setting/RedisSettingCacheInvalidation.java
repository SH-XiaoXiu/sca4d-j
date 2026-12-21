package com.sca4d.core.spring.setting;

import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.Key;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.setting.value.SettingOwner;
import com.sca4d.core.spring.json.Sca4djMapper;
import com.sca4d.core.spring.redis.Sca4djRedis;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.Objects;

/** 使用 Redis Pub/Sub 在应用实例之间传播设置来源缓存失效。 */
public final class RedisSettingCacheInvalidation extends SettingCacheInvalidationPublisher implements MessageListener {

    /** 设置来源缓存失效频道。 */
    public static final TreeCode CHANNEL_CODE = TreeCode.of("SETTING:CACHE:INVALIDATE");

    private static final Logger LOG = LoggerFactory.getLogger(RedisSettingCacheInvalidation.class);

    private final RedisTemplate<Key, String> redis;

    private final Sca4djMapper mapper;

    private final CachedSettingReader<String> databaseCache;

    /** 创建 Redis 失效发布器和监听器。 */
    public RedisSettingCacheInvalidation(
            @Sca4djRedis @NotNull RedisTemplate<Key, String> redis,
            @NotNull Sca4djMapper mapper,
            @NotNull CachedSettingReader<String> databaseCache) {
        this.redis = Objects.requireNonNull(redis, "脚手架 Redis 模板不能为空");
        this.mapper = Objects.requireNonNull(mapper, "脚手架 JSON 映射器不能为空");
        this.databaseCache = Objects.requireNonNull(databaseCache, "数据库设置缓存不能为空");
    }

    /** @return Redis Pub/Sub 频道的物理名称，包含应用隔离前缀 */
    public @NotNull String channel() {
        return Key.of(CHANNEL_CODE).format(NameFormat.COLON);
    }

    @Override
    public void publish(
            @NotNull TreeCode source,
            @NotNull TreeCode setting,
            @NotNull SettingOwner owner) {
        try {
            String body = mapper.writeValueAsString(new SettingCacheInvalidationMessage(source, setting, owner));
            redis.convertAndSend(channel(), body);
        } catch (Exception exception) {
            // 数据库已提交时不能让 Pub/Sub 短暂故障伪装成写入失败，TTL 会继续提供最终一致性兜底。
            LOG.warn("设置来源缓存失效通知发布失败 | source={} setting={} owner={}", source, setting, owner, exception);
        }
    }

    @Override
    public void onMessage(@NotNull Message message, byte @NotNull [] pattern) {
        try {
            SettingCacheInvalidationMessage event = mapper.readValue(
                    message.getBody(),
                    SettingCacheInvalidationMessage.class);
            if (!DatabaseSettingStore.SOURCE_CODE.equals(event.sourceCode())) {
                return;
            }
            databaseCache.invalidate(event.settingCode(), event.owner());
        } catch (Exception exception) {
            LOG.warn("设置来源缓存失效通知处理失败，忽略当前消息", exception);
        }
    }
}
