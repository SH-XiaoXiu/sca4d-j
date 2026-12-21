package com.sca4d.core.spring.setting;

import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.setting.access.SettingReader;
import com.sca4d.core.api.setting.value.SettingOwner;
import com.sca4d.core.api.setting.value.SettingValue;
import org.jetbrains.annotations.NotNull;
import org.springframework.core.env.Environment;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Function;

/** 从显式 ENV 名称读取 System 所属文本，不隐式覆盖其他 owner 或写入数据库。 */
public final class EnvSettingReader implements SettingReader<String> {
    private final CachedSettingReader<String> cache;

    private final Environment environment;

    private final Function<TreeCode, String> variable;

    /** 保存 ENV 来源和设置到变量名的明确映射。 */
    public EnvSettingReader(@NotNull Environment environment, @NotNull Function<TreeCode, String> variable) {
        this(environment, variable, Clock.systemUTC(), Duration.ofSeconds(1));
    }

    /** 创建带明确缓存时钟和 TTL 的 ENV 来源。 */
    public EnvSettingReader(
            @NotNull Environment environment,
            @NotNull Function<TreeCode, String> variable,
            @NotNull Clock clock,
            @NotNull Duration ttl) {
        this(environment, variable, new SettingSourceCacheFactory(clock, ttl));
    }

    /** 使用 Spring 自动装配的统一来源缓存工厂。 */
    public EnvSettingReader(
            @NotNull Environment environment,
            @NotNull Function<TreeCode, String> variable,
            @NotNull SettingSourceCacheFactory cacheFactory) {
        this.environment = Objects.requireNonNull(environment);
        this.variable = Objects.requireNonNull(variable);
        this.cache = cacheFactory.wrap(new SettingReader<>() {
            @Override
            public @NotNull TreeCode code() {
                return TreeCode.of("SETTING:ENV");
            }

            @Override
            public @NotNull SettingValue<String> read(@NotNull TreeCode setting, @NotNull SettingOwner owner) {
                return readUncached(setting, owner);
            }
        });
    }

    @Override
    public @NotNull TreeCode code() {
        return TreeCode.of("SETTING:ENV");
    }

    /**
     * 读取 `setting` 经 `variable` 映射得到的环境变量；变量不存在时返回值为 null 的 SettingValue，不写入数据库。
     *
     * @throws IllegalArgumentException owner 不是 `SettingOwner.system()` 时抛出
     */
    @Override
    public @NotNull SettingValue<String> read(@NotNull TreeCode setting, @NotNull SettingOwner owner) {
        return cache.read(setting, owner);
    }

    private @NotNull SettingValue<String> readUncached(
            @NotNull TreeCode setting,
            @NotNull SettingOwner owner) {
        if (!SettingOwner.system().equals(owner)) {
            throw new IllegalArgumentException("ENV Source 必须读取 System owner，其他 owner 应明确声明继承");
        }
        return SettingValue
                .read(code(), setting, owner, environment.getProperty(variable.apply(setting)), 0, null, false);
    }
}
