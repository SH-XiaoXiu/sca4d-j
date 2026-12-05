package com.sca4d.im.mapper;

import org.apache.ibatis.annotations.Param;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/** 读写 `im_conversation`：按参与方键查找、行锁、关联对象、消息序号和成员槽位。 */
public interface ConversationMapper {

    /** @return 指定参与方键的会话标识；不存在时为空 */
    @CheckReturnValue
    @Nullable
    Long selectIdByPartyKey(@Param("partyKey") @NotNull String partyKey);

    /** @return 新增成功为 1；同一参与方键已有会话为 0 */
    int insert(
            @Param("id") long id,
            @Param("kind") @NotNull String kind,
            @Param("partyKey") @Nullable String partyKey,
            @Param("subjectType") @Nullable String subjectType,
            @Param("subjectId") @Nullable String subjectId,
            @Param("createdAt") @NotNull Instant createdAt);

    /** @return 加行锁读取的会话；不存在时为空 */
    @CheckReturnValue
    @Nullable
    ConversationState selectForUpdate(@Param("id") long id);

    /** @return 指定标识的会话，不保证顺序 */
    @CheckReturnValue
    @NotNull
    List<@NotNull ConversationState> selectByIds(@Param("ids") @NotNull Collection<Long> ids);

    /** @return 修改的行数 */
    int updateSubject(
            @Param("id") long id,
            @Param("subjectType") @Nullable String subjectType,
            @Param("subjectId") @Nullable String subjectId);

    /** @return 本次分配的槽位，即递增前的 next_slot */
    int allocateSlot(@Param("id") long id);

    /** @return 修改的行数 */
    int updateLastMessage(
            @Param("id") long id,
            @Param("seq") long seq,
            @Param("messageId") long messageId,
            @Param("sentAt") @NotNull Instant sentAt);
}
