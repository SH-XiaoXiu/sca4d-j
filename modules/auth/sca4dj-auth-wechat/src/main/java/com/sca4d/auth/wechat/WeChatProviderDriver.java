package com.sca4d.auth.wechat;

import com.fasterxml.jackson.databind.JsonNode;
import com.sca4d.auth.federation.FederatedClaims;
import com.sca4d.auth.federation.FederatedErrorCode;
import com.sca4d.auth.federation.FederatedProfile;
import com.sca4d.auth.federation.FederatedProviderConfiguration;
import com.sca4d.auth.federation.FederatedProviderDriver;
import com.sca4d.auth.federation.FederatedProviderPreset;
import com.sca4d.auth.federation.FederatedClientAuthentication;
import com.sca4d.auth.federation.FederatedProviderProtocol;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.name.code.TreeCode;
import org.jetbrains.annotations.NotNull;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Map;

/** 把微信开放平台 OAuth2 资料转换为联邦资料，并处理其非标准参数名。 */
public final class WeChatProviderDriver implements FederatedProviderDriver {

    /** Provider 配置选择本 Driver 时使用的编码。 */
    public static final TreeCode CODE = TreeCode.of("WECHAT");

    @Override
    public @NotNull TreeCode code() {
        return CODE;
    }

    @Override
    public @NotNull FederatedProviderPreset preset() {
        return new FederatedProviderPreset(
                FederatedProviderProtocol.OAUTH2,
                null,
                "https://open.weixin.qq.com/connect/qrconnect",
                "https://api.weixin.qq.com/sns/oauth2/access_token",
                "https://api.weixin.qq.com/sns/userinfo",
                null,
                FederatedClientAuthentication.CLIENT_SECRET_POST,
                List.of("snsapi_login"),
                Map.of(),
                Map.of());
    }

    @Override
    public void validate(@NotNull FederatedProviderConfiguration configuration) {
        if (configuration.protocol() != FederatedProviderProtocol.OAUTH2) {
            throw new BusinessException(FederatedErrorCode.CONFIGURATION_INVALID);
        }
    }

    /** 微信网页登录固定使用 snsapi_login，配置没有显式 scope 时补入该值。 */
    @Override
    public @NotNull List<String> authorizationScopes(@NotNull FederatedProviderConfiguration configuration) {
        return configuration.scopes().isEmpty() ? List.of("snsapi_login") : configuration.scopes();
    }

    /** 微信授权和 Token 接口使用 appid、secret，并且不接受公共流程的 client_id 和 PKCE 参数。 */
    @Override
    public void customizeAuthorizationParameters(
            @NotNull FederatedProviderConfiguration configuration,
            @NotNull Map<String, String> parameters) {
        parameters.remove("client_id");
        parameters.remove("code_challenge");
        parameters.remove("code_challenge_method");
        parameters.put("appid", configuration.clientId());
    }

    @Override
    public void customizeTokenRequest(
            @NotNull FederatedProviderConfiguration configuration,
            @NotNull org.springframework.util.MultiValueMap<String, String> form) {
        form.remove("client_id");
        form.remove("redirect_uri");
        form.remove("code_verifier");
        form.remove("client_secret");
        form.add("appid", configuration.clientId());
        if (configuration.clientSecret() != null) {
            form.add("secret", configuration.clientSecret());
        }
    }

    /** 微信 UserInfo 需要把 access_token 和 openid 放在查询参数。 */
    @Override
    public @NotNull String userInfoEndpoint(
            @NotNull FederatedProviderConfiguration configuration,
            @NotNull JsonNode token,
            @NotNull String endpoint) {
        return UriComponentsBuilder.fromUriString(endpoint)
                .queryParam("access_token", token.path("access_token").asText())
                .queryParam("openid", token.path("openid").asText())
                .build(true)
                .toUriString();
    }

    @Override
    public @NotNull FederatedProfile profile(
            @NotNull FederatedClaims claims,
            @NotNull FederatedProviderConfiguration configuration) {
        String unionId = claims.text("unionid");
        return new FederatedProfile(
                null,
                unionId == null ? claims.required("openid") : unionId,
                claims.text("nickname"),
                null,
                false,
                claims.text("headimgurl"));
    }
}
