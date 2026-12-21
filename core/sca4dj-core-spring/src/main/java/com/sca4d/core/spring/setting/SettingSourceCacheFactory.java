package com.sca4d.core.spring.setting;

import com.sca4d.core.api.setting.access.SettingReader;
import org.jetbrains.annotations.NotNull;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

/** 统一创建设置来源缓存，保证数据库、ENV、文件和 JAR 来源使用相同的 Clock 与 TTL。 */
public final class SettingSourceCacheFactory {

    private final Clock clock;

    private final Duration ttl;

    /** 创建统一来源缓存工厂。 */
    public SettingSourceCacheFactory(@NotNull Clock clock, @NotNull Duration ttl) {
        this.clock = Objects.requireNonNull(clock, "设置缓存时钟不能为空");
        this.ttl = Objects.requireNonNull(ttl, "设置缓存 TTL 不能为空");
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("设置缓存 TTL 必须为正数");
        }
    }

    /** 为指定来源包装缓存。 */
    public <W> @NotNull CachedSettingReader<W> wrap(@NotNull SettingReader<W> source) {
        return new CachedSettingReader<>(source, clock, ttl);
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
