package com.sca4d.core.api.concurrent;

import cn.hutool.crypto.digest.DigestUtil;
import com.sca4d.core.api.annotation.Idempotent;
import com.sca4d.core.api.call.CallExecution;
import com.sca4d.core.api.call.CallLifecycle;
import com.sca4d.core.api.call.CallOutcome;
import com.sca4d.core.api.call.CallValueResolverLookup;
import com.sca4d.core.api.call.NoCallValueResolver;
import com.sca4d.core.api.call.SPICallValueResolver;
import com.sca4d.core.api.concurrent.exception.IdempotencyInProgressException;
import com.sca4d.core.api.concurrent.exception.IdempotencyKeyConflictException;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.exception.CoreApiException;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.utils.DurationUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** 执行 `@Idempotent` 的处理权取得、结果重放、成功保存和失败释放。 */
public class IdempotencyCallInterceptor implements CallLifecycle.Around {

    private static final Logger LOG = LoggerFactory.getLogger(IdempotencyCallInterceptor.class);

    /** 幂等处理权节点编码。 */
    public static final TreeCode CODE = TreeCode.of("CALL/IDEMPOTENCY");

    private final ScheduledExecutorService renewalScheduler;

    private final CallValueResolverLookup resolverLookup;

    private final Duration defaultRetention;

    private final Duration processingTtl;

    private final Duration retryAfter;

    private final IdempotencyFingerprints fingerprints;

    private final IdempotencyStore idempotencyStore;

    private final SPICallValueResolver expressionResolver;

    /**
     * 创建幂等调用执行器。
     *
     * @param idempotencyStore 幂等处理中状态和成功结果存储
     * @param resolverLookup 幂等键解析器查找入口
     * @param fingerprints 方法实参规范化和摘要入口
     * @param processingTtl 处理中记录的租约
     * @param retryAfter 仍在处理中时建议等待的时间
     * @param renewalScheduler 异步调用处理权续期的受管理调度器
     */
    public IdempotencyCallInterceptor(
            @NotNull IdempotencyStore idempotencyStore,
            @NotNull CallValueResolverLookup resolverLookup,
            @NotNull SPICallValueResolver expressionResolver,
            @NotNull IdempotencyFingerprints fingerprints,
            @NotNull Duration processingTtl,
            @NotNull Duration retryAfter,
            @NotNull Duration defaultRetention,
            @NotNull ScheduledExecutorService renewalScheduler) {
        this.idempotencyStore = Objects.requireNonNull(idempotencyStore, "幂等结果存储不能为空");
        this.resolverLookup = Objects.requireNonNull(resolverLookup, "调用值解析器目录不能为空");
        this.expressionResolver = Objects.requireNonNull(expressionResolver, "注解表达式解析器不能为空");
        this.fingerprints = Objects.requireNonNull(fingerprints, "幂等参数指纹入口不能为空");
        this.processingTtl = DurationUtils.requirePositive(processingTtl, "幂等处理租约");
        this.retryAfter = DurationUtils.requirePositive(retryAfter, "幂等建议重试时间");
        this.defaultRetention = DurationUtils.requirePositive(defaultRetention, "幂等结果默认保留期");
        this.renewalScheduler = Objects.requireNonNull(renewalScheduler, "幂等续期调度器不能为空");
    }

    /** 兼容直接组装 Core 拦截器的调用方，默认成功结果保留一天。 */
    public IdempotencyCallInterceptor(
            @NotNull IdempotencyStore idempotencyStore,
            @NotNull CallValueResolverLookup resolverLookup,
            @NotNull SPICallValueResolver expressionResolver,
            @NotNull IdempotencyFingerprints fingerprints,
            @NotNull Duration processingTtl,
            @NotNull Duration retryAfter,
            @NotNull ScheduledExecutorService renewalScheduler) {
        this(
                idempotencyStore,
                resolverLookup,
                expressionResolver,
                fingerprints,
                processingTtl,
                retryAfter,
                Duration.ofDays(1),
                renewalScheduler);
    }

    @Override
    public @NotNull TreeCode code() {
        return CODE;
    }

    @Override
    public boolean supports(@NotNull CallExecution execution) {
        return execution.declaration(Idempotent.class).isPresent();
    }

