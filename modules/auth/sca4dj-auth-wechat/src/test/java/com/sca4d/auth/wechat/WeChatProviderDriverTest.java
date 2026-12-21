package com.sca4d.auth.wechat;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sca4d.auth.federation.FederatedClaims;
import com.sca4d.auth.federation.FederatedClientAuthentication;
import com.sca4d.auth.federation.FederatedProfile;
import com.sca4d.auth.federation.FederatedProviderConfiguration;
import com.sca4d.auth.federation.FederatedProviderProtocol;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

/** 验证微信 OAuth2 非标准参数和资料字段映射。 */
class WeChatProviderDriverTest {

    @Test
    void suppliesWechatParametersAndMapsUnionId() throws Exception {
        WeChatProviderDriver driver = new WeChatProviderDriver();
        FederatedProviderConfiguration configuration = configuration();
        Map<String, String> authorization = new java.util.HashMap<>(Map.of("client_id", "wrong"));
        driver.customizeAuthorizationParameters(configuration, authorization);
        assertThat(authorization).containsEntry("appid", "client").doesNotContainKey("client_id");
        assertThat(driver.authorizationScopes(configuration)).containsExactly("snsapi_login");

        FederatedProfile profile = driver.profile(
                new FederatedClaims(
                        new ObjectMapper().readTree(
                                "{\"openid\":\"open-1\",\"unionid\":\"union-1\",\"nickname\":\"Ada\","
                                        + "\"headimgurl\":\"https://example.com/a.png\"}")),
                configuration);
        assertThat(profile.subject()).isEqualTo("union-1");
        assertThat(profile.displayName()).isEqualTo("Ada");
        assertThat(profile.avatarUrl()).isEqualTo("https://example.com/a.png");
    }

    private static FederatedProviderConfiguration configuration() {
        return new FederatedProviderConfiguration(
                FederatedProviderProtocol.OAUTH2,
                null,
                "client",
                "secret",
                "https://open.weixin.qq.com/connect/qrconnect",
                "https://api.weixin.qq.com/sns/oauth2/access_token",
                "https://api.weixin.qq.com/sns/userinfo",
                null,
                FederatedClientAuthentication.CLIENT_SECRET_POST,
                List.of(),
                Map.of(),
                Map.of(),
                WeChatProviderDriver.CODE);
    }
}
