package com.sca4d.core.api.storage;

import org.jetbrains.annotations.NotNull;

/** 客户端上传成功后返回的分片序号和 ETag。 */
public final class MultipartPart {
    private final String etag;

    private final int partNumber;

    private final long sizeBytes;

    public MultipartPart(int partNumber, @NotNull String etag, long sizeBytes) {
        if (partNumber <= 0) {
            throw new IllegalArgumentException("分片序号必须为正数");
        }
        if (sizeBytes <= 0) {
            throw new IllegalArgumentException("分片字节数必须为正数");
        }
        if (etag.isBlank()) {
            throw new IllegalArgumentException("分片 ETag 不能为空");
        }
        this.partNumber = partNumber;
        this.etag = etag;
        this.sizeBytes = sizeBytes;
    }

    public int partNumber() {
        return partNumber;
    }

    public @NotNull String etag() {
        return etag;
    }

    public long sizeBytes() {
        return sizeBytes;
    }
}
