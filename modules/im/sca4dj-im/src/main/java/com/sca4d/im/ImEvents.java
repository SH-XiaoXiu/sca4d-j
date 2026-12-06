package com.sca4d.im;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sca4d.core.api.event.EventType;
import org.jetbrains.annotations.NotNull;

/**
 * 声明 IM 推送给在线客户端的事件。事件在事务提交后发给会话每个参与方的
 * {@link com.sca4d.core.api.webrealtime.WebRealtimeTarget#resource(com.sca4d.core.api.resource.Resource)}，
 * 只用于让在线客户端立即刷新；断线期间的事件允许丢失，客户端重连后按消息序号补拉。
 *
 * <p>载荷中的成员写作 `{"party":"IAM/PRINCIPAL:123","subjectId":"9","principalId":"123"}`，没有的标识为 null；
 * 64 位整数由 Web Realtime 写成字符串。
 */
public final class ImEvents {

    /**
     * 会话收到一条新消息。载荷：`conversationId`；`message` 含 `id`、`seq`、`sender`、`contents`（`MessageContentCodec`
     * 编码的数组）、`clientMessageId`、`sentAt`。发送成员读到这条消息为止的全部消息，不再另推已读事件。
     * 客户端发现序号与本地最大序号不连续时应补拉。
     */
    public static final @NotNull EventType<ObjectNode> MESSAGE_SENT = new EventType<>(
            "IM/MESSAGE/SENT",
            1,
            ObjectNode.class);

    /** 会话成员推进了已读水位。载荷：`conversationId`、`member`、`lastReadSeq`；序号不超过它的消息都已被该成员读过。 */
    public static final @NotNull EventType<ObjectNode> CONVERSATION_READ = new EventType<>(
            "IM/CONVERSATION/READ",
            1,
            ObjectNode.class);

    private ImEvents() {
    }
}
