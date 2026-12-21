package com.sca4d.core.spring.setting;

import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.setting.value.SettingOwner;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** 登记各设置来源的缓存，并按来源处理跨实例失效消息。 */
public final class SettingCacheRegistry {

    private final ConcurrentMap<TreeCode, List<CachedSettingReader<?>>> caches = new ConcurrentHashMap<>();

    /** 登记一个来源缓存；同一缓存重复登记不会产生重复清理。 */
    public void register(
            @NotNull TreeCode source,
            @NotNull CachedSettingReader<?> cache) {
        TreeCode checkedSource = Objects.requireNonNull(source, "设置来源编码不能为空");
        CachedSettingReader<?> checkedCache = Objects.requireNonNull(cache, "设置来源缓存不能为空");
        caches.compute(checkedSource, (ignored, current) -> {
            List<CachedSettingReader<?>> values = current == null ? List.of() : current;
            if (values.contains(checkedCache)) {
                return values;
            }
            return List.copyOf(
                    java.util.stream.Stream.concat(values.stream(), java.util.stream.Stream.of(checkedCache)).toList());
        });
    }

    /** 清理指定来源、设置编码和 owner 的全部本地缓存。 */
    public void invalidate(
            @NotNull TreeCode source,
            @NotNull TreeCode setting,
            @NotNull SettingOwner owner) {
        for (CachedSettingReader<?> cache : caches.getOrDefault(source, List.of())) {
            invalidate(cache, setting, owner);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void invalidate(
            CachedSettingReader<?> cache,
            TreeCode setting,
            SettingOwner owner) {
        cache.invalidate(setting, owner);
    }
}
