package com.sca4d.im.mapper;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

/** 保存从 `im_conversation` 读取的一行。 */
@SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
public class ConversationState {

    private final @NotNull Instant createdAt;

    private final @Nullable Long lastMessageId;

    private final @NotNull String kind;

    private final @Nullable String subjectId;

    private final @Nullable String subjectType;

    private final long id;

    private final long lastSeq;

    private final long archivedUpToSeq;

    /**
     * @param id 会话标识
     * @param kind 会话种类，冒号格式
     * @param subjectType 关联对象类型，斜杠格式；没有关联对象为空
     * @param subjectId 关联对象标识；没有关联对象为空
     * @param lastSeq 已分配的最大消息序号
     * @param lastMessageId 最近一条消息标识；没有消息为空
     * @param createdAt 创建时间
     * @param archivedUpToSeq 已连续归档的最大消息序号，必须在 0 到 lastSeq 之间
     */
    public ConversationState(
            long id,
            @NotNull String kind,
            @Nullable String subjectType,
            @Nullable String subjectId,
            long lastSeq,
            @Nullable Long lastMessageId,
            @NotNull Instant createdAt,
            long archivedUpToSeq) {
        this.id = id;
        this.kind = Objects.requireNonNull(kind, "会话种类不能为空");
        this.subjectType = subjectType;
        this.subjectId = subjectId;
        this.lastSeq = lastSeq;
        this.lastMessageId = lastMessageId;
        this.createdAt = Objects.requireNonNull(createdAt, "会话创建时间不能为空");
        if (archivedUpToSeq < 0 || archivedUpToSeq > lastSeq) {
            throw new IllegalArgumentException("归档水位不合法");
        }
        this.archivedUpToSeq = archivedUpToSeq;
    }

    /** @return 会话标识 */
    @Contract(pure = true)
    public long id() {
        return id;
    }

    /** @return 会话种类，冒号格式 */
    @Contract(pure = true)
    public @NotNull String kind() {
        return kind;
    }

    /** @return 关联对象类型，斜杠格式；没有关联对象为空 */
    @Contract(pure = true)
    public @Nullable String subjectType() {
        return subjectType;
    }

    /** @return 关联对象标识；没有关联对象为空 */
    @Contract(pure = true)
    public @Nullable String subjectId() {
        return subjectId;
    }

    /** @return 已分配的最大消息序号 */
    @Contract(pure = true)
    public long lastSeq() {
        return lastSeq;
    }

    /** @return 最近一条消息标识；没有消息为空 */
    @Contract(pure = true)
    public @Nullable Long lastMessageId() {
        return lastMessageId;
    }

    /** @return 创建时间 */
    @Contract(pure = true)
    public @NotNull Instant createdAt() {
        return createdAt;
    }

    /** @return 已连续转入归档的最大消息序号，尚未归档时为 0 */
    @Contract(pure = true)
    public long archivedUpToSeq() {
        return archivedUpToSeq;
    }
}
