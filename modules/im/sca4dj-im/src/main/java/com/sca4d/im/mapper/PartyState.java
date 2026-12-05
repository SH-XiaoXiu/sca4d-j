package com.sca4d.im.mapper;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.Objects;

/** 保存从 `im_conversation_party` 读取的一行。 */
@SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
public class PartyState {

    private final @NotNull Instant joinedAt;

    private final @NotNull String partyId;

    private final @NotNull String partyType;

    private final long conversationId;

    private final long lastReadSeq;

    /**
     * @param conversationId 所属会话标识
     * @param partyType 参与方类型，斜杠格式
     * @param partyId 参与方标识
     * @param lastReadSeq 参与方已读水位
     * @param joinedAt 加入时间
     */
    public PartyState(
            long conversationId,
            @NotNull String partyType,
            @NotNull String partyId,
            long lastReadSeq,
            @NotNull Instant joinedAt) {
        this.conversationId = conversationId;
        this.partyType = Objects.requireNonNull(partyType, "参与方类型不能为空");
        this.partyId = Objects.requireNonNull(partyId, "参与方标识不能为空");
        this.lastReadSeq = lastReadSeq;
        this.joinedAt = Objects.requireNonNull(joinedAt, "参与方加入时间不能为空");
    }

    /** @return 所属会话标识 */
    @Contract(pure = true)
    public long conversationId() {
        return conversationId;
    }

    /** @return 参与方类型，斜杠格式 */
    @Contract(pure = true)
    public @NotNull String partyType() {
        return partyType;
    }

    /** @return 参与方标识 */
    @Contract(pure = true)
    public @NotNull String partyId() {
        return partyId;
    }

    /** @return 参与方已读水位 */
    @Contract(pure = true)
    public long lastReadSeq() {
        return lastReadSeq;
    }

    /** @return 加入时间 */
    @Contract(pure = true)
    public @NotNull Instant joinedAt() {
        return joinedAt;
    }
}
