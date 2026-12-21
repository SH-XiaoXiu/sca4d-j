package com.sca4d.im.mapper;

import org.apache.ibatis.annotations.Param;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/** 读写 `im_message`：追加消息、按序号翻页和按成员槽位置已读位。 */
public interface MessageMapper {

    /** @return 新增的行数 */
    int insert(
            @Param("id") long id,
            @Param("conversationId") long conversationId,
            @Param("seq") long seq,
            @Param("memberId") long memberId,
            @Param("contents") @NotNull String contents,
            @Param("readBits") @NotNull String readBits,
            @Param("clientMessageId") @NotNull String clientMessageId,
            @Param("sentAt") @NotNull Instant sentAt);

    /** @return 指定成员以该客户端消息号发送过的消息；没有时为空 */
    @CheckReturnValue
    @Nullable
    MessageState selectByClientMessageId(
            @Param("conversationId") long conversationId,
            @Param("memberId") long memberId,
            @Param("clientMessageId") @NotNull String clientMessageId);

    /**
     * @return 序号大于 afterSeq 的前 limit 条（升序），或序号小于 beforeSeq 的后 limit 条（降序）；两个游标都为空时为最新的
     *     limit 条（降序）
     */
    @CheckReturnValue
    @NotNull
    List<@NotNull MessageState> selectPage(
            @Param("conversationId") long conversationId,
            @Param("afterSeq") @Nullable Long afterSeq,
            @Param("beforeSeq") @Nullable Long beforeSeq,
            @Param("limit") int limit);

    /** @return 指定标识的消息，不保证顺序 */
    @CheckReturnValue
    @NotNull
    List<@NotNull MessageState> selectByIds(@Param("ids") @NotNull Collection<Long> ids);

    /** @return 本次置位的消息数，即序号在 (afterSeq, upToSeq] 内的消息数 */
    int setReadBit(
            @Param("conversationId") long conversationId,
            @Param("slot") int slot,
            @Param("afterSeq") long afterSeq,
            @Param("upToSeq") long upToSeq);

    /**
     * 查询已归档客户端消息号。
     *
     * @param conversationId 会话标识
     * @param memberId 发送成员标识
     * @param clientMessageId 客户端消息号
     * @return 已归档消息中存在相同组合返回 true，否则返回 false
     */
    boolean existsByArchivedClientId(
            @Param("conversationId") long conversationId,
            @Param("memberId") long memberId,
            @Param("clientMessageId") @NotNull String clientMessageId);

    /**
     * 查询会话归档水位。
     *
     * @param conversationId 会话标识
     * @return 已连续归档的最大消息序号，尚未归档时为 0
     */
    long selectArchivedThrough(@Param("conversationId") long conversationId);
}
