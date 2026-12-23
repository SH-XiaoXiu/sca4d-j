package com.sca4d.messaging;

import com.sca4d.core.api.codec.Codec;
import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.id.Id;
import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.message.Message;
import com.sca4d.core.api.messaging.EventHandler;
import com.sca4d.core.api.messaging.HandlingDecision;
import com.sca4d.core.api.messaging.IncomingMessage;
import com.sca4d.core.api.messaging.MessageHandler;
import com.sca4d.core.api.retry.RetryContext;
import com.sca4d.core.api.retry.RetryDecision;
import com.sca4d.core.api.retry.RetryPolicy;
import com.sca4d.core.api.retry.RetryRule;
import com.sca4d.messaging.outbox.MessageOutboxRepository;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.Callable;

/** 在业务事务内执行处理者，在独立事务中登记定向重试。 */
public final class MessageReceiver {
    private static final Logger LOG = LoggerFactory.getLogger(MessageReceiver.class);

    private final @NotNull MessageOutboxRepository outbox;

    private final @NotNull Clock clock;

    private final Codec<RetryRule, String> rules;

    private final @NotNull IdGenerator ids;

    private final @NotNull MessageEnvelopeCodec codec;

    private final @NotNull PlatformTransactionManager transactionManager;

    private final @NotNull TransactionTemplate transactions;

    /** 使用同一事务管理器保护业务写入与失败交接。 */
    public MessageReceiver(
            MessageEnvelopeCodec codec,
            MessageOutboxRepository outbox,
            IdGenerator ids,
            PlatformTransactionManager transactionManager,
            Clock clock,
            Codec<RetryRule, String> rules) {
        this.codec = Objects.requireNonNull(codec, "消息信封编解码器不能为空");
        this.outbox = Objects.requireNonNull(outbox);
        this.ids = Objects.requireNonNull(ids);
        this.clock = Objects.requireNonNull(clock);
        this.rules = Objects.requireNonNull(rules);
        this.transactionManager = Objects.requireNonNull(transactionManager);
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 返回 true 后可以确认原消息，false 表示需可靠转入死信。基础设施异常要求重新交付。 */
    public boolean receive(
            HandlerBinding handler,
            byte[] body,
            String messageId,
            boolean redelivered,
            long attempt,
            String snapshot) {
        Id id;
        RetryRule rule;
        try {
            id = codec.messageId(body, handler.messageCode());
            if (!id.toString().equals(messageId) || attempt < 1) {
                return false;
            }
            rule = snapshot == null ? handler.retryRule() : rules.decode(snapshot);
            if (attempt < Long.MAX_VALUE && outbox.hasHandlerRetry(handler.code(), id, attempt + 1, body)) {
                return true;
            }
        } catch (IllegalArgumentException invalid) {
            return false;
        }
        HandlingDecision decision;
        try {
            decision = handler.event()
                    ? handleEvent(Objects.requireNonNull(handler.eventHandler()), body, redelivered, attempt)
                    : handleMessage(Objects.requireNonNull(handler.messageHandler()), body, redelivered, attempt);
        } catch (Exception exception) {
            decision = HandlingDecision.retry(exception.getClass().getSimpleName());
            LOG.warn(
                    "业务消息处理失败，将按规则交接或拒绝 | handlerCode={} messageId={} attempt={} failureType={}",
                    handler.code(),
                    messageId,
                    attempt,
                    exception.getClass().getSimpleName());
        }
        if (decision.status() != HandlingDecision.Status.RETRY) {
            return decision.status() == HandlingDecision.Status.ACKNOWLEDGE;
        }
        long completed = Math.max(attempt, decision.completedAttempts());
        RetryDecision retry = RetryPolicy.always(rule)
                .evaluate(
                        RetryContext.failed(
                                completed,
                                Objects.requireNonNullElse(decision.detail(), "HANDLER_FAILURE")));
        if (!retry.retrying()) {
            return false;
        }
        Instant availableAt = clock.instant().plus(retry.retryDelay().orElseThrow());

        // 重试登记提交后，传输层才可以确认原消息。
        transactions.executeWithoutResult(
                status -> outbox.scheduleHandlerRetry(
                        ids.nextId(),
                        id,
                        handler.messageCode(),
                        body,
                        handler.code(),
                        Math.incrementExact(completed),
                        rule,
                        availableAt));
        LOG.warn(
                "业务消息等待重试 | handlerCode={} messageId={} attempt={} nextAttemptAt={}",
                handler.code(),
                id,
                completed,
                availableAt);
        return true;
    }

    /** 解码事件并在业务事务中调用订阅者，协议不匹配时拒绝投递。 */
    private <T> HandlingDecision handleEvent(
            EventHandler<T> eventHandler,
            byte[] body,
            boolean redelivered,
            long attempt) throws Exception {
        IncomingMessage<Event<T>> incoming;
        try {
            incoming = codec.decodeEvent(
                    body,
                    eventHandler.eventType(),
                    redelivered,
                    attempt);
        } catch (IllegalArgumentException failure) {
            return HandlingDecision.reject("INVALID_MESSAGE");
        }
        return Objects.requireNonNull(
                inHandlerTransaction(() -> eventHandler.handle(incoming)),
                "EventHandler 不能返回 null");
    }

    /** 按处理者声明解码消息，业务事务结束后返回投递决定。 */
    private <M extends Message> HandlingDecision handleMessage(
            MessageHandler<M> messageHandler,
            byte[] body,
            boolean redelivered,
            long attempt) throws Exception {
        IncomingMessage<M> incoming;
        try {
            incoming = codec.decode(
                    body,
                    messageHandler.codec(),
                    redelivered,
                    attempt);
        } catch (IllegalArgumentException failure) {
            return HandlingDecision.reject("INVALID_MESSAGE");
        }
        return Objects.requireNonNull(
                inHandlerTransaction(() -> messageHandler.handle(incoming)),
                "MessageHandler 不能返回 null");
    }

    /**
     * 在一个事务内执行 Handler，使 Handler 内的数据库写入和 Outbox 登记一起提交。
     *
     * <p>EventHandler 的默认 `handle()` 通过 `this` 调用 `handleEvent()`，不经过 Spring 代理，
     * 写在 `handleEvent()` 上的 `@Transactional` 不会生效，所以事务由容器统一开启。
     * Handler 已有 `@Transactional` 时加入这个事务。正常返回即提交，包括返回重试决定；
     * 抛出异常则回滚后继续抛出，由调用方按重试规则处理。
     */
    private HandlingDecision inHandlerTransaction(@NotNull Callable<HandlingDecision> handler) throws Exception {
        TransactionStatus status = transactionManager.getTransaction(new DefaultTransactionDefinition());
        HandlingDecision decision;
        try {
            decision = handler.call();
        } catch (Exception | Error failure) {
            transactionManager.rollback(status);
            throw failure;
        }
        transactionManager.commit(status);
        return decision;
    }

}
