package com.sca4d.iam.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.sca4d.core.spring.config.AppIsolationAutoConfiguration;
import com.sca4d.core.spring.config.CoreJacksonAutoConfiguration;
import com.sca4d.core.spring.config.CoreRedisAutoConfiguration;
import com.sca4d.iam.rbac.RbacPermissionCache;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * 用真实的 Core Redis 与 IAM 自动配置组合，验证 Redis 存在时选中 Redis RBAC 缓存。
 *
 * <p>Core 的 Redis 模板是 {@code defaultCandidate=false} 的 Bean，这里不替换它，防止测试替身掩盖条件识别问题。
 * IAM 自动配置依赖整套持久化基础设施，因此只检查条件求值后的 Bean 定义，不创建 Bean 实例；
 * 这与 Spring Boot 的条件报告看到的是同一份结果。
 */
class IamRbacRedisCompositionTest {

    private static final String NO_OP_FACTORY_METHOD = "noOpRbacPermissionCache";

    private static final String REDIS_FACTORY_METHOD = "redisRbacPermissionCache";

    /** 条件求值后，所有 {@link RbacPermissionCache} 定义使用的工厂方法名。 */
    private final List<String> cacheFactoryMethods = new ArrayList<>();

    private ApplicationContextRunner contextRunner() {
        return new ApplicationContextRunner()
                .withPropertyValues("spring.application.name=sca4d-test")
                .withInitializer(context -> context.addBeanFactoryPostProcessor(beanFactory -> {
                    // 配置类解析和条件求值已经完成；只读取定义，随后后续的实例创建失败与本测试无关。
                    for (String name : beanFactory.getBeanNamesForType(RbacPermissionCache.class, true, false)) {
                        BeanDefinition definition = beanFactory.getBeanDefinition(name);
                        if (definition instanceof AbstractBeanDefinition) {
                            cacheFactoryMethods.add(definition.getFactoryMethodName());
                        }
                    }
                }))
                .withConfiguration(
                        AutoConfigurations.of(
                                JacksonAutoConfiguration.class,
                                CoreJacksonAutoConfiguration.class,
                                AppIsolationAutoConfiguration.class,
                                CoreRedisAutoConfiguration.class,
                                IamRbacRedisAutoConfiguration.class,
                                IamAutoConfiguration.class));
    }

    @Test
    @DisplayName("Selects Redis RBAC cache when scaffold Redis is installed")
    void selectsRedisCacheWhenRedisIsInstalled() {
        contextRunner().withUserConfiguration(RedisPresent.class).run(context -> {
        });

        assertThat(cacheFactoryMethods).containsExactly(REDIS_FACTORY_METHOD);
    }

    @Test
    @DisplayName("Falls back to no-op RBAC cache when Redis is absent")
    void fallsBackToNoOpWithoutRedis() {
        contextRunner().run(context -> {
        });

        assertThat(cacheFactoryMethods).containsExactly(NO_OP_FACTORY_METHOD);
    }

    @Test
    @DisplayName("Switch property disables Redis RBAC cache")
    void switchPropertyDisablesRedisCache() {
        contextRunner().withUserConfiguration(RedisPresent.class)
                .withPropertyValues("sca4dj.iam.rbac.cache.enabled=false")
                .run(context -> {
                });

        assertThat(cacheFactoryMethods).containsExactly(NO_OP_FACTORY_METHOD);
    }

    /** 提供应用默认 Redis 连接工厂，其余 Bean 由真实自动配置创建。 */
    @Configuration(proxyBeanMethods = false)
    static class RedisPresent {

        /** @return 不会真正连接的 Redis 连接工厂 */
        @Bean
        RedisConnectionFactory redisConnectionFactory() {
            return mock(RedisConnectionFactory.class);
        }
    }
}
