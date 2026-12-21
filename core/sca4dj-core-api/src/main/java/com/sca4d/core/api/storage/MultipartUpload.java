package com.sca4d.core.api.storage;

import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.Objects;

/** 保存一次原生分片上传的业务上下文，不暴露对象存储容器和对象键。 */
public final class MultipartUpload {
    private final Instant expiresAt;

    private final String contentType;

    private final String uploadId;

    private final long fileId;

    private final long sizeBytes;

    /**
     * 创建分片上传上下文。
     *
     * @param fileId 文件记录标识
     * @param uploadId 对象存储返回的原生 UploadId，仅由服务端存储适配器使用
     * @param contentType 上传申请声明的媒体类型
     * @param sizeBytes 上传申请声明的总字节数
     * @param expiresAt 上传上下文过期时间
     */
    public MultipartUpload(
            long fileId,
            @NotNull String uploadId,
            @NotNull String contentType,
            long sizeBytes,
            @NotNull Instant expiresAt) {
        if (fileId <= 0) {
            throw new IllegalArgumentException("文件标识必须为正数");
        }
        this.fileId = fileId;
        this.uploadId = requireText(uploadId, "UploadId");
        this.contentType = requireText(contentType, "Content-Type");
        if (sizeBytes <= 0) {
            throw new IllegalArgumentException("文件字节数必须为正数");
        }
        this.sizeBytes = sizeBytes;
        this.expiresAt = Objects.requireNonNull(expiresAt, "分片上传过期时间不能为空");
    }

    public long fileId() {
        return fileId;
    }

    public @NotNull String uploadId() {
        return uploadId;
    }

    public @NotNull String contentType() {
        return contentType;
    }

    public long sizeBytes() {
        return sizeBytes;
    }

    public @NotNull Instant expiresAt() {
        return expiresAt;
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + "不能为空");
        }
        return value;
    }
}
