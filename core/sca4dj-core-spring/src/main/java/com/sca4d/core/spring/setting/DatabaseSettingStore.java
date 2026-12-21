package com.sca4d.core.spring.setting;

import com.sca4d.core.api.concurrent.Version;
import com.sca4d.core.api.concurrent.VersionCondition;
import com.sca4d.core.api.concurrent.VersionConditions;
import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.persistence.AffectedRowCounts;
import com.sca4d.core.api.security.EncryptedSecret;
import com.sca4d.core.api.security.SecretCipher;
import com.sca4d.core.api.security.SecretKeyring;
import com.sca4d.core.api.setting.access.SettingReader;
import com.sca4d.core.api.setting.access.SettingWriter;
import com.sca4d.core.api.setting.exception.SettingReadOnlyException;
import com.sca4d.core.api.setting.value.SettingOwner;
import com.sca4d.core.api.setting.value.SettingValue;
import com.sca4d.core.spring.transaction.TransactionCallbacks;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** 按 owner 和规范编码读写 sys_setting，保留来源版本及敏感值用途绑定。 */
public class DatabaseSettingStore implements SettingReader<String>, SettingWriter<String> {
    /** 数据库设置来源的稳定编码。 */
    public static final TreeCode SOURCE_CODE = TreeCode.of("SETTING:DATABASE");

    private final SettingRepository repository;

    private final SecretKeyring keyring;

    private final VersionConditions versionConditions;

    private @Nullable CachedSettingReader<String> cache;

    private @Nullable SettingCacheInvalidationPublisher invalidationPublisher;

    /**
     * 创建数据库设置存储。
     *
     * @param keyring 敏感设置使用的密钥环；为 null 时只能读写非敏感设置，写入敏感设置会失败
     */
    public DatabaseSettingStore(
            @NotNull SettingRepository repository,
            @Nullable SecretKeyring keyring,
            @NotNull VersionConditions versionConditions) {
        this.repository = Objects.requireNonNull(repository);
        this.keyring = keyring;
        this.versionConditions = Objects.requireNonNull(versionConditions);
    }

    @Override
    public @NotNull TreeCode code() {
        return SOURCE_CODE;
    }

    /** 绑定本实例读取缓存；仅由设置自动配置调用，避免写入后继续返回旧值。 */
    void attachCache(@NotNull CachedSettingReader<String> cache) {
        this.cache = Objects.requireNonNull(cache, "设置缓存不能为空");
    }

    /** 绑定可选的跨实例失效发布器；数据库写入仍由本地缓存直接兜底。 */
    void attachInvalidationPublisher(@Nullable SettingCacheInvalidationPublisher publisher) {
        this.invalidationPublisher = publisher;
    }

    @Override
    @Transactional(readOnly = true)
    public @NotNull SettingValue<String> read(@NotNull TreeCode setting, @NotNull SettingOwner owner) {
        String key = setting.format(NameFormat.COLON);
        StoredSetting stored = repository.findCanonical(owner, key).orElse(null);
        if (stored == null) {
            return SettingValue.read(code(), setting, owner, null, 0, new Version(0), false);
        }
        String value = null;
        if (stored.hasValue()) {
            value = stored.valueCiphertext() == null ? stored.valueText() : decrypt(owner, stored);
            if (value == null || (stored.valueText() != null && stored.valueCiphertext() != null)) {
                throw new IllegalStateException("设置持久化内容不完整或冲突: " + key);
            }
        }
        return SettingValue.read(
                code(),
                setting,
                owner,
                value,
                stored.schemaVersion(),
                stored.version(),
                stored.synchronizedFromEnvironment());
    }

    @Override
    @Transactional
    public void replace(
            @NotNull TreeCode setting,
            @NotNull SettingOwner owner,
            @NotNull String value,
            int codecVersion,
            boolean secret,
            @NotNull Version expected) {
        SettingValue<String> current = read(setting, owner);
        if (current.locked()) {
            throw new SettingReadOnlyException(setting.toString());
        }
        VersionCondition condition = versionConditions.resolve(expected);
        EncodedSetting encoded = encode(setting, owner, value, secret);
        repository.replace(
                owner,
                setting.format(NameFormat.COLON),
                codecVersion,
                encoded.text(),
                encoded.keyId(),
                encoded.ciphertext(),
                encoded.encryptionContextVersion(),
                condition);
        invalidate(setting, owner);
    }

    @Override
    @Transactional
    public void reset(
            @NotNull TreeCode setting,
            @NotNull SettingOwner owner,
            int codecVersion,
            @NotNull Version expected) {
        SettingValue<String> current = read(setting, owner);
        if (current.locked()) {
            throw new SettingReadOnlyException(setting.toString());
        }
        VersionCondition condition = versionConditions.resolve(expected);
        if (expected.value() == 0) {
            if (current.revision().orElseThrow().value() != 0 || condition.expected().value() != 0) {
                AffectedRowCounts.requireSingle(0, condition.whenZero(), "清除设置覆盖值");
            }
            return;
        }
        repository.reset(owner, setting.format(NameFormat.COLON), codecVersion, condition);
        invalidate(setting, owner);
    }

