package com.sca4d.app.server.platform;

import com.sca4d.app.server.service.PlatformUserProfileService;
import com.sca4d.core.api.bootstrap.BootstrapStepCode;
import com.sca4d.core.api.identity.AccountIdentifierType;
import com.sca4d.core.api.storage.StoredFile;
import com.sca4d.core.spring.bootstrap.Seed;
import com.sca4d.core.spring.bootstrap.SeedResource;
import com.sca4d.iam.base.PlatformIdentityService;
import com.sca4d.iam.base.PlatformPrincipal;
import com.sca4d.storage.file.seed.SeedFiles;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 为默认 Platform Account 的每个启用 Principal 设置随应用发布的默认头像。
 *
 * <p>头像文件是 {@code seed/platform/default-avatar.png}。已经有头像的资料保持不变，用户换掉默认头像后不会被还原。
 */
@Component
@ConditionalOnProperty(prefix = "sca4dj.iam.bootstrap", name = "enabled", havingValue = "true", matchIfMissing = true)
public final class PlatformDefaultAvatarSeed extends Seed<PlatformPrincipal> {

    /** 默认头像相对 {@code seed/} 的路径，格式和大小需要满足头像上传场景的限制。 */
    private static final String AVATAR = "platform/default-avatar.png";

    /** 步骤编码。 */
    public static final @NotNull BootstrapStepCode CODE = new BootstrapStepCode("APP:PLATFORM_DEFAULT_AVATAR");

    private final @NotNull PlatformIdentityService identities;

    private final @NotNull PlatformUserProfileService profiles;

    private final @NotNull SeedFiles seedFiles;

    /** 默认 Account 的用户名。 */
    private final @NotNull String username;

    /**
     * @param identities Platform 身份服务
     * @param profiles App 用户资料服务
     * @param seedFiles 上传随应用发布的文件
     * @param username 配置项 {@code sca4dj.iam.bootstrap.username} 的值，缺省为 {@code admin}
     */
    public PlatformDefaultAvatarSeed(
            @NotNull PlatformIdentityService identities,
            @NotNull PlatformUserProfileService profiles,
            @NotNull SeedFiles seedFiles,
            @Value("${sca4dj.iam.bootstrap.username:admin}") @NotNull String username) {
        super(CODE);
        this.identities = Objects.requireNonNull(identities, "Platform 身份服务不能为空");
        this.profiles = Objects.requireNonNull(profiles, "Platform 用户资料服务不能为空");
        this.seedFiles = Objects.requireNonNull(seedFiles, "种子文件上传入口不能为空");
        this.username = Objects.requireNonNull(username, "bootstrap 用户名不能为空");
    }

    /** @return 资料必须先由 {@link PlatformUserProfileSeed} 写入，头像才有可以绑定的目标 */
    @Override
    public @NotNull Set<@NotNull BootstrapStepCode> after() {
        return Set.of(PlatformUserProfileSeed.CODE);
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
        return profiles.loadByPrincipalId(principal.principalId()).avatarFileId() != null;
    }

    /**
     * 上传默认头像并绑定到资料。
     *
     * <p>文件先上传、再在资料服务的事务里绑定；绑定失败时文件保持 {@code READY}，由文件清理任务回收。
     */
    @Override
    protected void create(@NotNull PlatformPrincipal principal) throws IOException {
        StoredFile avatar = seedFiles.upload(
                PlatformUserProfileService.avatarUse(principal.principalId()),
                SeedResource.classpath(AVATAR));
        profiles.initializeAvatar(principal.principalId(), avatar.fileId());
    }
}
