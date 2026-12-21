package com.sca4d.core.api.storage;

import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.List;

/** 提供对象存储原生 Multipart Upload 的客户端直传能力。 */
public interface MultipartFileStorage {
    /** 创建一个未完成的分片上传；调用方负责持久化返回的 UploadId。 */
    @NotNull
    MultipartUpload createMultipartUpload(
            long fileId,
            @NotNull StorageObject object,
            @NotNull String contentType,
            long sizeBytes,
            @NotNull Instant expiresAt);

    /** 为指定分片生成客户端直传地址；对象位置由文件服务从服务端记录传入。 */
    @NotNull
    StorageUpload preparePartUpload(
            @NotNull MultipartUpload upload,
            @NotNull StorageObject object,
            int partNumber,
            @NotNull Instant expiresAt);

    /** 读取对象存储已经接收的分片及其 ETag；读取失败时抛出存储异常。 */
    @NotNull
    List<MultipartPart> listUploadedParts(
            @NotNull MultipartUpload upload,
            @NotNull StorageObject object);

    /** 使用客户端提交的 ETag 完成合并；重复完成是否幂等由实现和文件服务共同保证。 */
    void completeMultipartUpload(
            @NotNull MultipartUpload upload,
            @NotNull StorageObject object,
            @NotNull List<MultipartPart> parts);

    /** 中止未完成的分片上传并释放对象存储中的临时分片；重复中止应按实现契约处理。 */
    void abortMultipartUpload(@NotNull MultipartUpload upload, @NotNull StorageObject object);
}
