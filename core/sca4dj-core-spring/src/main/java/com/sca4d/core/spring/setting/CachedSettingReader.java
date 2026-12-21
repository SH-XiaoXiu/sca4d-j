package com.sca4d.core.spring.setting;

import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.setting.access.SettingReader;
import com.sca4d.core.api.setting.value.SettingOwner;
import com.sca4d.core.api.setting.value.SettingValue;
import org.jetbrains.annotations.NotNull;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** 为单个设置来源增加按设置键和 owner 分组的短期读取缓存。 */
public class CachedSettingReader<W> implements SettingReader<W> {
    private final SettingReader<W> delegate;

    private final Clock clock;

    private final Duration ttl;

    private final ConcurrentMap<CacheKey, Entry<W>> cache = new ConcurrentHashMap<>();

    public CachedSettingReader(
            @NotNull SettingReader<W> delegate,
            @NotNull Clock clock,
            @NotNull Duration ttl) {
        this.delegate = Objects.requireNonNull(delegate, "设置读取器不能为空");
        this.clock = Objects.requireNonNull(clock, "设置缓存时钟不能为空");
        this.ttl = Objects.requireNonNull(ttl, "设置缓存 TTL 不能为空");
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("设置缓存 TTL 必须为正数");
        }
    }

    @Override
    public @NotNull TreeCode code() {
        return delegate.code();
    }

    @Override
    public @NotNull SettingValue<W> read(@NotNull TreeCode setting, @NotNull SettingOwner owner) {
        CacheKey key = new CacheKey(setting, owner);
        Instant now = clock.instant();
        Entry<W> stored = cache.get(key);
        if (stored != null && now.isBefore(stored.expiresAt())) {
            return stored.value();
        }
        SettingValue<W> value = delegate.read(setting, owner);
        cache.put(key, new Entry<>(value, now.plus(ttl)));
        return value;
    }

    /** 清除指定设置和 owner 的缓存。 */
    public void invalidate(@NotNull TreeCode setting, @NotNull SettingOwner owner) {
        cache.remove(new CacheKey(setting, owner));
    }

    /** 清除该来源的全部缓存。 */
    public void invalidateAll() {
        cache.clear();
    }

    private static final class CacheKey {
        private final SettingOwner owner;

        private final TreeCode setting;

        private CacheKey(TreeCode setting, SettingOwner owner) {
            this.setting = Objects.requireNonNull(setting);
            this.owner = Objects.requireNonNull(owner);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof CacheKey key && setting.equals(key.setting) && owner.equals(key.owner);
        }

        @Override
        public int hashCode() {
            return Objects.hash(setting, owner);
        }
    }

    private static final class Entry<W> {
        private final Instant expiresAt;

        private final SettingValue<W> value;

        private Entry(SettingValue<W> value, Instant expiresAt) {
            this.value = value;
            this.expiresAt = expiresAt;
        }

        private SettingValue<W> value() {
            return value;
        }

        private Instant expiresAt() {
            return expiresAt;
        }
    }
}
