package com.sca4d.storage.file.seed;

import com.sca4d.core.api.identity.SystemPrincipals;
import com.sca4d.core.api.storage.FileService;
import com.sca4d.core.api.storage.FileUploadIntent;
import com.sca4d.core.api.storage.FileUse;
import com.sca4d.core.api.storage.StoredFile;
import com.sca4d.core.spring.bootstrap.SeedResource;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/** 以 {@link SystemPrincipals#mainPrincipal()} 的身份上传随应用发布的文件。 */
public class SeedFiles {

    private static final Logger LOG = LoggerFactory.getLogger(SeedFiles.class);

    private final @NotNull FileService files;

    /**
     * @param files 保存文件的文件服务
     */
    public SeedFiles(@NotNull FileService files) {
        this.files = Objects.requireNonNull(files, "文件服务不能为空");
    }

    /**
     * 把种子资源上传为处于 {@link com.sca4d.core.api.storage.FileStatus#READY} 的文件。
     *
     * <p>调用方在写入业务对象的事务里用 {@link FileService#bind(long, FileUse)} 绑定文件。业务写入失败时文件保持
     * {@code READY}，超过保留期后由文件清理任务回收。系统身份必须已经发布，通常在启动步骤中调用。
     *
     * @param use 文件准备绑定的业务用途
     * @param content 文件内容；文件名、媒体类型和字节数取自资源本身
     * @return 已经上传完成、等待绑定的文件
     * @throws IOException 读取资源或写入存储失败时抛出
     * @throws IllegalStateException 系统身份尚未发布，或资源无法确定媒体类型时抛出
     */
    @CheckReturnValue
    public @NotNull StoredFile upload(@NotNull FileUse use, @NotNull SeedResource content) throws IOException {
        FileUploadIntent intent = new FileUploadIntent(
                use,
                content.filename(),
                content.contentType(),
                content.sizeBytes());
        StoredFile uploaded;
        try (InputStream stream = content.open()) {
            uploaded = files.upload(SystemPrincipals.mainPrincipal(), intent, stream);
        }
        LOG.debug(
                "种子文件已上传 | scene={} fileId={} sizeBytes={}",
                use.scene(),
                uploaded.fileId(),
                intent.sizeBytes());
        return uploaded;
    }
}