    @Override
    @Transactional
    public void erase(@NotNull TreeCode setting, @NotNull SettingOwner owner) {
        repository.erase(owner, setting.format(NameFormat.COLON));
        invalidate(setting, owner);
    }

    private void invalidate(@NotNull TreeCode setting, @NotNull SettingOwner owner) {
        TransactionCallbacks.afterCommitOrNow(() -> {
            if (cache != null) {
                cache.invalidate(setting, owner);
            }
            if (invalidationPublisher != null) {
                invalidationPublisher.publish(SOURCE_CODE, setting, owner);
            }
        });
    }

    /**
     * 按 owner 和设置键绑定的加密 Codec 加密敏感文本；非敏感文本原样返回。
     *
     * @throws IllegalStateException 敏感设置需要加密但 SecretKeyring 未配置时抛出
     */
    EncodedSetting encode(TreeCode setting, SettingOwner owner, String text, boolean secret) {
        if (!secret) {
            return new EncodedSetting(text, null, null, null);
        }
        if (keyring == null) {
            throw new IllegalStateException("敏感设置缺少 SecretKeyring");
        }
        return EncodedSetting.encrypted(keyring.activeCipher(), owner, setting.format(NameFormat.COLON), text);
    }

    /** 使用数据库保存的原始编码和加密上下文版本解密，不借用当前 Codec 结构版本。 */
    String decrypt(SettingOwner owner, StoredSetting stored) {
        String keyId = stored.valueKeyId();
        Integer contextVersion = stored.encryptionContextVersion();
        if (keyring == null || keyId == null || contextVersion == null) {
            throw new IllegalStateException("敏感设置缺少解密信息");
        }
        SecretCipher cipher = keyring.findCipher(keyId)
                .orElseThrow(() -> new IllegalStateException("敏感设置引用未知密钥"));
        return new String(
                new SettingSecretCodecCatalog(cipher, owner, stored.key()).select(contextVersion)
                        .decode(new EncryptedSecret(keyId, stored.valueCiphertext())),
                StandardCharsets.UTF_8);
    }

    /**
     * 保存一个设置编码后互斥的文本或密文字段。
     */
    @SuppressWarnings("ClassCanBeRecord") // 项目禁止声明 record，这里使用普通 class。
    static final class EncodedSetting {
        private final Integer encryptionContextVersion;

        private final String keyId;

        private final String text;

        private final byte[] ciphertext;

        /**
         * 创建已编码设置。
         */
        EncodedSetting(
                @Nullable String text,
                @Nullable String keyId,
                byte @Nullable [] ciphertext,
                @Nullable Integer encryptionContextVersion) {
            this.text = text;
            this.keyId = keyId;
            this.ciphertext = ciphertext == null ? null : ciphertext.clone();
            this.encryptionContextVersion = encryptionContextVersion;
            boolean plain = text != null && keyId == null && ciphertext == null && encryptionContextVersion == null;
            boolean encrypted = text == null && keyId != null && ciphertext != null && encryptionContextVersion != null;
            if (plain == encrypted) {
                throw new IllegalArgumentException("设置编码必须只包含文本或完整密文");
            }
        }

        /**
         * @return 普通设置文本
         */
        @Nullable
        String text() {
            return text;
        }

        /**
         * @return 敏感设置密钥标识
         */
        @Nullable
        String keyId() {
            return keyId;
        }

        /**
         * @return 敏感设置密文副本
         */
        byte @Nullable [] ciphertext() {
            return ciphertext == null ? null : ciphertext.clone();
        }

        /**
         * @return 敏感设置加密用途版本
         */
        @Nullable
        Integer encryptionContextVersion() {
            return encryptionContextVersion;
        }

        /**
         * 用 owner 和设置键绑定的当前 V2 Codec 加密敏感文本，结果只包含密文、密钥标识和用途版本。
         *
         * @param cipher 当前激活的加密器
         * @param owner 设置所属 owner，参与加密用途绑定
         * @param key 规范化后的设置编码，参与加密用途绑定
         * @param text 待加密的敏感设置文本，按 UTF-8 编码后加密
         * @return 只包含密文字段的编码结果
         */
        static EncodedSetting encrypted(SecretCipher cipher, SettingOwner owner, String key, String text) {
            SettingSecretCodecCatalog codecs = new SettingSecretCodecCatalog(cipher, owner, key);
            EncryptedSecret encrypted = codecs.current().encode(text.getBytes(StandardCharsets.UTF_8));
            return new EncodedSetting(null, encrypted.keyId(), encrypted.ciphertext(), codecs.current().version());
        }
    }
}