    /**
     * 对声明 {@link Idempotent} 的同步方法执行幂等控制。首次调用取得处理权后执行内层方法并保存成功结果；
     * 相同键和指纹的已完成调用直接返回保存的结果，存储返回处理中状态时抛出 IdempotencyInProgressException，返回冲突状态时抛出 IdempotencyKeyConflictException。
     * 方法返回 Future 或 CompletionStage 时直接抛出 IllegalStateException，不取得处理权。
     *
     * @param execution 当前方法执行上下文，包含声明、方法和客户端键
     * @param next 内层调用，只会在取得处理权后执行一次
     * @return 内层结果，或重放的已保存结果
     */
    @Override
    public @NotNull CallOutcome around(@NotNull CallExecution execution, @NotNull CallLifecycle.Next next) {
        CallExecution checked = Objects.requireNonNull(execution, "方法执行不能为空");
        Idempotent idempotent = checked.declaration(Idempotent.class).orElseThrow();
        Class<?> returnType = checked.method().getReturnType();
        if (Future.class.isAssignableFrom(returnType) || CompletionStage.class.isAssignableFrom(returnType)) {
            throw new IllegalStateException("幂等方法不能返回 Future 或 CompletionStage");
        }

        // 在执行方法之前取得处理权；只有相同方法、参数和客户端键才允许重放。
        IdempotencyKey clientKey = resolveKey(idempotent, checked);
        IdempotencyKey key = scopedKey(checked, clientKey);
        Duration retention = retention(idempotent);
        String fingerprint = fingerprint(checked);
        IdempotencyBeginResult<?> begin = idempotencyStore.begin(
                key,
                fingerprint,
                checked.resultType(),
                processingTtl,
                retryAfter);

        // 已有完成结果时直接重放，不再执行业务方法；处理中或指纹冲突时拒绝本次调用，避免重复执行或覆盖已有请求。
        if (begin.status() == IdempotencyBeginStatus.REPLAY) {
            LOG.trace(
                    "调用复用幂等结果 | callId={} method={}",
                    checked.call().callId(),
                    checked.invocationName());
            return CallOutcome.replayed(begin.replayResult());
        }
        if (begin.status() == IdempotencyBeginStatus.IN_PROGRESS) {
            throw new IdempotencyInProgressException(begin.retryAfter());
        }
        if (begin.status() == IdempotencyBeginStatus.CONFLICT) {
            throw new IdempotencyKeyConflictException();
        }
        String token = Objects.requireNonNull(begin.token(), "幂等 ACQUIRED 结果缺少所有权 token");
        LOG.trace(
                "调用已取得幂等处理权 | callId={} method={}",
                checked.call().callId(),
                checked.invocationName());

        // 内层方法抛出异常时释放处理权并原样抛出，下次同一键的调用可以重新执行。
        CallOutcome outcome;
        try {
            outcome = Objects.requireNonNull(next.proceed(), "幂等内层结果不能为空");
        } catch (RuntimeException | Error failure) {
            release(key, token, failure, checked);
            throw failure;
        }

        // 内层以 CallOutcome 返回的失败同样释放处理权且不保存结果，之后相同请求会重新执行。
        Throwable executionFailure = outcome.error();
        if (executionFailure != null) {
            release(
                    key,
                    token,
                    executionFailure,
                    checked);
            return outcome;
        }
        if (outcome.result() instanceof Future<?> || outcome.result() instanceof CompletionStage<?>) {
            throw new IllegalStateException("业务调用已完成，但 Future 或 CompletionStage 不能保存为幂等结果");
        }

        // 内层成功要求通过后保存结果，保存失败由生命周期保留为完成失败。
        boolean stored = idempotencyStore.succeed(
                key,
                token,
                fingerprint,
                outcome.result(),
                checked.resultType(),
                retention);
        if (!stored) {
            throw new IllegalStateException("业务调用已完成，但当前请求未能保存幂等结果");
        }
        LOG.trace(
                "调用已保存幂等结果 | callId={} method={}",
                checked.call().callId(),
                checked.invocationName());
        return outcome;
    }

