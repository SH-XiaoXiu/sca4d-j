package com.sca4d.core.spring.setting;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** 配置设置来源读取缓存的有效期。 */
@ConfigurationProperties("sca4dj.setting.cache")
public class SettingCacheProperties {

    private Duration ttl = Duration.ofSeconds(1);

    /** @return 单个来源缓存的有效期 */
    public Duration getTtl() {
        return ttl;
    }

    /** @param value 正数缓存有效期；过期后下一次读取重新访问来源 */
    public void setTtl(Duration value) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("设置缓存 TTL 必须为正数");
        }
        ttl = value;
    }
}
