package com.sca4d.auth.federation;

import com.sca4d.core.api.name.code.TreeCode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Driver 提供的 Provider 初始协议配置，不包含 clientId、clientSecret 和启停状态。 */
public final class FederatedProviderPreset {

    private final FederatedClientAuthentication clientAuthentication;

    private final FederatedProviderProtocol protocol;

    private final List<String> scopes;

    private final Map<String, String> authorizationParameters;

    private final Map<String, String> profileMapping;

    private final String authorizationEndpoint;

    private final String issuer;

    private final String jwksEndpoint;

    private final String tokenEndpoint;

    private final String userInfoEndpoint;

    /**
     * 创建 Driver 的协议初始值。
     *
     * @param protocol Provider 协议
     * @param issuer OIDC issuer，OAuth2 可以为空
     * @param authorizationEndpoint OAuth2 授权端点，OIDC Discovery 模式可以为空
     * @param tokenEndpoint OAuth2 Token 端点，OIDC Discovery 模式可以为空
     * @param userInfoEndpoint UserInfo 端点，OIDC Discovery 可以为空
     * @param jwksEndpoint OIDC JWKS 端点，OAuth2 可以为空
     * @param clientAuthentication Token 端点 Client 认证方式
     * @param scopes 默认 scope
     * @param profileMapping OAuth2 资料字段映射
     * @param authorizationParameters 默认授权参数
     */
    public FederatedProviderPreset(
            @NotNull FederatedProviderProtocol protocol,
            @Nullable String issuer,
            @Nullable String authorizationEndpoint,
            @Nullable String tokenEndpoint,
            @Nullable String userInfoEndpoint,
            @Nullable String jwksEndpoint,
            @NotNull FederatedClientAuthentication clientAuthentication,
            @Nullable List<String> scopes,
            @Nullable Map<String, String> profileMapping,
            @Nullable Map<String, String> authorizationParameters) {
        this.protocol = Objects.requireNonNull(protocol, "Provider 协议不能为空");
        this.issuer = clean(issuer);
        this.authorizationEndpoint = clean(authorizationEndpoint);
        this.tokenEndpoint = clean(tokenEndpoint);
        this.userInfoEndpoint = clean(userInfoEndpoint);
        this.jwksEndpoint = clean(jwksEndpoint);
        this.clientAuthentication = Objects.requireNonNull(clientAuthentication, "Client 认证方式不能为空");
        this.scopes = scopes == null ? List.of() : List.copyOf(scopes);
        this.profileMapping = profileMapping == null ? Map.of() : Map.copyOf(profileMapping);
        this.authorizationParameters = authorizationParameters == null ? Map.of() : Map.copyOf(authorizationParameters);
    }

    /**
     * 使用此预设和应用提供的凭据创建协议配置。
     *
     * @param clientId Provider 分配的 Client ID
     * @param clientSecret Provider Secret 或 Driver 生成签名材料，敏感值只在调用期间存在
     * @param driver 使用本预设的 Driver 编码
     * @return 可交给 Provider 校验和持久化的协议配置
     */
    public @NotNull FederatedProviderConfiguration configuration(
            @NotNull String clientId,
            @Nullable String clientSecret,
            @NotNull TreeCode driver) {
        return new FederatedProviderConfiguration(
                protocol,
                issuer,
                clientId,
                clientSecret,
                authorizationEndpoint,
                tokenEndpoint,
                userInfoEndpoint,
                jwksEndpoint,
                clientAuthentication,
                scopes,
                profileMapping,
                authorizationParameters,
                driver);
    }

    /** @return Provider 协议 */
    public @NotNull FederatedProviderProtocol protocol() {
        return protocol;
    }

    /** @return issuer，OAuth2 预设为空 */
    public @Nullable String issuer() {
        return issuer;
    }

    /** @return 授权端点 */
    public @Nullable String authorizationEndpoint() {
        return authorizationEndpoint;
    }

    /** @return Token 端点 */
    public @Nullable String tokenEndpoint() {
        return tokenEndpoint;
    }

    /** @return UserInfo 端点 */
    public @Nullable String userInfoEndpoint() {
        return userInfoEndpoint;
    }

    /** @return JWKS 端点 */
    public @Nullable String jwksEndpoint() {
        return jwksEndpoint;
    }

    /** @return Token 端点 Client 认证方式 */
    public @NotNull FederatedClientAuthentication clientAuthentication() {
        return clientAuthentication;
    }

    /** @return 默认 scope */
    public @NotNull List<String> scopes() {
        return scopes;
    }

    /** @return OAuth2 Profile 映射 */
    public @NotNull Map<String, String> profileMapping() {
        return profileMapping;
    }

    /** @return 默认授权参数 */
    public @NotNull Map<String, String> authorizationParameters() {
        return authorizationParameters;
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
