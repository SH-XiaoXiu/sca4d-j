package com.sca4d.auth.federation;

import com.fasterxml.jackson.databind.JsonNode;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.name.code.TreeCode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/**
 * 把一类外部 Provider 返回的 claims 转换为 {@link FederatedProfile}。
 *
 * <p>Driver 由可选认证模块以 Spring Bean 提供，按 {@link #code()} 登记到
 * {@link FederatedProviderDriverRegistry}。Provider 的协议配置通过
 * {@link FederatedProviderConfiguration#driver()} 选择 Driver；没有选择 Driver 的 Provider 使用标准
 * OIDC claims 或 {@code profileMapping}。
 */
public interface FederatedProviderDriver {

    /**
     * 返回登记和 Provider 配置使用的 Driver 编码，例如 {@code GOOGLE}。
     *
     * @return 不含通配节点、冒号文本不超过 64 个字符的编码
     */
    @NotNull
    TreeCode code();

    /**
     * 返回 Provider 初始协议配置。
     *
     * <p>预设只包含协议端点、认证方式、scope 和字段映射。应用仍必须提供 clientId、Secret、Provider 展示信息和启停状态。
     * 返回 null 表示 Driver 没有可复用的固定预设。
     *
     * @return 可选的协议初始配置
     */
    default @Nullable FederatedProviderPreset preset() {
        return null;
    }

    /**
     * 校验 Driver 专属的协议约束。
     *
     * @param configuration 待校验的 Provider 协议配置
     * @throws BusinessException 配置不适合当前 Driver 时抛出 CONFIGURATION_INVALID
     */
    default void validate(@NotNull FederatedProviderConfiguration configuration) {
    }

    /**
     * 返回授权请求使用的 scope，Driver 可以为固定协议提供默认值。
     *
     * @param configuration 当前 Provider 协议配置
     * @return 不含空文本的 scope 列表
     */
    default @NotNull List<String> authorizationScopes(@NotNull FederatedProviderConfiguration configuration) {
        return configuration.scopes();
    }

    /**
     * 修改授权请求参数，调用时已经放入标准参数和用户配置的附加参数。
     *
     * <p>修改会直接作用于当前授权地址。Driver 可以替换非标准参数名，也可以删除当前 Provider 不接受的 PKCE 参数。
     * 不应重新写入 state、redirect_uri 或 nonce 的安全值。
     *
     * @param configuration 当前 Provider 协议配置
     * @param parameters 待发送的查询参数
     */
    default void customizeAuthorizationParameters(
            @NotNull FederatedProviderConfiguration configuration,
            @NotNull Map<String, String> parameters) {
    }

    /**
     * 修改 Token 交换表单，调用时已经放入标准授权码、redirect_uri、client_id 和 PKCE 参数。
     *
     * <p>修改会直接作用于当前请求。Driver 可以替换 client_id、client_secret 参数名，或删除 Provider 不接受的字段。
     *
     * @param configuration 当前 Provider 协议配置
     * @param form 待发送的表单参数
     */
    default void customizeTokenRequest(
            @NotNull FederatedProviderConfiguration configuration,
            @NotNull MultiValueMap<String, String> form) {
    }

    /**
     * 修改 UserInfo 地址，适用于需要把访问令牌或用户标识放在查询参数中的 Provider。
     *
     * @param configuration 当前 Provider 协议配置
     * @param token Token 端点返回的 JSON，不包含长期凭据
     * @param endpoint 配置中的 UserInfo 地址
     * @return 实际读取资料的地址
     */
    default @NotNull String userInfoEndpoint(
            @NotNull FederatedProviderConfiguration configuration,
            @NotNull JsonNode token,
            @NotNull String endpoint) {
        return endpoint;
    }

    /**
     * 返回 Driver 约定的 callback 传递模式。
     *
     * @param configuration 当前 Provider 协议配置
     * @return HTTP 层应读取的 callback 参数模式
     */
    default @NotNull FederatedCallbackMode callbackMode(
            @NotNull FederatedProviderConfiguration configuration) {
        return "form_post".equalsIgnoreCase(configuration.authorizationParameters().get("response_mode"))
                ? FederatedCallbackMode.FORM_POST
                : FederatedCallbackMode.QUERY;
    }

    /**
     * 撤销外部访问令牌。
     *
     * <p>方法只使用当前调用传入的令牌，不保存令牌。Provider 不支持撤销或凭据无效时抛出配置或上游异常。
     * 是否幂等由 Provider 的撤销接口决定，重复调用不得在本地重复创建状态。
     *
     * @param configuration 当前 Provider 协议配置
     * @param accessToken 需要撤销的短期访问令牌
     * @param restClient 由联邦认证核心提供的 HTTP 客户端
     * @throws BusinessException Provider 不支持撤销时抛出 CONFIGURATION_INVALID
     */
    default void revoke(
            @NotNull FederatedProviderConfiguration configuration,
            @NotNull String accessToken,
            @NotNull RestClient restClient) {
        throw new BusinessException(FederatedErrorCode.CONFIGURATION_INVALID);
    }

    /**
     * 校验并转换 claims。
     *
     * @param claims 已完成协议校验的 claims
     * @param configuration 当前 Provider 的协议配置，提供 issuer 和附加授权参数
     * @return 不包含 Token 的外部资料
     * @throws BusinessException claims 不满足 Provider 配置的限制时抛出
     */
    @NotNull
    FederatedProfile profile(@NotNull FederatedClaims claims, @NotNull FederatedProviderConfiguration configuration);

    /**
     * 签发 Token 端点使用的 client_secret。仅 {@link FederatedClientAuthentication#CLIENT_SECRET_SIGNED_JWT} 的 Provider 调用，
     * 每次授权码交换调用一次。
     *
     * @param configuration 当前 Provider 的协议配置，其中 {@code clientSecret()} 是解密后的签名材料
     * @return 发送给 Token 端点的 client_secret 文本
     * @throws BusinessException Driver 不签发 client_secret，或签名材料无效时抛出 {@link FederatedErrorCode#CONFIGURATION_INVALID}
     */
    default @NotNull String clientSecret(@NotNull FederatedProviderConfiguration configuration) {
        throw new BusinessException(FederatedErrorCode.CONFIGURATION_INVALID);
    }
}
