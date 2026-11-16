package com.sca4d.messaging.outbox;

import com.sca4d.core.api.id.Id;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.retry.RetryRule;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;

/** 保存当前派发批次已经租用的 Outbox 消息和条件更新依据。 */
class OutboxClaim {

    private final @NotNull Id messageId;

    private final @NotNull Id outboxId;

    private final @Nullable Long handlerAttempt;

    private final @Nullable RetryRule handlerRetryRule;

    private final @NotNull String leaseId;

    private final @NotNull TreeCode messageCode;

    private final @Nullable TreeCode targetHandlerCode;

    private final boolean routeRequired;

    private final byte @NotNull [] envelope;

    private final long attemptCount;

    private final long version;

    private @NotNull OutboxStatus status = OutboxStatus.SENDING;

    private @Nullable Instant availableAt;

    private @Nullable Instant sentAt;

    private @Nullable String lastError;

    /** 创建已被当前派发批次改为 {@link OutboxStatus#SENDING} 的领取结果。 */
    OutboxClaim(
            @NotNull Id outboxId,
            @NotNull Id messageId,
            @NotNull TreeCode messageCode,
            boolean routeRequired,
            byte @NotNull [] envelope,
            long attemptCount,
            @NotNull String leaseId,
            long version,
            @Nullable TreeCode targetHandlerCode,
            @Nullable Long handlerAttempt,
            @Nullable RetryRule handlerRetryRule) {
        this.outboxId = Objects.requireNonNull(outboxId, "Outbox 标识不能为空");
        this.targetHandlerCode = targetHandlerCode;
        this.handlerAttempt = handlerAttempt;
        this.handlerRetryRule = handlerRetryRule;
        this.messageId = Objects.requireNonNull(messageId, "Id 不能为空");
        this.messageCode = Objects.requireNonNull(messageCode, "消息编码不能为空");
        this.routeRequired = routeRequired;
        this.envelope = Arrays.copyOf(Objects.requireNonNull(envelope, "消息信封不能为空"), envelope.length);
        this.attemptCount = attemptCount;
        this.leaseId = Objects.requireNonNull(leaseId, "Outbox 租约标识不能为空");
        this.version = version;
    }

    boolean routeRequired() {
        return routeRequired;
    }

    @NotNull
    Id outboxId() {
        return outboxId;
    }

    @Nullable
    TreeCode targetHandlerCode() {
        return targetHandlerCode;
    }

    @Nullable
    Long handlerAttempt() {
        return handlerAttempt;
    }

    @Nullable
    RetryRule handlerRetryRule() {
        return handlerRetryRule;
    }

    /** @return 原业务消息标识 */
    @NotNull
    Id messageId() {
        return messageId;
    }

    /** @return RabbitMQ routing key 使用的消息编码 */
    @NotNull
    TreeCode messageCode() {
        return messageCode;
    }

    /** @return 已序列化业务消息信封的副本 */
    byte @NotNull [] envelope() {
        return Arrays.copyOf(envelope, envelope.length);
    }

    /** @return 包含本次领取的累计发布次数 */
    long attemptCount() {
        return attemptCount;
    }

    /** @return 当前派发批次的租约标识 */
    @NotNull
    String leaseId() {
        return leaseId;
    }

    /** @return 领取后的数据库版本 */
    long version() {
        return version;
    }

    /** 在 RabbitMQ 确认后记录本次租约的成功结果。 */
    OutboxClaim sent(@NotNull Instant at) {
        OutboxClaim result = new OutboxClaim(
                outboxId,
                messageId,
                messageCode,
                routeRequired,
                envelope,
                attemptCount,
                leaseId,
                version,
                targetHandlerCode,
                handlerAttempt,
                handlerRetryRule);
        result.status = OutboxStatus.SENT;
        result.sentAt = Objects.requireNonNull(at, "Outbox 确认时间不能为空");
        return result;
    }

    /** 记录本次租约失败及业务层确定的下一次尝试时间。 */
    OutboxClaim failed(@NotNull Instant nextAttemptAt, @NotNull String error) {
        OutboxClaim result = new OutboxClaim(
                outboxId,
                messageId,
                messageCode,
                routeRequired,
                envelope,
                attemptCount,
                leaseId,
                version,
                targetHandlerCode,
                handlerAttempt,
                handlerRetryRule);
        result.status = OutboxStatus.FAILED;
        result.availableAt = Objects.requireNonNull(nextAttemptAt, "Outbox 重试时间不能为空");
        result.lastError = Objects.requireNonNull(error, "Outbox 失败摘要不能为空");
        return result;
    }

    /** @return 本次租约的业务处理结果 */
    @NotNull
    OutboxStatus status() {
        return status;
    }

    /** @return 失败后确定的下一次尝试时间；成功时未修改 */
    @Nullable
    Instant availableAt() {
        return availableAt;
    }

    /** @return RabbitMQ 确认时间；未确认时为空 */
    @Nullable
    Instant sentAt() {
        return sentAt;
    }

    /** @return 本次失败摘要；成功时为空 */
    @Nullable
    String lastError() {
        return lastError;
    }
}
