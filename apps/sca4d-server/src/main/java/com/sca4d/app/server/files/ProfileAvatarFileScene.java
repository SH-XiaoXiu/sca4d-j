package com.sca4d.app.server.files;

import com.sca4d.app.server.entity.PlatformUserProfile;
import com.sca4d.app.server.service.PlatformUserProfileService;
import com.sca4d.core.api.call.Call;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.permission.Operation;
import com.sca4d.core.api.resource.Resource;
import com.sca4d.core.api.storage.FileErrorCode;
import com.sca4d.core.api.storage.FileUse;
import com.sca4d.core.api.storage.StoredFile;
import com.sca4d.iam.base.rbac.PlatformOperations;
import com.sca4d.storage.file.scene.FileSceneRule;
import com.sca4d.storage.file.scene.ImageSpec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/**
 * Platform 用户头像的上传场景：目标是 Platform 用户资料，允许 JPEG、PNG 和 WebP，最大 5 MiB。
 *
 * <p>示例应用的 {@code FileController} 在申请上传前已经用 {@code @RequirePermission} 检查调用方能否修改目标用户资料，
 * 所以 {@link #grant} 只负责确定文件用途，不重复判断写权限；读取权限由 {@link #mayRead} 判断。
 */
@Component
public class ProfileAvatarFileScene implements FileSceneRule {

    private static final long MAX_BYTES = 5L * 1024 * 1024;

    private static final Set<String> CONTENT_TYPES = Set.of("image/jpeg", "image/png", "image/webp");

    private static final ImageSpec IMAGE = new ImageSpec(512, 85);

    /** 创建无状态的头像场景规则。 */
    public ProfileAvatarFileScene() {
    }

    /** @return {@link PlatformUserProfileService#PROFILE_AVATAR} */
    @Override
    public @NotNull String scene() {
        return PlatformUserProfileService.PROFILE_AVATAR;
    }

    /** @return 当前调用已经选定 Platform Principal 时为 {@code true} */
    @Override
    public boolean appliesTo(@NotNull Call call) {
        return call.principal().isPresent();
    }

    /**
     * 确定头像文件绑定的目标用户资料。
     *
     * @param call 当前调用
     * @param target 目标 Platform 用户资料的 Principal 标识，必须是正整数
     * @return 场景加目标 Platform 用户资料的用途
     * @throws BusinessException 目标不是正整数时抛出 {@link FileErrorCode#INVALID}
     */
    @Override
    public @NotNull FileUse grant(@NotNull Call call, @Nullable String target) {
        long principalId;
        try {
            principalId = Long.parseLong(target == null ? "" : target);
        } catch (NumberFormatException exception) {
            throw new BusinessException(FileErrorCode.INVALID);
        }
        if (principalId <= 0) {
            throw new BusinessException(FileErrorCode.INVALID);
        }
        return new FileUse(scene(), new Resource.Ref(PlatformUserProfile.RESOURCE_TYPE, Long.toString(principalId)));
    }

    /** @return JPEG、PNG 和 WebP */
    @Override
    public @NotNull Set<@NotNull String> contentTypes() {
        return CONTENT_TYPES;
    }

    /** @return 5 MiB */
    @Override
    public long maxBytes() {
        return MAX_BYTES;
    }

    /**
     * 本人或有账号读取权限的 Platform 身份可以读取头像，不要求当前 Principal 是文件的上传者。
     *
     * @param call 当前调用，必须带有当前 Platform Principal
     * @param file 头像文件记录
     * @return 目标用户资料是当前 Principal 自己的，或调用方持有账号读取 Operation 时为 {@code true}
     */
    @Override
    public boolean mayRead(@NotNull Call call, @NotNull StoredFile file) {
        // 目标必须是 Platform 用户资料，且资料标识能还原为 Platform Principal 标识。
        if (!PlatformUserProfile.RESOURCE_TYPE.equals(file.use().target().type())) {
            return false;
        }
        long targetPrincipalId;
        try {
            targetPrincipalId = Long.parseLong(file.use().target().id());
        } catch (NumberFormatException exception) {
            return false;
        }
        if (targetPrincipalId <= 0) {
            return false;
        }

        // 读取头像只检查目标资料范围：本人，或持有账号读取权限的管理员。
        long currentPrincipalId = call.principal().orElseThrow().principalId();
        return targetPrincipalId == currentPrincipalId
                || call.grants(new Operation(PlatformOperations.ACCOUNTS_READ));
    }

    /** @return 客户端压缩头像的目标规格 */
    @Override
    public @NotNull Optional<ImageSpec> image() {
        return Optional.of(IMAGE);
    }
}
