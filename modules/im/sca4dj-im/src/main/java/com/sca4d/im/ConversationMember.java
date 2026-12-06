package com.sca4d.im;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

/** 已在会话中登记的成员：成员身份、已读位图槽位和成员级已读水位。成员在首次发言或阅读时登记。 */
@SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
public class ConversationMember {

    private final @Nullable Instant readAt;

    private final @NotNull Member member;

    private final int slot;

    private final long id;

    private final long lastReadSeq;

    /**
     * 创建从存储读取的会话成员。
     *
     * @param id 成员记录标识
     * @param member 成员身份
     * @param slot 已读位图中的位序号，从 0 开始
     * @param lastReadSeq 成员读到的最大消息序号，从未阅读为 0
     * @param readAt 最近一次推进已读水位的时间；从未阅读为空
     */
    public ConversationMember(
            long id,
            @NotNull Member member,
            int slot,
            long lastReadSeq,
            @Nullable Instant readAt) {
        if (id <= 0 || slot < 0 || lastReadSeq < 0) {
            throw new IllegalArgumentException("会话成员记录不合法");
        }
        this.id = id;
        this.member = Objects.requireNonNull(member, "成员身份不能为空");
        this.slot = slot;
        this.lastReadSeq = lastReadSeq;
        this.readAt = readAt;
    }

    /** @return 成员记录标识 */
    @Contract(pure = true)
    public long id() {
        return id;
    }

    /** @return 成员身份 */
    @Contract(pure = true)
    public @NotNull Member member() {
        return member;
    }

    /** @return 已读位图中的位序号 */
    @Contract(pure = true)
    public int slot() {
        return slot;
    }

    /** @return 成员读到的最大消息序号 */
    @Contract(pure = true)
    public long lastReadSeq() {
        return lastReadSeq;
    }

    /** @return 最近一次推进已读水位的时间；从未阅读为空 */
    @Contract(pure = true)
    public @Nullable Instant readAt() {
        return readAt;
    }
}
