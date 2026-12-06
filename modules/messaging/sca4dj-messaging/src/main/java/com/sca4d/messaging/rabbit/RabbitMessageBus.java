package com.sca4d.messaging.rabbit;

import static com.sca4d.core.api.messaging.DispatchPolicy.Mode.OUTBOX;
import static com.sca4d.core.api.messaging.DispatchReceipt.Status.AFTER_COMMIT_REGISTERED;
import static com.sca4d.core.api.messaging.DispatchReceipt.Status.BROKER_ACCEPTED;
import static com.sca4d.core.api.messaging.DispatchReceipt.Status.OUTBOX_ENLISTED;

import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.id.Id;
import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.isolation.AppName;
import com.sca4d.core.api.message.BinaryContent;
import com.sca4d.core.api.message.Message;
import com.sca4d.core.api.messaging.DispatchPolicy;
import com.sca4d.core.api.messaging.DispatchReceipt;
import com.sca4d.core.api.messaging.MessageBus;
import com.sca4d.core.api.name.Name;
import com.sca4d.core.spring.transaction.TransactionCallbacks;
import com.sca4d.messaging.outbox.MessageOutboxRepository;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/** 通过 RabbitPublisher 立即发布消息，或在事务提交后发布，或先写入 Outbox 表再由派发任务发布。 */
@ApiStatus.Internal
public class RabbitMessageBus implements MessageBus {

    private static final Logger LOG = LoggerFactory.getLogger(RabbitMessageBus.class);

    private final @NotNull MessageOutboxRepository outbox;

    private final @NotNull RabbitPublisher publisher;

    private final @NotNull Clock clock;

    private final @NotNull IdGenerator ids;

    private final @NotNull RabbitMessageEnvelopeCodec codec;

    private final @NotNull Name sourceApplication;

    /**
     * @param ids 消息标识生成器
     * @param codec 消息信封 Codec
     * @param publisher RabbitMQ 发布器
     * @param outbox 消息 Outbox Repository
     * @param clock 消息发布时间来源
     */
    public RabbitMessageBus(
            @NotNull IdGenerator ids,
            @NotNull RabbitMessageEnvelopeCodec codec,
            @NotNull RabbitPublisher publisher,
            @NotNull MessageOutboxRepository outbox,
            @NotNull Clock clock) {
        this.ids = Objects.requireNonNull(ids, "消息标识生成器不能为空");
        this.codec = Objects.requireNonNull(codec, "消息信封编解码器不能为空");
        this.publisher = Objects.requireNonNull(publisher, "RabbitMQ Publisher 不能为空");
        this.outbox = Objects.requireNonNull(outbox, "Message Outbox Repository 不能为空");
        this.clock = Objects.requireNonNull(clock, "消息时钟不能为空");
        this.sourceApplication = AppName.current();
    }

    @Override
    public @NotNull DispatchReceipt dispatch(@NotNull Message message, @NotNull DispatchPolicy policy) {
        Message checkedMessage = Objects.requireNonNull(message, "消息不能为空");
        DispatchPolicy checkedPolicy = Objects.requireNonNull(policy, "消息分发策略不能为空");
        if (checkedPolicy.mode() == OUTBOX
                && checkedMessage.contents().stream().anyMatch(content -> content.body() instanceof BinaryContent)) {
            throw new IllegalArgumentException("Outbox 消息不能直接携带二进制内容，请使用 ReferencedContent");
        }
        return switch (checkedPolicy.mode()) {
            case IMMEDIATE -> dispatchNow(checkedMessage);
            case AFTER_COMMIT -> dispatchAfterCommit(checkedMessage);
            case OUTBOX -> dispatchThroughOutbox(checkedMessage, checkedPolicy.notBefore());
        };
    }

    private @NotNull DispatchReceipt dispatchNow(@NotNull Message message) {
        Instant now = clock.instant();
        Id messageId = ids.nextId();
        publisher.send(
                messageId,
                message.code(),
                codec.encode(messageId, message, now, sourceApplication),
                requiresRoute(message));
        return new DispatchReceipt(messageId, BROKER_ACCEPTED);
    }

    private @NotNull DispatchReceipt dispatchAfterCommit(@NotNull Message message) {
        requireTransaction("事务提交后分发");
        Instant now = clock.instant();
        Id messageId = ids.nextId();
        byte[] envelope = codec.encode(messageId, message, now, sourceApplication);
        TransactionCallbacks.afterCommit(() -> {
            try {
                publisher.send(messageId, message.code(), envelope, requiresRoute(message));
            } catch (RuntimeException exception) {
                LOG.warn(
                        "事务已提交但允许丢失的业务消息发布失败，本次不重试 | messageId={} messageCode={}",
                        messageId,
                        message.code(),
                        exception);
            }
        });
        return new DispatchReceipt(messageId, AFTER_COMMIT_REGISTERED);
    }

    private @NotNull DispatchReceipt dispatchThroughOutbox(
            @NotNull Message message,
            @Nullable Instant notBefore) {
        requireTransaction("Outbox 分发");
        Instant now = clock.instant();
        Instant availableAt = notBefore == null ? now : notBefore;
        Id messageId = ids.nextId();
        outbox.add(
                messageId,
                message.code(),
                requiresRoute(message),
                codec.encode(messageId, message, now, sourceApplication),
                availableAt);
        LOG.debug(
                "业务消息已加入当前事务的 Outbox | messageId={} messageCode={} availableAt={}",
                messageId,
                message.code(),
                availableAt);
        return new DispatchReceipt(messageId, OUTBOX_ENLISTED);
    }

    /** Event 允许没有订阅者；其他 Message 是命令，必须有 Handler 接收。 */
    private static boolean requiresRoute(@NotNull Message message) {
        return !(message instanceof Event<?>);
    }

    private static void requireTransaction(@NotNull String operation) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException(operation + "要求当前线程存在活跃事务");
        }
    }
}
