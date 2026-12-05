package com.sca4d.core.spring.config;

import com.sca4d.core.api.i18n.LocaleCatalog;
import com.sca4d.core.spring.i18n.RequestLocaleResolver;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Role;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;

/**
 * 在 Spring Boot 的 `WebMvcAutoConfiguration` 之前注册名为 `localeResolver` 的 `RequestLocaleResolver`。
 * Boot 在没有同名 Bean 时会注册自己的 `AcceptHeaderLocaleResolver`，该解析器不使用应用默认 Locale，
 * 因此本类先于 Boot 注册。应用未装配语言目录时使用 Spring 的请求头解析器。应用声明同名 Bean 时由应用决定。
 */
@AutoConfiguration(before = WebMvcAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(DispatcherServlet.class)
@Role(BeanDefinition.ROLE_INFRASTRUCTURE)
public class CoreLocaleResolverAutoConfiguration {

    public CoreLocaleResolverAutoConfiguration() {
    }

    /**
     * @param locales 应用装配的语言目录，提供默认 Locale
     * @return 保留动态数据请求语言的 HTTP Locale 解析器
     */
    @Bean(name = DispatcherServlet.LOCALE_RESOLVER_BEAN_NAME)
    @ConditionalOnMissingBean(name = DispatcherServlet.LOCALE_RESOLVER_BEAN_NAME)
    @NotNull
    LocaleResolver localeResolver(@NotNull ObjectProvider<LocaleCatalog> locales) {
        LocaleCatalog catalog = locales.getIfAvailable();
        return catalog == null ? new AcceptHeaderLocaleResolver() : new RequestLocaleResolver(catalog);
    }
}
