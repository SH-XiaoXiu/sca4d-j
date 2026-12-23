package com.sca4d.core.api.messaging;

import com.sca4d.core.api.codec.VersionedCodec;
import com.sca4d.core.api.message.Message;
import org.jetbrains.annotations.NotNull;

/** 把一种 Message 与 Broker/Outbox 保存的二进制 payload 互相转换。 */
public interface MessageCodec<M extends Message> extends VersionedCodec<M, byte[]> {
    /** @return 编码器对应的消息类型和投递约束 */
    default @NotNull MessageType<M> messageType() {
        return new MessageType<>(code(), version(), valueType(), DeliveryMode.SINGLE);
    }

    /** 在 Outbox 登记前检查消息能否持久化，遇到内嵌二进制内容时抛出异常。 */
    default void validateOutbox(@NotNull M message) {
    }
}
