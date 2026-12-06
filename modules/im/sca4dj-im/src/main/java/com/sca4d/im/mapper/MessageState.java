package com.sca4d.im.mapper;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.Objects;

/** 保存从 `im_message` 读取的一行；内容是 JSON 文本，已读位图是由 0 和 1 组成的文本。 */
@SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
public class MessageState {

    private final @NotNull Instant sentAt;

    private final @NotNull String clientMessageId;

    private final @NotNull String contents;

    private final @NotNull String readBits;

    private final long conversationId;

    private final long id;

    private final long memberId;

    private final long seq;

    /**
     * @param id 消息标识
     * @param conversationId 所属会话标识
     * @param seq 会话内序号
     * @param memberId 发送成员记录标识
     * @param contents 内容 JSON 数组文本
     * @param readBits 已读位图文本，第 n 个字符对应槽位 n
     * @param clientMessageId 客户端消息号
     * @param sentAt 接收时间
     */
    public MessageState(
            long id,
            long conversationId,
            long seq,
            long memberId,
            @NotNull String contents,
            @NotNull String readBits,
            @NotNull String clientMessageId,
            @NotNull Instant sentAt) {
        this.id = id;
        this.conversationId = conversationId;
        this.seq = seq;
        this.memberId = memberId;
        this.contents = Objects.requireNonNull(contents, "消息内容不能为空");
        this.readBits = Objects.requireNonNull(readBits, "已读位图不能为空");
        this.clientMessageId = Objects.requireNonNull(clientMessageId, "客户端消息号不能为空");
        this.sentAt = Objects.requireNonNull(sentAt, "发送时间不能为空");
    }

    /** @return 消息标识 */
    @Contract(pure = true)
    public long id() {
        return id;
    }

    /** @return 所属会话标识 */
    @Contract(pure = true)
    public long conversationId() {
        return conversationId;
    }

    /** @return 会话内序号 */
    @Contract(pure = true)
    public long seq() {
        return seq;
    }

    /** @return 发送成员记录标识 */
    @Contract(pure = true)
    public long memberId() {
        return memberId;
    }

    /** @return 内容 JSON 数组文本 */
    @Contract(pure = true)
    public @NotNull String contents() {
        return contents;
    }

    /** @return 已读位图文本，第 n 个字符对应槽位 n */
    @Contract(pure = true)
    public @NotNull String readBits() {
        return readBits;
    }

    /** @return 客户端消息号 */
    @Contract(pure = true)
    public @NotNull String clientMessageId() {
        return clientMessageId;
    }

    /** @return 接收时间 */
    @Contract(pure = true)
    public @NotNull Instant sentAt() {
        return sentAt;
    }
}
