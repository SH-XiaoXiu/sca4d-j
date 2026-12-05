package com.sca4d.im.mapper;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

/** 保存从 `im_conversation_member` 读取的一行。 */
@SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
public class MemberState {

    private final @Nullable Instant readAt;

    private final @Nullable Long accountId;

    private final @Nullable Long principalId;

    private final @NotNull String partyKey;

    private final int slot;

    private final long conversationId;

    private final long id;

    private final long lastReadSeq;

    private final long subjectId;

    /**
     * @param id 成员记录标识
     * @param conversationId 所属会话标识
     * @param partyKey 成员代表的参与方键
     * @param subjectId Subject 标识
     * @param accountId Account 标识；可为空
     * @param principalId Principal 标识；可为空
     * @param slot 已读位图槽位
     * @param lastReadSeq 成员已读水位
     * @param readAt 最近推进已读水位的时间；可为空
     */
    public MemberState(
            long id,
            long conversationId,
            @NotNull String partyKey,
            long subjectId,
            @Nullable Long accountId,
            @Nullable Long principalId,
            int slot,
            long lastReadSeq,
            @Nullable Instant readAt) {
        this.id = id;
        this.conversationId = conversationId;
        this.partyKey = Objects.requireNonNull(partyKey, "参与方键不能为空");
        this.subjectId = subjectId;
        this.accountId = accountId;
        this.principalId = principalId;
        this.slot = slot;
        this.lastReadSeq = lastReadSeq;
        this.readAt = readAt;
    }

    /** @return 成员记录标识 */
    @Contract(pure = true)
    public long id() {
        return id;
    }

    /** @return 所属会话标识 */
    @Contract(pure = true)
    public long conversationId() {
        return conversationId;
    }

    /** @return 成员代表的参与方键 */
    @Contract(pure = true)
    public @NotNull String partyKey() {
        return partyKey;
    }

    /** @return Subject 标识 */
    @Contract(pure = true)
    public long subjectId() {
        return subjectId;
    }

    /** @return Account 标识；可为空 */
    @Contract(pure = true)
    public @Nullable Long accountId() {
        return accountId;
    }

    /** @return Principal 标识；可为空 */
    @Contract(pure = true)
    public @Nullable Long principalId() {
        return principalId;
    }

    /** @return 已读位图槽位 */
    @Contract(pure = true)
    public int slot() {
        return slot;
    }

    /** @return 成员已读水位 */
    @Contract(pure = true)
    public long lastReadSeq() {
        return lastReadSeq;
    }

    /** @return 最近推进已读水位的时间；可为空 */
    @Contract(pure = true)
    public @Nullable Instant readAt() {
        return readAt;
    }
}
