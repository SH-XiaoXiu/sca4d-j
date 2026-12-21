package com.sca4d.core.api.storage;

import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.Objects;

/** 保存一次对象存储原生分片上传的服务端上下文。 */
public final class MultipartUpload {
    private final long fileId;
    private final String uploadId;
    private final StorageObject object;
    private final String contentType;
    private final long sizeBytes;
    private final Instant expiresAt;

    public MultipartUpload(
            long fileId,
            @NotNull String uploadId,
            @NotNull StorageObject object,
            @NotNull String contentType,
            long sizeBytes,
            @NotNull Instant expiresAt) {
        if (fileId <= 0) throw new IllegalArgumentException("文件标识必须为正数");
        this.fileId = fileId;
        this.uploadId = requireText(uploadId, "UploadId");
        this.object = Objects.requireNonNull(object, "分片对象不能为空");
        this.contentType = requireText(contentType, "Content-Type");
        if (sizeBytes <= 0) throw new IllegalArgumentException("文件字节数必须为正数");
        this.sizeBytes = sizeBytes;
        this.expiresAt = Objects.requireNonNull(expiresAt, "分片上传过期时间不能为空");
    }
    public long fileId() { return fileId; }
    public @NotNull String uploadId() { return uploadId; }
    public @NotNull StorageObject object() { return object; }
    public @NotNull String contentType() { return contentType; }
    public long sizeBytes() { return sizeBytes; }
    public @NotNull Instant expiresAt() { return expiresAt; }
    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + "不能为空");
        return value;
    }
}