    /** 异步持有幂等处理权直到内层 CompletionStage 最终完成。 */
    @Override
    public @NotNull CompletionStage<CallOutcome> aroundAsync(
            @NotNull CallExecution execution,
            @NotNull CallLifecycle.AsyncNext next) {
        CallExecution checked = Objects.requireNonNull(execution, "方法执行不能为空");
        Idempotent idempotent = checked.declaration(Idempotent.class).orElseThrow();
        IdempotencyKey key = scopedKey(checked, resolveKey(idempotent, checked));
        Duration retention = retention(idempotent);
        String fingerprint = fingerprint(checked);
        IdempotencyBeginResult<?> begin = idempotencyStore.begin(
                key,
                fingerprint,
                checked.resultType(),
                processingTtl,
                retryAfter);
        if (begin.status() == IdempotencyBeginStatus.REPLAY) {
            return CompletableFuture.completedFuture(CallOutcome.replayed(begin.replayResult()));
        }
        if (begin.status() == IdempotencyBeginStatus.IN_PROGRESS) {
            throw new IdempotencyInProgressException(begin.retryAfter());
        }
        if (begin.status() == IdempotencyBeginStatus.CONFLICT) {
            throw new IdempotencyKeyConflictException();
        }
        String token = Objects.requireNonNull(begin.token(), "幂等 ACQUIRED 结果缺少所有权 token");
        AtomicBoolean completed = new AtomicBoolean();
        AtomicReference<Throwable> renewalFailure = new AtomicReference<>();
        long interval = Math.max(1L, processingTtl.toMillis() / 3L);
        ScheduledFuture<?> heartbeat;
        try {
            heartbeat = renewalScheduler.scheduleAtFixedRate(() -> {
                if (completed.get() || renewalFailure.get() != null) {
                    return;
                }
                try {
                    if (!idempotencyStore.renew(key, token, processingTtl)) {
                        throw new IllegalStateException("异步幂等处理权已失效");
                    }
                } catch (RuntimeException failure) {
                    renewalFailure.compareAndSet(null, failure);
                    LOG.warn(
                            "异步幂等处理权续期失败 | callId={} method={}",
                            checked.call().callId(),
                            checked.invocationName(),
                            failure);
                    throw failure;
                }
            }, interval, interval, TimeUnit.MILLISECONDS);
        } catch (RuntimeException schedulingFailure) {
            release(key, token, schedulingFailure, checked);
            throw schedulingFailure;
        }
        CompletionStage<CallOutcome> inner;
        try {
            inner = Objects.requireNonNull(next.proceedAsync(), "异步幂等内层结果不能为空");
        } catch (Throwable invocationFailure) {
            completed.set(true);
            heartbeat.cancel(false);
            release(key, token, invocationFailure, checked);
            return CompletableFuture.completedFuture(CallOutcome.failed(invocationFailure));
        }
        return inner.handle((outcome, failure) -> {
            completed.set(true);
            heartbeat.cancel(false);
            if (failure != null) {
                Throwable cause = failure instanceof CompletionException
                        ? failure.getCause()
                        : failure;
                release(key, token, cause, checked);
                return cause instanceof BusinessException
                        ? CallOutcome.denied(cause)
                        : CallOutcome.failed(cause);
            }
            if (outcome == null) {
                IllegalStateException missing = new IllegalStateException("异步幂等内层结果不能为空");
                release(key, token, missing, checked);
                return CallOutcome.failed(missing);
            }
            Throwable executionFailure = outcome.error();
            if (executionFailure != null) {
                release(key, token, executionFailure, checked);
                return outcome;
            }
            Throwable leaseFailure = renewalFailure.get();
            if (leaseFailure != null) {
                release(key, token, leaseFailure, checked);
                return outcome.withCompletionFailure(leaseFailure);
            }
            try {
                if (!idempotencyStore.succeed(
                        key,
                        token,
                        fingerprint,
                        outcome.result(),
                        checked.resultType(),
                        retention)) {
                    return outcome.withCompletionFailure(
                            new IllegalStateException("业务调用已完成，但当前请求未能保存幂等结果"));
                }
                return outcome;
            } catch (RuntimeException failureToStore) {
                return outcome.withCompletionFailure(failureToStore);
            }
        });
    }

