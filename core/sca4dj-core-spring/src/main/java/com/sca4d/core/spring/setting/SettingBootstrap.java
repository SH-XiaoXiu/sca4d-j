package com.sca4d.core.spring.setting;

import com.sca4d.core.api.bootstrap.BootstrapPhase;
import com.sca4d.core.api.bootstrap.BootstrapStep;
import com.sca4d.core.api.bootstrap.BootstrapStepCode;
import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.security.SecretKeyring;
import com.sca4d.core.api.setting.definition.SystemSetting;
import com.sca4d.core.api.setting.value.SettingOwner;
import com.sca4d.core.spring.exception.CoreSpringException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Objects;

/**
 * 由指定初始化节点按每个设置的 INIT 或 SYNC 标记更新数据库，是 {@link BootstrapPhase#SEED} 阶段的启动步骤。
 */
public class SettingBootstrap implements BootstrapStep {

    /** 设置 ENV 初始化步骤的编码。 */
    public static final BootstrapStepCode CODE = new BootstrapStepCode("SETTING:ENVIRONMENT");

    private static final Logger LOG = LoggerFactory.getLogger(SettingBootstrap.class);

    /**
     * 区分设置初始化标记未声明、启用和明确禁用三种状态。
     */
    private enum BootstrapFlag {
        /**
         * 环境中没有声明标记。
         */
        ABSENT,
        /**
         * 环境标记值为 {@code true}。
         */
        ENABLED,
        /**
         * 环境标记值为 {@code false}。
         */
        DISABLED
    }

    private final SettingRepository repository;

    private final Environment environment;

    private final EnvironmentVariableResolver variables;

    private final SecretKeyring keyring;

    private final SettingCatalog catalog;

    /**
     * 创建 Settings ENV 初始化器。`keyring` 可以为 null，但初始化敏感设置时必须提供。
     */
    public SettingBootstrap(
            @NotNull SettingCatalog catalog,
            @NotNull SettingRepository repository,
            @Nullable SecretKeyring keyring,
            @NotNull Environment environment,
            @NotNull EnvironmentVariableResolver variables) {
        this.catalog = Objects.requireNonNull(catalog, "设置目录不能为空");
        this.repository = Objects.requireNonNull(repository, "设置 Repository 不能为空");
        this.keyring = keyring;
        this.environment = Objects.requireNonNull(environment, "Spring Environment 不能为空");
        this.variables = Objects.requireNonNull(variables, "ENV 解析器不能为空");
    }

    @Override
    public @NotNull BootstrapStepCode code() {
        return CODE;
    }

    @Override
    public @NotNull BootstrapPhase phase() {
        return BootstrapPhase.SEED;
    }

