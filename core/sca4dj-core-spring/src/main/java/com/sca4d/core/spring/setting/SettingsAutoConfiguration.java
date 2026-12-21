package com.sca4d.core.spring.setting;

import com.sca4d.core.api.concurrent.VersionConditions;
import com.sca4d.core.api.security.SecretKeyring;
import com.sca4d.core.api.setting.Setting;
import com.sca4d.core.spring.persistence.batch.SqlBatches;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import java.util.List;

/** 自动装配设置目录、数据库读写、密钥保护和指定初始化节点。 */
@AutoConfiguration(afterName = "org.mybatis.spring.boot.autoconfigure.MybatisAutoConfiguration")
@ConditionalOnClass(name = "org.mybatis.spring.SqlSessionFactoryBean")
@MapperScan(basePackageClasses = SettingMapper.class)
@EnableConfigurationProperties({EnvironmentPrefixProperties.class, SettingCacheProperties.class})
public class SettingsAutoConfiguration {

    public SettingsAutoConfiguration() {
    }

    /** @return 按当前应用前缀把 ENV 后缀解析为环境变量名的解析器 */
    @Bean
    EnvironmentVariableResolver environmentVariableResolver(
            Environment environment,
            EnvironmentPrefixProperties properties) {
        return new EnvironmentVariableResolver(environment, properties);
    }

    /** @return 已校验重复键和 ENV 的设置目录 */
    @Bean
    SettingCatalog settingCatalog(List<Setting<?>> settings) {
        return new SettingCatalog(settings);
    }

    /** @return 封装 MyBatis 影响行数检查的设置 Repository */
    @Bean
    SettingRepository settingRepository(SettingMapper mapper, SqlBatches sqlBatches) {
        return new SettingRepository(mapper, sqlBatches);
    }

    /** @return 每次从数据库读取、不在进程内缓存的设置读写器 */
    @Bean
    @ConditionalOnMissingBean(DatabaseSettingStore.class)
    DatabaseSettingStore databaseSource(
            SettingRepository repository,
            ObjectProvider<SecretKeyring> keyring,
            VersionConditions versionConditions) {
        return new DatabaseSettingStore(repository, keyring.getIfAvailable(), versionConditions);
    }

    /**
     * 把数据库来源接入所有通过 Spring 注入的 SettingReader。
     *
     * <p>Setting 定义仍使用原有 Reader API，缓存只保留来源值和来源元数据，不改变继承、默认值和覆盖合并顺序。
     * 写入失效由后续跨实例失效机制清理，TTL 作为本实例的最终兜底。
     */
    @Bean
    @org.springframework.context.annotation.Primary
    CachedSettingReader<String> cachedDatabaseSettingSource(
            DatabaseSettingStore source,
            ObjectProvider<java.time.Clock> clock,
            SettingCacheProperties properties) {
        CachedSettingReader<String> cached = new CachedSettingReader<>(
                source,
                clock.getIfAvailable(java.time.Clock::systemUTC),
                properties.getTtl());
        source.attachCache(cached);
        return cached;
    }

    /** @return 只在指定初始化节点启用、由启动步骤执行器运行的 ENV 初始化步骤 */
    @Bean
    @ConditionalOnProperty(prefix = "sca4dj.bootstrap", name = "enabled", havingValue = "true")
    SettingBootstrap settingBootstrap(
            SettingCatalog catalog,
            SettingRepository repository,
            ObjectProvider<SecretKeyring> keyring,
            Environment environment,
            EnvironmentVariableResolver variables) {
        return new SettingBootstrap(catalog, repository, keyring.getIfAvailable(), environment, variables);
    }
}
