package com.sca4d.im;

import com.sca4d.core.api.message.MessageContent;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 会话中的一条消息：会话内序号、发送成员、内容和已读成员。内容复用 {@link MessageContent}，
 * 文字是内联文本，图片和文件是外部内容引用；一条消息可以同时携带多项内容。
 */
@SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
public class Message {

    private final @NotNull Instant sentAt;

    private final @NotNull List<@NotNull MessageContent> contents;

    private final @NotNull List<@NotNull Member> readers;

    private final @NotNull Member sender;

    private final @NotNull String clientMessageId;

    private final long conversationId;

    private final long id;

    private final long seq;

    /**
     * 创建消息。
     *
     * @param id 消息标识
     * @param conversationId 所属会话标识
     * @param seq 会话内从 1 开始的序号
     * @param sender 发送成员
     * @param contents 至少一项消息内容
     * @param readers 已读成员，包含发送成员自己
     * @param clientMessageId 发送端生成的消息号
     * @param sentAt 服务端接收时间
     */
    public Message(
            long id,
            long conversationId,
            long seq,
            @NotNull Member sender,
            @NotNull List<? extends @NotNull MessageContent> contents,
            @NotNull List<? extends @NotNull Member> readers,
            @NotNull String clientMessageId,
            @NotNull Instant sentAt) {
        if (id <= 0 || conversationId <= 0 || seq <= 0) {
            throw new IllegalArgumentException("消息标识和序号必须为正数");
        }
        this.id = id;
        this.conversationId = conversationId;
        this.seq = seq;
        this.sender = Objects.requireNonNull(sender, "发送成员不能为空");
        this.contents = List.copyOf(contents);
        if (this.contents.isEmpty()) {
            throw new IllegalArgumentException("消息至少需要一项内容");
        }
        this.readers = List.copyOf(readers);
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

    /** @return 发送成员 */
    @Contract(pure = true)
    public @NotNull Member sender() {
        return sender;
    }

    /** @return 消息内容 */
    @Contract(pure = true)
    public @NotNull @Unmodifiable List<@NotNull MessageContent> contents() {
        return contents;
    }

    /** @return 读过这条消息的成员，按槽位顺序；发送成员总在其中 */
    @Contract(pure = true)
    public @NotNull @Unmodifiable List<@NotNull Member> readers() {
        return readers;
    }

    /** @return 发送端生成的消息号 */
    @Contract(pure = true)
    public @NotNull String clientMessageId() {
        return clientMessageId;
    }

    /** @return 服务端接收时间 */
    @Contract(pure = true)
    public @NotNull Instant sentAt() {
        return sentAt;
    }
}
