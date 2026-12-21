package com.sca4d.auth.wechat.config;

import com.sca4d.auth.federation.FederatedProviderDriver;
import com.sca4d.auth.wechat.WeChatProviderDriver;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/** 登记微信开放平台 Driver；关闭开关时不注册 Provider 行为。 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "sca4dj.auth.wechat", name = "enabled", havingValue = "true", matchIfMissing = true)
public class WeChatAutoConfiguration {

    /** 创建微信 Driver，由联邦认证核心目录收集。 */
    @Bean
    FederatedProviderDriver weChatProviderDriver() {
        return new WeChatProviderDriver();
    }
}
