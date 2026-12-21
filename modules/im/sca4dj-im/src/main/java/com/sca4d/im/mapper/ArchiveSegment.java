package com.sca4d.im.mapper;

import org.jetbrains.annotations.NotNull;

import java.time.Instant;

/**
 * 固定范围的消息归档段及其存储凭据。
 *
 * <p>{@code firstSeq} 到 {@code lastSeq} 必须连续覆盖 {@code messageCount} 条消息。WRITING 段表示对象尚未完成校验，
 * READY 段才可以用于导出。对象写入失败时保留段记录，清理任务根据 {@code archivedAt} 删除对象和目录。
 */
public class ArchiveSegment {
    private final @NotNull Instant archivedAt;

    private final @NotNull Instant cutoff;

    private final @NotNull String backendId;

    private final @NotNull String container;

    private final @NotNull String objectKey;

    private final @NotNull String sha256;

    private final int formatVersion;

    private final int messageCount;

    private final long conversationId;

    private final long firstSeq;

    private final long lastSeq;

    private final long sizeBytes;

    /**
     * 创建归档段快照。
     *
     * @param conversationId 会话标识
     * @param firstSeq 段首消息序号，包含该消息
     * @param lastSeq 段末消息序号，包含该消息
     * @param messageCount 段内消息数量，必须等于末序号减首序号加一
     * @param sizeBytes 已校验对象字节数，领取阶段为 0
     * @param sha256 已校验对象摘要，领取阶段为空文本
     * @param formatVersion 归档 JSON 格式版本
     * @param archivedAt 归档段创建时间和清理超时起算时间
     * @param cutoff 本段使用的消息发送时间截止值
     * @param backendId 写入对象的 FileStorage 后端标识
     * @param container 对象所在私有容器
     * @param objectKey 容器内对象键
     */
    public ArchiveSegment(
            long conversationId,
            long firstSeq,
            long lastSeq,
            int messageCount,
            long sizeBytes,
            @NotNull String sha256,
            int formatVersion,
            @NotNull Instant archivedAt,
            @NotNull Instant cutoff,
            @NotNull String backendId,
            @NotNull String container,
            @NotNull String objectKey) {
        this.conversationId = conversationId;
        this.firstSeq = firstSeq;
        this.lastSeq = lastSeq;
        this.messageCount = messageCount;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
        this.formatVersion = formatVersion;
        this.archivedAt = archivedAt;
        this.cutoff = cutoff;
        this.backendId = backendId;
        this.container = container;
        this.objectKey = objectKey;
    }

    /** @return 所属会话标识 */
    public long conversationId() {
        return conversationId;
    }

    /** @return 段首消息序号，包含该消息 */
    public long firstSeq() {
        return firstSeq;
    }

    /** @return 段末消息序号，包含该消息 */
    public long lastSeq() {
        return lastSeq;
    }

    /** @return 段内消息数量 */
    public int messageCount() {
        return messageCount;
    }

    /** @return 对象字节数，未完成领取时为 0 */
    public long sizeBytes() {
        return sizeBytes;
    }

    /** @return 对象原始字节的 SHA-256 十六进制摘要 */
    public @NotNull String sha256() {
        return sha256;
    }

    /** @return 归档 JSON 格式版本 */
    public int formatVersion() {
        return formatVersion;
    }

    /** @return 段登记时间，同时用于判断 WRITING 段是否超时 */
    public @NotNull Instant archivedAt() {
        return archivedAt;
    }

    /** @return 本段允许归档的消息发送时间上界 */
    public @NotNull Instant cutoff() {
        return cutoff;
    }

    /** @return 保存对象的 FileStorage 后端标识 */
    public @NotNull String backendId() {
        return backendId;
    }

    /** @return 对象所在私有容器 */
    public @NotNull String container() {
        return container;
    }

    /** @return 容器内对象键 */
    public @NotNull String objectKey() {
        return objectKey;
    }
}
