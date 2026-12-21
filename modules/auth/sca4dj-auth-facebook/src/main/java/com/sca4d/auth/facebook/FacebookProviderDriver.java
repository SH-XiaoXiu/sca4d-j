package com.sca4d.auth.facebook;

import com.sca4d.auth.federation.FederatedClaims;
import com.sca4d.auth.federation.FederatedClientAuthentication;
import com.sca4d.auth.federation.FederatedErrorCode;
import com.sca4d.auth.federation.FederatedProfile;
import com.sca4d.auth.federation.FederatedProviderConfiguration;
import com.sca4d.auth.federation.FederatedProviderDriver;
import com.sca4d.auth.federation.FederatedProviderPreset;
import com.sca4d.auth.federation.FederatedProviderProtocol;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.name.code.TreeCode;
import org.jetbrains.annotations.NotNull;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/** 把 Facebook Graph API 用户资料转换为联邦资料。 */
public final class FacebookProviderDriver implements FederatedProviderDriver {

    /** Provider 配置选择本 Driver 时使用的编码。 */
    public static final TreeCode CODE = TreeCode.of("FACEBOOK");

    @Override
    public @NotNull TreeCode code() {
        return CODE;
    }

    @Override
    public @NotNull FederatedProviderPreset preset() {
        return new FederatedProviderPreset(
                FederatedProviderProtocol.OAUTH2,
                null,
                "https://www.facebook.com/dialog/oauth",
                "https://graph.facebook.com/oauth/access_token",
                "https://graph.facebook.com/me?fields=id,name,email,picture",
                null,
                FederatedClientAuthentication.CLIENT_SECRET_POST,
                java.util.List.of("public_profile", "email"),
                java.util.Map.of(),
                java.util.Map.of());
    }

    @Override
    public void validate(@NotNull FederatedProviderConfiguration configuration) {
        if (configuration.protocol() != FederatedProviderProtocol.OAUTH2) {
            throw new BusinessException(FederatedErrorCode.CONFIGURATION_INVALID);
        }
    }

    /** Facebook Graph API 使用 {@code id} 作为外部身份标识，头像地址位于嵌套 picture.data.url。 */
    @Override
    public @NotNull FederatedProfile profile(
            @NotNull FederatedClaims claims,
            @NotNull FederatedProviderConfiguration configuration) {
        return new FederatedProfile(
                null,
                claims.required("id"),
                claims.text("name"),
                claims.text("email"),
                false,
                claims.text("picture.data.url"));
    }

    @Override
    public void revoke(
            @NotNull FederatedProviderConfiguration configuration,
            @NotNull String accessToken,
            @NotNull RestClient restClient) {
        restClient.delete()
                .uri(
                        UriComponentsBuilder.fromUriString("https://graph.facebook.com/me/permissions")
                                .queryParam("access_token", accessToken)
                                .build(true)
                                .toUri())
                .retrieve()
                .toBodilessEntity();
    }
}
