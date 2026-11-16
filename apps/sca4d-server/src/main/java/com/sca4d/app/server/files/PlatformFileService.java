package com.sca4d.app.server.files;

import com.sca4d.core.api.storage.FileAccessUrl;
import com.sca4d.core.api.storage.FileService;
import com.sca4d.iam.base.PlatformPrincipal;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** 执行示例 App 头像文件的上传完成和读取地址签发；申请上传由场景文件服务按头像场景规则完成。 */
@Service
public class PlatformFileService {
    private final @NotNull FileService files;

    /**
     * 创建使用公共文件服务的 App 文件服务。
     *
     * @param files 公共文件服务
     */
    public PlatformFileService(@NotNull FileService files) {
        this.files = Objects.requireNonNull(files, "文件服务不能为空");
    }

    /**
     * 确认当前 Platform Principal 上传的文件内容已经写入并转为可绑定状态。
     *
     * @param fileId 正数文件标识
     * @param uploader 当前 Platform Principal
     */
    public void completeUpload(long fileId, @NotNull PlatformPrincipal uploader) {
        files.completeUpload(fileId, Objects.requireNonNull(uploader, "上传 Principal 不能为空"));
    }

    /**
     * 为一组已经通过 App 权限检查的头像文件生成短期地址。
     *
     * @param fileIds 一至一百个去重后的正数文件标识
     * @return 与输入文件标识顺序对应的短期读取地址
     */
    @CheckReturnValue
    public @NotNull @Unmodifiable List<@NotNull FileAccessUrl> createAccessUrls(
            @NotNull Collection<@NotNull Long> fileIds) {
        return files.createAccessUrls(fileIds);
    }
}
