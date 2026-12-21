package com.sca4d.auth.facebook;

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

/** 验证 Facebook Graph API 资料字段映射。 */
class FacebookProviderDriverTest {

    @Test
    void mapsGraphProfile() throws Exception {
        FederatedProfile profile = new FacebookProviderDriver().profile(
                new FederatedClaims(
                        new ObjectMapper().readTree(
                                "{\"id\":\"fb-1\",\"name\":\"Ada\",\"email\":\"ada@example.com\","
                                        + "\"picture\":{\"data\":{\"url\":\"https://example.com/a.png\"}}}")),
                configuration());

        assertThat(profile.subject()).isEqualTo("fb-1");
        assertThat(profile.displayName()).isEqualTo("Ada");
        assertThat(profile.email()).isEqualTo("ada@example.com");
        assertThat(profile.avatarUrl()).isEqualTo("https://example.com/a.png");
    }

    private static FederatedProviderConfiguration configuration() {
        return new FederatedProviderConfiguration(
                FederatedProviderProtocol.OAUTH2,
                null,
                "client",
                null,
                "https://www.facebook.com/dialog/oauth",
                "https://graph.facebook.com/oauth/access_token",
                "https://graph.facebook.com/me",
                null,
                FederatedClientAuthentication.CLIENT_SECRET_POST,
                List.of("public_profile", "email"),
                Map.of(),
                Map.of(),
                FacebookProviderDriver.CODE);
    }
}