    /**
     * 在一个事务中取得互斥锁并应用全部 Settings ENV；任何标记或值非法时全部回滚。
     * 没有 `_INIT` 或 `_SYNC` 标记且 ENV 值不存在的设置保持数据库现状；ENV 值存在但缺少标记时抛出 IllegalStateException。
     *
     * @throws IllegalStateException 标记值不是 true 或 false、INIT 与 SYNC 同时声明、INIT 设为 false、标记缺少值或敏感设置缺少密钥环时抛出
     * @throws CoreSpringException ENV 值无法被设置 Codec 解码时抛出
     */
    @Override
    @Transactional
    public void run() {
        repository.lockBootstrap();
        int initialized = 0;
        int synchronizedCount = 0;
        int released = 0;
        for (SystemSetting<?> setting : catalog.systemSettings()) {
            String variable = variables.resolve(setting.environmentVariableSuffix());
            String rawValue = environment.getProperty(variable);
            BootstrapFlag initialize = flag(variable + "_INIT");
            BootstrapFlag synchronize = flag(variable + "_SYNC");

            if (initialize == BootstrapFlag.ENABLED && synchronize != BootstrapFlag.ABSENT) {
                throw new IllegalStateException("设置 INIT 不能与 SYNC 同时声明: " + variable);
            }
            if (initialize == BootstrapFlag.DISABLED) {
                throw new IllegalStateException("设置 INIT 只接受 true；不初始化时应删除标记: " + variable);
            }
            if (initialize == BootstrapFlag.ENABLED) {
                DatabaseSettingStore.EncodedSetting encoded = encoded(setting, nonBlankValue(variable, rawValue));
                repository.initializeSystem(
                        setting.code().format(NameFormat.COLON),
                        setting.codec().version(),
                        encoded.text(),
                        encoded.keyId(),
                        encoded.ciphertext(),
                        encoded.encryptionContextVersion());
                initialized++;
                continue;
            }
            if (synchronize == BootstrapFlag.ENABLED) {
                DatabaseSettingStore.EncodedSetting encoded = encoded(setting, nonBlankValue(variable, rawValue));
                repository.synchronizeSystem(
                        setting.code().format(NameFormat.COLON),
                        setting.codec().version(),
                        encoded.text(),
                        encoded.keyId(),
                        encoded.ciphertext(),
                        encoded.encryptionContextVersion());
                synchronizedCount++;
                continue;
            }
            if (synchronize == BootstrapFlag.DISABLED) {
                repository.releaseSystemSynchronization(setting.code().format(NameFormat.COLON));
                released++;
                continue;
            }
            if (rawValue != null) {
                throw new IllegalStateException("设置 ENV 缺少 _INIT=true 或 _SYNC=true 标记: " + variable);
            }
        }
        LOG.info(
                "设置初始化完成 | initialized={} synchronized={} released={}",
                initialized,
                synchronizedCount,
                released);
    }

    /**
     * 读取 `name` 对应的环境标记。忽略首尾空白并不区分大小写，只接受 true 或 false；未声明时返回 {@link BootstrapFlag#ABSENT}。
     *
     * @throws IllegalStateException 标记值不是 true 或 false 时抛出
     */
    private @NotNull BootstrapFlag flag(@NotNull String name) {
        String value = environment.getProperty(name);
        if (value == null) {
            return BootstrapFlag.ABSENT;
        }
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "true" -> BootstrapFlag.ENABLED;
            case "false" -> BootstrapFlag.DISABLED;
            default -> {
                throw new IllegalStateException("Settings ENV 标记只接受 true 或 false: " + name);
            }
        };
    }

    /**
     * 返回 `variable` 对应的非空白 ENV 值，用于 INIT 或 SYNC 标记要求写入的场景。
     *
     * @throws IllegalStateException 值为 null 或只包含空白时抛出，消息只包含变量名
     */
    private static @NotNull String nonBlankValue(@NotNull String variable, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Settings ENV 标记缺少值: " + variable);
        }
        return value;
    }

    /**
     * 使用设置编解码器校验 ENV，并为敏感值生成 V2 持久化密文。
     */
    private <T> DatabaseSettingStore.@NotNull EncodedSetting encoded(
            @NotNull SystemSetting<T> setting,
            @NotNull String rawValue) {
        T value;
        try {
            value = setting.codec().decode(rawValue);
        } catch (IllegalArgumentException exception) {
            throw new CoreSpringException(
                    "Settings ENV 值不合法: " + variables.resolve(setting.environmentVariableSuffix()),
                    exception);
        }
        String text = setting.codec().encode(setting.validate(value));
        if (!setting.secret()) {
            return new DatabaseSettingStore.EncodedSetting(text, null, null, null);
        }
        if (keyring == null) {
            throw new IllegalStateException(
                    "初始化节点声明了敏感设置但没有 SecretKeyring: " + setting.code().format(NameFormat.COLON));
        }
        return DatabaseSettingStore.EncodedSetting.encrypted(
                keyring.activeCipher(),
                SettingOwner.system(),
                setting.code().format(NameFormat.COLON),
                text);
    }
}
