package com.sca4d.auth.facebook.config;

import com.sca4d.auth.facebook.FacebookProviderDriver;
import com.sca4d.auth.federation.FederatedProviderDriver;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/** 登记 Facebook Driver；关闭开关时不注册 Provider 行为。 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "sca4dj.auth.facebook", name = "enabled", havingValue = "true", matchIfMissing = true)
public class FacebookAutoConfiguration {

    /** 创建 Facebook Driver，由联邦认证核心目录收集。 */
    @Bean
    FederatedProviderDriver facebookProviderDriver() {
        return new FacebookProviderDriver();
    }
}
