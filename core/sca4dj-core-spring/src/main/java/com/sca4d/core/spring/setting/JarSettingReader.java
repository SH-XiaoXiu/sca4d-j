package com.sca4d.core.spring.setting;

import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.setting.access.SettingReader;
import com.sca4d.core.api.setting.value.SettingOwner;
import com.sca4d.core.api.setting.value.SettingValue;
import com.sca4d.core.spring.exception.CoreSpringException;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.jar.JarFile;

/** 只从指定 JAR 读取配置资源，避免多个插件的同名资源在全局 classpath 中混淆。 */
public final class JarSettingReader implements SettingReader<byte[]> {
    private final CachedSettingReader<byte[]> cache;

    private final Path artifact;

    private final SettingOwner owner;

    private final String resource;

    /** 固定不可变构件、资源路径和所属；读取其他 owner 时失败。 */
    public JarSettingReader(@NotNull Path artifact, @NotNull String resource, @NotNull SettingOwner owner) {
        this(artifact, resource, owner, Clock.systemUTC(), Duration.ofSeconds(1));
    }

    /** 创建带明确缓存时钟和 TTL 的 JAR 来源。 */
    public JarSettingReader(
            @NotNull Path artifact,
            @NotNull String resource,
            @NotNull SettingOwner owner,
            @NotNull Clock clock,
            @NotNull Duration ttl) {
        this(artifact, resource, owner, new SettingSourceCacheFactory(clock, ttl));
    }

    /** 使用 Spring 自动装配的统一来源缓存工厂。 */
    public JarSettingReader(
            @NotNull Path artifact,
            @NotNull String resource,
            @NotNull SettingOwner owner,
            @NotNull SettingSourceCacheFactory cacheFactory) {
        this.artifact = Objects.requireNonNull(artifact);
        this.resource = Objects.requireNonNull(resource);
        this.owner = Objects.requireNonNull(owner);
        this.cache = cacheFactory.wrap(new SettingReader<>() {
            @Override
            public @NotNull TreeCode code() {
                return TreeCode.of("SETTING:JAR");
            }

            @Override
            public @NotNull SettingValue<byte[]> read(@NotNull TreeCode setting, @NotNull SettingOwner requested) {
                return readUncached(setting, requested);
            }
        });
    }

    @Override
    public @NotNull TreeCode code() {
        return TreeCode.of("SETTING:JAR");
    }

    /**
     * 从构造时指定的 JAR 中读取资源字节；资源不存在时返回值为 null 的 SettingValue。
     * 每次调用都重新打开 JAR，不缓存读取结果。
     *
     * @throws IllegalArgumentException `owner` 与构造时的所属不一致，或资源超过 1 MiB 时抛出
     * @throws CoreSpringException JAR 打开或资源读取发生 IO 错误时抛出
     */
    @Override
    public @NotNull SettingValue<byte[]> read(@NotNull TreeCode setting, @NotNull SettingOwner requested) {
        return cache.read(setting, requested);
    }

    private @NotNull SettingValue<byte[]> readUncached(
            @NotNull TreeCode setting,
            @NotNull SettingOwner requested) {
        if (!owner.equals(requested)) {
            throw new IllegalArgumentException("JAR 配置 owner 不一致");
        }
        try (JarFile jar = new JarFile(artifact.toFile())) {
            var entry = jar.getJarEntry(resource);
            if (entry == null) {
                return SettingValue.read(code(), setting, owner, null, 0, null, false);
            }
            if (entry.getSize() > 1_048_576) {
                throw new IllegalArgumentException("配置资源超过 1 MiB");
            }
            try (var input = jar.getInputStream(entry)) {
                byte[] bytes = input.readNBytes(1_048_577);
                if (bytes.length > 1_048_576) {
                    throw new IllegalArgumentException("配置资源超过 1 MiB");
                }
                return SettingValue.read(code(), setting, owner, bytes, 0, null, false);
            }
        } catch (IOException failure) {
            throw new CoreSpringException("插件配置资源读取失败", failure);
        }
    }
}
