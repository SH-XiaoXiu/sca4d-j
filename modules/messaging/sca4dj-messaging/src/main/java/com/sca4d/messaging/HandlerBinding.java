package com.sca4d.messaging;

import static com.sca4d.core.api.name.NameFormat.SLASH;

import com.sca4d.core.api.messaging.DeliveryMode;
import com.sca4d.core.api.messaging.EventHandler;
import com.sca4d.core.api.messaging.MessageCodec;
import com.sca4d.core.api.messaging.MessageHandler;
import com.sca4d.core.api.messaging.MessageType;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.retry.RetryRule;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** 保存 EventHandler 或 MessageHandler 对应的 Broker 队列、路由和重试规则字段。 */
public final class HandlerBinding {

    /** 事件 Handler；消息 Handler 描述符中为空。 */
    private final @Nullable EventHandler<?> eventHandler;

    /** 消息 Handler；事件 Handler 描述符中为空。 */
    private final @Nullable MessageHandler<?> messageHandler;

    private final @NotNull RetryRule retryRule;

    private final @NotNull TreeCode code;

    private final @NotNull TreeCode messageCode;

    private HandlerBinding(
            @NotNull TreeCode code,
            @NotNull TreeCode messageCode,
            @NotNull RetryRule retryRule,
            @Nullable EventHandler<?> eventHandler,
            @Nullable MessageHandler<?> messageHandler) {
        this.code = requireSlash(code, "Handler 编码");
        this.messageCode = requireSlash(messageCode, "消息编码");
        this.retryRule = Objects.requireNonNull(retryRule, "Handler 策略不能为空");
        this.eventHandler = eventHandler;
        this.messageHandler = messageHandler;
    }

    public static @NotNull HandlerBinding event(@NotNull EventHandler<?> handler) {
        EventHandler<?> checked = Objects.requireNonNull(handler, "EventHandler 不能为空");
        return new HandlerBinding(
                checked.code(),
                checked.eventType().code(),
                checked.retryRule(),
                checked,
                null);
    }

    public static @NotNull HandlerBinding message(@NotNull MessageHandler<?> handler) {
        MessageHandler<?> checked = Objects.requireNonNull(handler, "MessageHandler 不能为空");
        return new HandlerBinding(
                checked.code(),
                checked.codec().code(),
                checked.retryRule(),
                null,
                checked);
    }

    @NotNull
    public TreeCode code() {
        return code;
    }

    @NotNull
    public TreeCode messageCode() {
        return messageCode;
    }

    @NotNull
    public RetryRule retryRule() {
        return retryRule;
    }

    public boolean event() {
        return eventHandler != null;
    }

    @Nullable
    public EventHandler<?> eventHandler() {
        return eventHandler;
    }

    @Nullable
    public MessageHandler<?> messageHandler() {
        return messageHandler;
    }

    /** 校验全应用的处理者标识、类型声明和单一处理者约束。 */
    public static void validate(
            List<EventHandler<?>> events,
            List<MessageHandler<?>> handlers,
            List<MessageCodec<?>> codecs) {
        var types = new HashMap<TreeCode, MessageType<?>>();
        for (var codec : codecs) {
            var type = codec.messageType();
            var prior = types.put(type.code(), type);
            if (!type.code().equals(codec.code())
                    || type.protocolVersion() != codec.version()
                    || type.messageClass() != codec.valueType()
                    || (prior != null
                            && (prior.deliveryMode() != type.deliveryMode()
                                    || prior.messageClass() != type.messageClass()))) {
                throw new IllegalStateException("消息类型声明冲突 " + codec.code());
            }
        }
        var codes = new HashSet<TreeCode>();
        var counts = new HashMap<TreeCode, Integer>();
        for (var handler : handlers) {
            var type = handler.messageType();
            var registered = types.get(type.code());
            if (!codes.add(handler.code())
                    || registered == null
                    || registered.messageClass() != type.messageClass()
                    || registered.deliveryMode() != type.deliveryMode()) {
                throw new IllegalStateException("处理者编码重复或消息声明不匹配 " + handler.code());
            }
            counts.merge(type.code(), 1, Integer::sum);
        }
        for (var event : events) {
            if (!codes.add(event.code()) || types.containsKey(event.eventType().code())) {
                throw new IllegalStateException("事件与消息声明冲突 " + event.code());
            }
        }
        for (var type : types.values()) {
            if (type.deliveryMode() == DeliveryMode.SINGLE && counts.getOrDefault(type.code(), 0) != 1) {
                throw new IllegalStateException("消息需要唯一的逻辑处理者 " + type.code());
            }
        }
    }

    private static @NotNull TreeCode requireSlash(@NotNull TreeCode code, @NotNull String name) {
        TreeCode checked = Objects.requireNonNull(code, name + "不能为空");
        if (checked.hasNode(TreeCode.ofSegment("*")) || checked.format(SLASH).length() > 128) {
            throw new IllegalArgumentException(name + "必须使用斜杠分层且不能超过 128 个字符");
        }
        return checked;
    }
}
