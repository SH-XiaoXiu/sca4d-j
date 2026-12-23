package com.sca4d.core.api.messaging;

import com.sca4d.core.api.message.Command;
import com.sca4d.core.api.message.Message;
import com.sca4d.core.api.name.code.TreeCode;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/** 声明按编码和版本识别的消息类型及其投递约束。 */
public final class MessageType<M extends Message> {
    private final @NotNull Class<M> messageClass;

    private final @NotNull DeliveryMode deliveryMode;

    private final @NotNull TreeCode code;

    private final int protocolVersion;

    /** 协议版本必须为正，命令必须由唯一的逻辑处理者负责。 */
    public MessageType(
            @NotNull TreeCode code,
            int version,
            @NotNull Class<M> messageClass,
            @NotNull DeliveryMode deliveryMode) {
        this.code = Objects.requireNonNull(code);
        this.messageClass = Objects.requireNonNull(messageClass);
        this.deliveryMode = Objects.requireNonNull(deliveryMode);
        if (version <= 0 || code.hasNode(TreeCode.ofSegment("*"))) {
            throw new IllegalArgumentException("消息编码或协议版本无效");
        }
        if (Command.class.isAssignableFrom(messageClass) && deliveryMode != DeliveryMode.SINGLE) {
            throw new IllegalArgumentException("命令必须由一个逻辑处理者消费");
        }
        this.protocolVersion = version;
    }

    public @NotNull TreeCode code() {
        return code;
    }

    public int protocolVersion() {
        return protocolVersion;
    }

    public @NotNull Class<M> messageClass() {
        return messageClass;
    }

    public @NotNull DeliveryMode deliveryMode() {
        return deliveryMode;
    }
}
