package com.sca4d.app.server.platform;

import com.sca4d.app.server.service.PlatformUserProfileService;
import com.sca4d.core.api.bootstrap.BootstrapStepCode;
import com.sca4d.core.api.identity.AccountIdentifierType;
import com.sca4d.core.spring.bootstrap.Seed;
import com.sca4d.iam.base.PlatformIdentityService;
import com.sca4d.iam.base.PlatformPrincipal;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/**
 * 为默认 Platform Account 的每个启用 Principal 补齐示例 App 用户资料。
 *
 * <p>IAM 在启动步骤之前已经创建默认 Account，找不到该 Account 时没有需要补资料的 Principal。
 * 已经有资料的 Principal 保持不变，管理员改过的展示名称不会被还原。
 */
@Component
@ConditionalOnProperty(prefix = "sca4dj.iam.bootstrap", name = "enabled", havingValue = "true", matchIfMissing = true)
public final class PlatformUserProfileSeed extends Seed<PlatformPrincipal> {

    /** 步骤编码，需要排在本步骤之后的步骤用它声明依赖。 */
    public static final @NotNull BootstrapStepCode CODE = new BootstrapStepCode("APP:PLATFORM_USER_PROFILE");

    private final @NotNull PlatformIdentityService identities;

    private final @NotNull PlatformUserProfileService profiles;

    /** 默认 Account 的用户名，也是新资料的展示名称。 */
    private final @NotNull String username;

    /**
     * @param identities Platform 身份服务
     * @param profiles App 用户资料服务
     * @param username 配置项 {@code sca4dj.iam.bootstrap.username} 的值，缺省为 {@code admin}
     */
    public PlatformUserProfileSeed(
            @NotNull PlatformIdentityService identities,
            @NotNull PlatformUserProfileService profiles,
            @Value("${sca4dj.iam.bootstrap.username:admin}") @NotNull String username) {
        super(CODE);
        this.identities = Objects.requireNonNull(identities, "Platform 身份服务不能为空");
        this.profiles = Objects.requireNonNull(profiles, "Platform 用户资料服务不能为空");
        this.username = Objects.requireNonNull(username, "bootstrap 用户名不能为空");
    }

    @Override
    protected @NotNull List<@NotNull PlatformPrincipal> items() {
        return identities.resolvePlatformAccount(AccountIdentifierType.USERNAME, username)
                .map(account -> identities.activePrincipals(account.accountId()))
                .orElse(List.of());
    }

    @Override
    protected @NotNull String label(@NotNull PlatformPrincipal principal) {
        return String.valueOf(principal.principalId());
    }

    @Override
    protected boolean exists(@NotNull PlatformPrincipal principal) {
        return profiles.find(principal.principalId()).isPresent();
    }

    @Override
    protected void create(@NotNull PlatformPrincipal principal) {
        profiles.initialize(principal.principalId(), username);
    }
}
