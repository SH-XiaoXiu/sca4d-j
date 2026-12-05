package com.sca4d.im.mapper;

import org.apache.ibatis.annotations.Param;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/** 读写 `im_conversation_member`：成员登记、行锁和成员已读水位。 */
public interface ConversationMemberMapper {

    /** @return 新增的行数 */
    int insert(
            @Param("id") long id,
            @Param("conversationId") long conversationId,
            @Param("partyKey") @NotNull String partyKey,
            @Param("subjectId") long subjectId,
            @Param("accountId") @Nullable Long accountId,
            @Param("principalId") @Nullable Long principalId,
            @Param("slot") int slot,
            @Param("joinedAt") @NotNull Instant joinedAt);

    /** @return 指定会话的全部成员，按槽位排序 */
    @CheckReturnValue
    @NotNull
    List<@NotNull MemberState> selectByConversationIds(@Param("ids") @NotNull Collection<Long> ids);

    /** @return 加行锁读取的成员；不存在时为空 */
    @CheckReturnValue
    @Nullable
    MemberState selectForUpdate(@Param("id") long id);

    /** @return 修改的行数 */
    int updateRead(
            @Param("id") long id,
            @Param("seq") long seq,
            @Param("readAt") @NotNull Instant readAt);
}
