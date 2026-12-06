package com.sca4d.core.spring.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.sca4d.core.api.i18n.LocaleCatalog;
import com.sca4d.core.spring.i18n.RequestLocaleResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;
import org.springframework.web.servlet.i18n.FixedLocaleResolver;

import java.util.List;
import java.util.Locale;

/** 验证 HTTP 请求语言在 Spring Boot MVC 自动配置下由 Core 的解析器决定：没有 `Accept-Language` 时使用应用默认语言。 */
class CoreLocaleResolverAutoConfigurationTest {

    private static final Locale ZH_CN = Locale.forLanguageTag("zh-CN");

    private static final Locale EN_US = Locale.forLanguageTag("en-US");

    private final WebApplicationContextRunner contextRunner = new WebApplicationContextRunner()
            .withConfiguration(
                    AutoConfigurations.of(
                            WebMvcAutoConfiguration.class,
                            CoreLocaleResolverAutoConfiguration.class));

    @Test
    @DisplayName("没有请求头使用默认语言，有请求头按请求头，不支持的语言经 LocaleCatalog 回退默认语言")
    void resolvesRequestLanguageWithApplicationDefault() {
        contextRunner
                .withBean(LocaleCatalog.class, () -> new LocaleCatalog(List.of(ZH_CN, EN_US), ZH_CN))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    LocaleResolver resolver = context.getBean("localeResolver", LocaleResolver.class);
                    LocaleCatalog catalog = context.getBean(LocaleCatalog.class);
                    assertThat(resolver).isInstanceOf(RequestLocaleResolver.class);

                    assertThat(resolver.resolveLocale(new MockHttpServletRequest())).isEqualTo(ZH_CN);
                    assertThat(resolver.resolveLocale(request("en-US"))).isEqualTo(EN_US);
                    Locale unsupported = resolver.resolveLocale(request("fr-FR"));
                    assertThat(unsupported).isEqualTo(Locale.FRANCE);
                    assertThat(catalog.resolve(unsupported)).isEqualTo(ZH_CN);

                    // Servlet 容器把 `Accept-Language: *` 解析为不含语言的根 Locale。
                    MockHttpServletRequest wildcard = request("*");
                    wildcard.setPreferredLocales(List.of(Locale.ROOT));
                    assertThat(resolver.resolveLocale(wildcard)).isEqualTo(ZH_CN);
                });
    }

    @Test
    @DisplayName("应用声明自己的 localeResolver 时，Core 与 Boot 的解析器都不再注册")
    void applicationLocaleResolverReplacesCoreResolver() {
        contextRunner
                .withBean("localeResolver", LocaleResolver.class, () -> new FixedLocaleResolver(EN_US))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean("localeResolver")).isInstanceOf(FixedLocaleResolver.class);
                });
    }

    @Test
    @DisplayName("未装配语言目录时使用 Spring 的请求头解析器")
    void usesSpringResolverWithoutLocaleCatalog() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean("localeResolver")).isInstanceOf(AcceptHeaderLocaleResolver.class);
        });
    }

    private static MockHttpServletRequest request(String acceptLanguage) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.ACCEPT_LANGUAGE, acceptLanguage);
        return request;
    }
}
