package com.sca4d.messaging;

import com.sca4d.core.api.id.Id;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.retry.RetryRule;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.CompletionStage;

/** 传输实现按消息返回独立确认，失败或超时通过异常结束。 */
public interface MessagePublisher {

    /** 发布业务消息。要求路由时，目标未就绪必须报告失败。 */
    @NotNull
    CompletionStage<Void> publish(
            @NotNull Id messageId,
            @NotNull TreeCode messageCode,
            byte @NotNull [] envelope,
            boolean requireRoute);

    /** 将原始消息和已冻结的重试规则只交给指定处理者。 */
    @NotNull
    CompletionStage<Void> publishRetry(
            @NotNull Id outboxId,
            @NotNull Id messageId,
            @NotNull TreeCode handlerCode,
            byte @NotNull [] envelope,
            long attempt,
            @NotNull RetryRule retryRule);

    /** 立即发布和提交回调等待本次确认，失败向调用者报告。 */
    default void send(
            @NotNull Id messageId,
            @NotNull TreeCode messageCode,
            byte @NotNull [] envelope,
            boolean requireRoute) {
        publish(messageId, messageCode, envelope, requireRoute).toCompletableFuture().join();
    }
}
