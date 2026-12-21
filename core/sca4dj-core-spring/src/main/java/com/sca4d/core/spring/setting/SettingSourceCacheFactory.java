package com.sca4d.core.spring.setting;

import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.setting.access.SettingReader;
import com.sca4d.core.api.setting.value.SettingOwner;
import org.jetbrains.annotations.NotNull;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

/** 统一创建设置来源缓存，保证数据库、ENV、文件和 JAR 来源使用相同的 Clock 与 TTL。 */
public final class SettingSourceCacheFactory {

    private final SettingCacheRegistry registry;

    private final Clock clock;

    private final Duration ttl;

    private volatile SettingCacheInvalidationPublisher publisher;

    /** 创建统一来源缓存工厂。 */
    public SettingSourceCacheFactory(@NotNull Clock clock, @NotNull Duration ttl) {
        this(clock, ttl, new SettingCacheRegistry());
    }

    /** 创建带来源注册表的统一缓存工厂。 */
    public SettingSourceCacheFactory(
            @NotNull Clock clock,
            @NotNull Duration ttl,
            @NotNull SettingCacheRegistry registry) {
        this.clock = Objects.requireNonNull(clock, "设置缓存时钟不能为空");
        this.ttl = Objects.requireNonNull(ttl, "设置缓存 TTL 不能为空");
        this.registry = Objects.requireNonNull(registry, "设置缓存注册表不能为空");
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("设置缓存 TTL 必须为正数");
        }
    }

    /** 为指定来源包装缓存。 */
    public <W> @NotNull CachedSettingReader<W> wrap(@NotNull SettingReader<W> source) {
        CachedSettingReader<W> cache = new CachedSettingReader<>(source, clock, ttl);
        registry.register(source.code(), cache);
        return cache;
    }

    /** 绑定可选的跨实例失效发布器。 */
    public void attachPublisher(@NotNull SettingCacheInvalidationPublisher publisher) {
        this.publisher = Objects.requireNonNull(publisher, "设置缓存失效发布器不能为空");
    }

    /** 在事务提交后通知其他实例清理指定来源缓存；未配置发布器时只保留本地失效。 */
    public void publish(
            @NotNull TreeCode source,
            @NotNull TreeCode setting,
            @NotNull SettingOwner owner) {
        SettingCacheInvalidationPublisher current = publisher;
        if (current != null) {
            current.publish(source, setting, owner);
        }
    }

    /** @return 统一缓存使用的时钟 */
    public @NotNull Clock clock() {
        return clock;
    }

    /** @return 统一来源缓存 TTL */
    public @NotNull Duration ttl() {
        return ttl;
    }
}
