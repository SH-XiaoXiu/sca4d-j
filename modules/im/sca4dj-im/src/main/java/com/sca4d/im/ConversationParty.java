package com.sca4d.im;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.Objects;

/** 会话中一个参与方的状态：参与方级别的已读水位和加入时间。 */
@SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
public class ConversationParty {

    private final @NotNull Instant joinedAt;

    private final @NotNull Party party;

    private final long lastReadSeq;

    /**
     * 创建从存储读取的参与方状态。
     *
     * @param party 参与方
     * @param lastReadSeq 该参与方任一成员读到的最大消息序号，从未阅读为 0
     * @param joinedAt 加入会话的时间
     */
    public ConversationParty(
            @NotNull Party party,
            long lastReadSeq,
            @NotNull Instant joinedAt) {
        this.party = Objects.requireNonNull(party, "参与方不能为空");
        if (lastReadSeq < 0) {
            throw new IllegalArgumentException("已读水位不能为负数");
        }
        this.lastReadSeq = lastReadSeq;
        this.joinedAt = Objects.requireNonNull(joinedAt, "加入时间不能为空");
    }

    /** @return 参与方 */
    @Contract(pure = true)
    public @NotNull Party party() {
        return party;
    }

    /** @return 该参与方任一成员读到的最大消息序号 */
    @Contract(pure = true)
    public long lastReadSeq() {
        return lastReadSeq;
    }

    /** @return 加入会话的时间 */
    @Contract(pure = true)
    public @NotNull Instant joinedAt() {
        return joinedAt;
    }
}