    private @NotNull IdempotencyKey resolveKey(
            @NotNull Idempotent idempotent,
            @NotNull CallExecution execution) {
        boolean expression = !idempotent.key().isBlank();
        boolean customResolver = idempotent.keyResolver() != NoCallValueResolver.class;
        if (expression && customResolver) {
            throw new IllegalStateException("幂等 key 与 keyResolver 必须二选一");
        }
        Object resolved = expression
                ? expressionResolver.resolve(idempotent.key(), execution)
                : customResolver
                        ? resolverLookup.resolver(idempotent.keyResolver()).resolve(execution)
                        : execution.call()
                                .input(IdempotencyKey.INPUT)
                                .orElseThrow(() -> new IllegalArgumentException("当前调用没有提供幂等键"));
        return normalizeKey(resolved);
    }

    /** 解析方法覆盖或应用默认的成功结果保留期。 */
    private @NotNull Duration retention(@NotNull Idempotent idempotent) {
        long seconds = idempotent.retentionSeconds();
        return seconds == 0
                ? defaultRetention
                : DurationUtils.requirePositive(Duration.ofSeconds(seconds), "幂等结果保留时间");
    }

    /**
     * 业务调用失败后只释放仍属于当前 token 的处理中记录。
     *
     * @param key 当前方法范围内的幂等键
     * @param token 当前请求取得的所有权 token
     * @param failure 导致当前调用失败的异常
     * @param execution 当前方法执行
     */
    private void release(
            @NotNull IdempotencyKey key,
            @NotNull String token,
            @NotNull Throwable failure,
            @NotNull CallExecution execution) {
        try {
            if (!idempotencyStore.release(key, token)) {
                LOG.warn(
                        "幂等处理中记录未由当前请求释放，将等待自动过期 | callId={} method={}",
                        execution.call().callId(),
                        execution.invocationName());
            }
        } catch (RuntimeException releaseFailure) {
            failure.addSuppressed(releaseFailure);
            LOG.error(
                    "幂等处理中记录释放失败，将等待自动过期 | callId={} method={}",
                    execution.call().callId(),
                    execution.invocationName(),
                    releaseFailure);
        }
    }

    /**
     * 让同一客户端键在不同业务方法中使用互不冲突的存储记录。
     *
     * @param execution 当前方法执行
     * @param key 解析器返回的客户端幂等键
     * @return 包含方法范围的幂等键
     */
    private static @NotNull IdempotencyKey scopedKey(@NotNull CallExecution execution, @NotNull IdempotencyKey key) {
        String identity = execution.call()
                .subject()
                .map(subject -> "subject:" + subject.subjectId())
                .orElse("subject:anonymous");
        identity += execution.call()
                .account()
                .map(account -> ":account:" + account.accountId())
                .orElse(":account:none");
        identity += execution.call()
                .principal()
                .map(principal -> ":principal:" + principal.principalId())
                .orElse(":principal:none");
        return new IdempotencyKey(
                "call."
                        + DigestUtil.sha256Hex(
                                execution.methodSignature())
                        + ":identity:"
                        + DigestUtil.sha256Hex(identity)
                        + ":"
                        + DigestUtil.sha256Hex(key.value()));
    }

    /**
     * 使用方法签名和字段顺序稳定的参数 JSON 生成请求指纹。
     *
     * @param execution 当前方法执行
     * @return 当前方法实参的稳定摘要
     */
    private @NotNull String fingerprint(@NotNull CallExecution execution) {
        return DigestUtil.sha256Hex(
                execution.methodSignature()
                        + ":"
                        + fingerprints.canonicalArguments(execution.arguments()));
    }

    /** 在表达式或解析器边界把允许的幂等键输入转换为领域类型。 */
    private static @NotNull IdempotencyKey normalizeKey(@Nullable Object value) {
        if (value == null) {
            throw new IllegalStateException("幂等键不能为空");
        }
        try {
            return IdempotencyKey.fromValue(value);
        } catch (IllegalArgumentException failure) {
            throw new CoreApiException("幂等键必须是 IdempotencyKey 或非空文本", failure);
        }
    }

}
