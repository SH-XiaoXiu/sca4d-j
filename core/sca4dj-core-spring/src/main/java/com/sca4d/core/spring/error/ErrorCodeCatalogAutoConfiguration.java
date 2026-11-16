package com.sca4d.core.spring.error;

import com.sca4d.core.api.error.ErrorCodeCatalog;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/** 在应用启动时校验全部已登记的错误码枚举，并提供按编码查询的目录。 */
@AutoConfiguration
public class ErrorCodeCatalogAutoConfiguration {

    /**
     * 汇总 classpath 上各模块和应用登记的错误码枚举，校验号段、编码和重复。
     *
     * @return 错误码目录
     * @throws IllegalArgumentException 号段缺失、重叠，或编码重复、超出号段时抛出，应用启动失败
     */
    @Bean
    @ConditionalOnMissingBean
    ErrorCodeCatalog errorCodeCatalog() {
        return new ErrorCodeCatalog(
                ErrorCodeRegistrations.load(ErrorCodeCatalogAutoConfiguration.class.getClassLoader()));
    }
}
