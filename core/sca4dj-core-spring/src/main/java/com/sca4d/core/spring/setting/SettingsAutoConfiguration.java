package com.sca4d.core.spring.setting;

import com.sca4d.core.api.concurrent.VersionConditions;
import com.sca4d.core.api.name.Key;
import com.sca4d.core.api.security.SecretKeyring;
import com.sca4d.core.api.setting.Setting;
import com.sca4d.core.spring.json.Sca4djJson;
import com.sca4d.core.spring.json.Sca4djMapper;
import com.sca4d.core.spring.persistence.batch.SqlBatches;
import com.sca4d.core.spring.redis.Sca4djRedis;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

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
     * 写入失效由事务提交后的本地动作清理；安装 Redis 时同时向其他实例发送失效通知，TTL 作为最终兜底。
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

    /** @return 所有手工创建设置来源复用的统一缓存工厂 */
    @Bean
    SettingSourceCacheFactory settingSourceCacheFactory(
            ObjectProvider<java.time.Clock> clock,
            SettingCacheProperties properties,
            SettingCacheRegistry registry) {
        return new SettingSourceCacheFactory(
                clock.getIfAvailable(java.time.Clock::systemUTC),
                properties.getTtl(),
                registry);
    }

    /** @return 当前应用全部设置来源缓存的注册表 */
    @Bean
    SettingCacheRegistry settingCacheRegistry() {
        return new SettingCacheRegistry();
    }

    /** 在数据库设置写入成功后绑定本地和跨实例缓存失效动作。 */
    @Bean
    SettingCacheRegistration settingCacheRegistration(
            DatabaseSettingStore source,
            CachedSettingReader<String> cached,
            SettingCacheRegistry registry,
            SettingSourceCacheFactory factory,
            ObjectProvider<SettingCacheInvalidationPublisher> publisher) {
        source.attachCache(cached);
        SettingCacheInvalidationPublisher current = publisher.getIfAvailable();
        registry.register(DatabaseSettingStore.SOURCE_CODE, cached);
        if (current != null) {
            source.attachInvalidationPublisher(current);
            factory.attachPublisher(current);
        }
        return new SettingCacheRegistration();
    }

    /** 可选的 Redis 设置缓存失效配置，未安装 Redis 时不影响本地来源缓存。 */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = {
            "org.springframework.data.redis.connection.RedisConnectionFactory",
            "org.springframework.data.redis.listener.RedisMessageListenerContainer"})
    @ConditionalOnBean(RedisConnectionFactory.class)
    static class RedisSettingCacheConfiguration {

        /** 创建 Redis Pub/Sub 设置缓存失效处理器。 */
        @Bean
        @DependsOn("sca4djAppName")
        @ConditionalOnBean({RedisTemplate.class, Sca4djMapper.class, CachedSettingReader.class})
        RedisSettingCacheInvalidation redisSettingCacheInvalidation(
                @Sca4djRedis RedisTemplate<Key, String> redis,
                @Sca4djJson Sca4djMapper mapper,
                SettingCacheRegistry registry) {
            return new RedisSettingCacheInvalidation(redis, mapper, registry);
        }

        /** 创建 Redis 频道监听容器，监听线程只做校验和本地缓存删除。 */
        @Bean(destroyMethod = "destroy")
        @ConditionalOnBean(RedisSettingCacheInvalidation.class)
        RedisMessageListenerContainer settingCacheInvalidationContainer(
                RedisConnectionFactory connectionFactory,
                RedisSettingCacheInvalidation invalidation) {
            RedisMessageListenerContainer container = new RedisMessageListenerContainer();
            container.setConnectionFactory(connectionFactory);
            container.addMessageListener(
                    invalidation,
                    new ChannelTopic(invalidation.channel()));
            return container;
        }
    }

    /** 保存设置缓存绑定关系，确保自动配置在 Bean 创建阶段完成 attach。 */
    static final class SettingCacheRegistration {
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
