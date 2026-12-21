package com.sca4d.core.api.storage;

import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.List;

/** 提供对象存储原生 Multipart Upload 的客户端直传能力。 */
public interface MultipartFileStorage {
    /** 创建一个未完成的分片上传。 */
    @NotNull MultipartUpload createMultipartUpload(
            long fileId,
            @NotNull StorageObject object,
            @NotNull String contentType,
            long sizeBytes,
            @NotNull Instant expiresAt);

    /** 为指定分片生成客户端直传地址。 */
    @NotNull StorageUpload preparePartUpload(
            @NotNull MultipartUpload upload,
            int partNumber,
            @NotNull Instant expiresAt);

    /** 读取对象存储已经接收的分片及其 ETag。 */
    @NotNull List<MultipartPart> listUploadedParts(@NotNull MultipartUpload upload);

    /** 使用客户端提交的 ETag 完成合并。 */
    void completeMultipartUpload(@NotNull MultipartUpload upload, @NotNull List<MultipartPart> parts);

    /** 中止未完成的分片上传并释放对象存储中的临时分片。 */
    void abortMultipartUpload(@NotNull MultipartUpload upload);
}
