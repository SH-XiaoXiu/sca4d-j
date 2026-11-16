package com.sca4d.storage.file.scene;

import com.sca4d.core.api.call.Call;
import com.sca4d.core.api.error.CoreErrorCode;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.identity.Principal;
import com.sca4d.core.api.storage.FileAccessUrl;
import com.sca4d.core.api.storage.FileErrorCode;
import com.sca4d.core.api.storage.FileService;
import com.sca4d.core.api.storage.FileUpload;
import com.sca4d.core.api.storage.FileUploadIntent;
import com.sca4d.core.api.storage.FileUse;
import com.sca4d.core.api.storage.StoredFile;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 按场景规则申请文件上传、确认上传完成和换取读取地址。
 *
 * <p>本类只做所有场景相同的事：由规则签发上传许可，检查媒体类型和大小，调用 {@link FileService} 创建文件记录。
 * 文件内容由客户端直传对象存储，服务端不经手文件字节。业务差异全部在 {@link FileSceneRule} 里。
 */
public class FileSceneService {

    private static final Logger LOG = LoggerFactory.getLogger(FileSceneService.class);

    private final @NotNull FileService files;

    private final @NotNull FileSceneRegistry registry;

    /**
     * 创建场景文件服务。
     *
     * @param files 文件服务，创建文件记录、确认上传和签发读取地址时使用
     * @param registry 场景规则注册表
     */
    public FileSceneService(@NotNull FileService files, @NotNull FileSceneRegistry registry) {
        this.files = Objects.requireNonNull(files, "文件服务不能为空");
        this.registry = Objects.requireNonNull(registry, "文件场景注册表不能为空");
    }

    /**
     * 为当前调用的 Principal 申请某个场景的上传。
     *
     * @param call 已完成认证和主体选择的调用，当前 Principal 是文件记录的上传者
     * @param scene 场景编码，决定签发许可和校验的规则
     * @param target 申请里声明的目标；场景不需要目标时为空
     * @param filename 客户端本地的原始文件名
     * @param contentType 客户端声明的媒体类型，忽略首尾空白和大小写
     * @param sizeBytes 文件字节数
     * @return 客户端必须原样执行的上传请求
     * @throws BusinessException 场景不存在，或媒体类型不在场景允许范围、大小不是正数或超过场景上限时抛出
     *     {@link FileErrorCode#INVALID}，此时不创建文件记录；当前身份不能为该场景或目标上传时由规则抛出权限不足
     */
    @CheckReturnValue
    public @NotNull FileUpload createUpload(
            @NotNull Call call,
            @NotNull String scene,
            @Nullable String target,
            @NotNull String filename,
            @NotNull String contentType,
            long sizeBytes) {
        Principal uploader = requirePrincipal(call);
        FileSceneRule rule = registry.rule(scene);

        // 先由应用的规则签发许可，没有资格的申请者不必知道场景的类型和大小要求。
        FileUse use = rule.grant(call, target);
        if (!scene.equals(use.scene())) {
            throw new IllegalStateException("场景规则签发了其他场景的用途: " + scene + " -> " + use.scene());
        }

        // 许可通过后校验类型和大小，不合格时不创建文件记录；类型规范化为小写后再交给文件服务保存。
        String type = contentType.trim().toLowerCase(Locale.ROOT);
        if (!rule.contentTypes().contains(type) || sizeBytes <= 0 || sizeBytes > rule.maxBytes()) {
            LOG.debug("上传申请被拒绝 | scene={} contentType={} sizeBytes={}", scene, type, sizeBytes);
            throw new BusinessException(FileErrorCode.INVALID);
        }
        FileUpload upload = files.createUpload(uploader, new FileUploadIntent(use, filename, type, sizeBytes));
        LOG.info("文件上传已申请 | scene={} principalId={} fileId={}", scene, uploader.principalId(), upload.fileId());
        return upload;
    }

    /**
     * 确认当前调用的 Principal 申请的文件已经上传完成。确认与场景无关，文件服务只要求确认者就是申请者。
     *
     * @param call 已完成认证和主体选择的调用
     * @param fileId 文件主键，必须是当前 Principal 申请的文件
     * @return 转为可绑定状态的文件
     * @throws BusinessException 文件不存在、不是当前 Principal 申请的，或状态不允许时抛出
     */
    public @NotNull StoredFile completeUpload(@NotNull Call call, long fileId) {
        Principal uploader = requirePrincipal(call);
        StoredFile file = files.completeUpload(fileId, uploader);
        LOG.info("文件上传已完成 | principalId={} fileId={}", uploader.principalId(), fileId);
        return file;
    }

    /**
     * 列出当前调用可以申请的场景规则。
     *
     * @param call 已完成认证和主体选择的调用
     * @return 按声明顺序排列的规则；当前身份不能申请的场景不在其中
     */
    @CheckReturnValue
    public @NotNull @Unmodifiable List<@NotNull FileSceneRule> scenes(@NotNull Call call) {
        requirePrincipal(call);
        return registry.rules().stream().filter(rule -> rule.appliesTo(call)).toList();
    }

    /**
     * 按文件的上传场景交给对应规则判断，通过后换取读取地址。
     *
     * @param call 已完成认证和主体选择的调用
     * @param fileId 文件主键
     * @return 短期读取地址，到期后需要重新换取
     * @throws BusinessException 文件不存在、场景没有规则或规则不允许读取时统一抛出 {@link FileErrorCode#NOT_FOUND}
     */
    @CheckReturnValue
    public @NotNull FileAccessUrl access(@NotNull Call call, long fileId) {
        requirePrincipal(call);
        StoredFile file = files.loadById(fileId);
        FileSceneRule rule = registry.ruleOf(file.use().scene());
        if (!rule.mayRead(call, file)) {
            LOG.debug("文件读取被拒绝 | scene={} fileId={}", rule.scene(), fileId);
            throw new BusinessException(FileErrorCode.NOT_FOUND);
        }
        return files.createAccessUrls(List.of(fileId)).getFirst();
    }

    /** 取得调用当前选定的 Principal，没有时说明调用尚未完成主体选择，按权限不足处理。 */
    private static @NotNull Principal requirePrincipal(@NotNull Call call) {
        return Objects.requireNonNull(call, "调用不能为空")
                .principal()
                .orElseThrow(() -> new BusinessException(CoreErrorCode.PERMISSION_DENIED));
    }
}
