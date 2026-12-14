package com.sca4d.im.mapper;

import org.apache.ibatis.annotations.Param;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/** 读写 `im_conversation_party`：参与方、列表翻页、隐藏和参与方已读水位。 */
public interface ConversationPartyMapper {

    /** @return 新增的行数 */
    int insert(
            @Param("id") long id,
            @Param("conversationId") long conversationId,
            @Param("partyType") @NotNull String partyType,
            @Param("partyId") @NotNull String partyId,
            @Param("partyKey") @NotNull String partyKey,
            @Param("activityId") long activityId,
            @Param("joinedAt") @NotNull Instant joinedAt);

    /** @return 指定会话中仍在会话内的参与方 */
    @CheckReturnValue
    @NotNull
    List<@NotNull PartyState> selectByConversationIds(@Param("ids") @NotNull Collection<Long> ids);

    /** @return 参与方未隐藏的会话标识，按最近活动倒序 */
    @CheckReturnValue
    @NotNull
    List<@NotNull Long> selectConversationPage(
            @Param("partyKey") @NotNull String partyKey,
            @Param("beforeActivityId") @Nullable Long beforeActivityId,
            @Param("limit") int limit);

    /**
     * @param partyKey 参与方的完整资源键
     * @return 未隐藏、未退出会话的非负未读水位差之和；无记录时为 0
     */
    @CheckReturnValue
    long selectUnreadSum(@Param("partyKey") @NotNull String partyKey);

    /** @return 修改的行数；同时清空全部参与方的隐藏时间 */
    int updateActivity(@Param("conversationId") long conversationId, @Param("activityId") long activityId);

    /** @return 修改的行数 */
    int updateHidden(
            @Param("conversationId") long conversationId,
            @Param("partyKey") @NotNull String partyKey,
            @Param("hiddenAt") @Nullable Instant hiddenAt);

    /** @return 修改的行数；水位只增不减 */
    int advanceRead(
            @Param("conversationId") long conversationId,
            @Param("partyKey") @NotNull String partyKey,
            @Param("seq") long seq);
}
