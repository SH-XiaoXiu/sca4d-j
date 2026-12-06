package com.sca4d.storage.file.scene;

import com.sca4d.core.api.call.Call;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.permission.Action;
import com.sca4d.core.api.permission.Permission;
import com.sca4d.core.api.permission.PermissionDecision;
import com.sca4d.core.api.permission.PermissionPolicy;
import com.sca4d.core.api.resource.Resource;
import com.sca4d.core.api.storage.FileErrorCode;
import com.sca4d.core.api.storage.FileService;
import com.sca4d.core.api.storage.StoredFile;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * 按文件记录里的用途场景判断文件资源的读取和写入权限。
 *
 * <p>读取交给场景规则的 {@link FileSceneRule#mayRead}；写入只用于确认上传完成，要求当前 Principal 就是申请上传的
 * Principal，目标资源的权限已经在申请上传时由规则签发许可时判断。读取被拒绝时一律抛出「文件不存在」，
 * 不让调用方区分文件不存在、场景没有规则还是无权读取。
 */
public class FileScenePermissionPolicy implements PermissionPolicy {

    private final @NotNull FileService files;

    private final @NotNull FileSceneRegistry registry;

    /**
     * 创建场景文件权限策略。
     *
     * @param files 文件服务，用来读取文件记录
     * @param registry 场景规则注册表
     */
    public FileScenePermissionPolicy(@NotNull FileService files, @NotNull FileSceneRegistry registry) {
        this.files = Objects.requireNonNull(files, "文件服务不能为空");
        this.registry = Objects.requireNonNull(registry, "文件场景注册表不能为空");
    }

    /**
     * 判断本策略是否负责该资源。
     *
     * @param resource 待检查的资源
     * @return 资源类型是已保存文件时为 {@code true}
     */
    @Override
    public boolean supports(@NotNull Resource resource) {
        return StoredFile.RESOURCE_TYPE.equals(resource.type());
    }

    /**
     * 按文件的场景判断权限。
     *
     * @param call 已完成认证和主体选择的调用
     * @param permission 目标文件和 {@code READ} 或 {@code WRITE} 动作，资源标识必须是正数形式的文件主键
     * @return 允许时返回允许；{@code WRITE} 不满足条件时返回拒绝
     * @throws BusinessException {@code READ} 检查不满足条件时抛出 {@link FileErrorCode#NOT_FOUND}
     */
    @Override
    public @NotNull PermissionDecision decide(@NotNull Call call, @NotNull Permission permission) {
        // 先排除非读写动作，再确认文件主键是正整数，不合法时不读取文件记录。
        boolean read = Action.READ.equals(permission.action());
        if (!read && !Action.WRITE.equals(permission.action())) {
            return PermissionDecision.deny("文件权限只支持读取和写入动作");
        }
        long fileId;
        try {
            fileId = Long.parseLong(permission.resource().id());
        } catch (NumberFormatException exception) {
            return denied(read, "文件资源标识不是有效的数字");
        }
        if (fileId <= 0) {
            return denied(read, "文件资源标识不是正数");
        }

        // 读取文件记录，场景没有规则的文件不放行，也不暴露文件存在与否。
        StoredFile file = files.loadById(fileId);
        FileSceneRule rule;
        try {
            rule = registry.ruleOf(file.use().scene());
        } catch (BusinessException exception) {
            return denied(read, "文件的场景没有规则");
        }
        if (read) {
            return rule.mayRead(call, file) ? PermissionDecision.allow() : denied(true, "当前身份不能读取目标文件");
        }
        boolean uploader = call.principal()
                .map(principal -> principal.principalId() == file.uploaderPrincipalId())
                .orElse(false);
        return uploader ? PermissionDecision.allow() : PermissionDecision.deny("当前身份不是文件的上传者");
    }

    /** 读取动作统一隐藏文件状态、场景和权限原因；写入动作返回带原因的拒绝。 */
    private static @NotNull PermissionDecision denied(boolean read, @NotNull String reason) {
        if (read) {
            throw new BusinessException(FileErrorCode.NOT_FOUND);
        }
        return PermissionDecision.deny(reason);
    }
}
