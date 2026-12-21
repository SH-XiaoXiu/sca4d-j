package com.sca4d.core.spring.setting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.setting.access.SettingReader;
import com.sca4d.core.api.setting.value.SettingOwner;
import com.sca4d.core.api.setting.value.SettingValue;
import com.sca4d.core.spring.json.Sca4djMapper;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.RedisTemplate;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

/** 验证设置来源失效消息只清理对应的本地数据库缓存。 */
class SettingCacheInvalidationTest {

    private static final TreeCode SETTING = TreeCode.of("AUTH:SESSION:TTL");

    private static final SettingOwner OWNER = SettingOwner.system();

    @Test
    void listenerInvalidatesMatchingDatabaseEntry() throws Exception {
        AtomicReference<String> value = new AtomicReference<>("first");
        CachedSettingReader<String> cache = new CachedSettingReader<>(
                new SettingReader<>() {
                    @Override
                    public @NotNull TreeCode code() {
                        return DatabaseSettingStore.SOURCE_CODE;
                    }

                    @Override
                    public @NotNull SettingValue<String> read(
                            @NotNull TreeCode setting,
                            @NotNull SettingOwner owner) {
                        return SettingValue.read(
                                DatabaseSettingStore.SOURCE_CODE,
                                setting,
                                owner,
                                value.get(),
                                1,
                                null,
                                false);
                    }
                },
                Clock.systemUTC(),
                Duration.ofMinutes(1));
        assertThat(cache.read(SETTING, OWNER).value()).isEqualTo("first");
        value.set("second");

        SettingCacheRegistry registry = new SettingCacheRegistry();
        registry.register(DatabaseSettingStore.SOURCE_CODE, cache);
        RedisSettingCacheInvalidation listener = new RedisSettingCacheInvalidation(
                redisTemplate(),
                new Sca4djMapper(),
                registry);
        String body = new Sca4djMapper().writeValueAsString(
                new SettingCacheInvalidationMessage(DatabaseSettingStore.SOURCE_CODE, SETTING, OWNER));
        listener.onMessage(new DefaultMessage(new byte[0], body.getBytes()), new byte[0]);

        assertThat(cache.read(SETTING, OWNER).value()).isEqualTo("second");
    }

    @Test
    void ignoresMessagesForOtherSources() throws Exception {
        AtomicReference<String> value = new AtomicReference<>("first");
        CachedSettingReader<String> cache = new CachedSettingReader<>(
                reader(value),
                Clock.systemUTC(),
                Duration.ofMinutes(1));
        assertThat(cache.read(SETTING, OWNER).value()).isEqualTo("first");
        value.set("second");

        SettingCacheRegistry registry = new SettingCacheRegistry();
        registry.register(DatabaseSettingStore.SOURCE_CODE, cache);
        RedisSettingCacheInvalidation listener = new RedisSettingCacheInvalidation(
                redisTemplate(),
                new Sca4djMapper(),
                registry);
        String body = new Sca4djMapper().writeValueAsString(
                new SettingCacheInvalidationMessage(TreeCode.of("SETTING:FILE"), SETTING, OWNER));
        listener.onMessage(new DefaultMessage(new byte[0], body.getBytes()), new byte[0]);

        assertThat(cache.read(SETTING, OWNER).value()).isEqualTo("first");
    }

    private static SettingReader<String> reader(AtomicReference<String> value) {
        return new SettingReader<>() {
            @Override
            public @NotNull TreeCode code() {
                return DatabaseSettingStore.SOURCE_CODE;
            }

            @Override
            public @NotNull SettingValue<String> read(
                    @NotNull TreeCode setting,
                    @NotNull SettingOwner owner) {
                return SettingValue.read(
                        DatabaseSettingStore.SOURCE_CODE,
                        setting,
                        owner,
                        value.get(),
                        1,
                        null,
                        false);
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static @NotNull RedisTemplate<com.sca4d.core.api.name.Key, String> redisTemplate() {
        return mock(RedisTemplate.class);
    }
}
