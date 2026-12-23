package com.sca4d.core.api.messaging;

import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.message.Command;
import com.sca4d.core.api.message.Message;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;

/** 把业务 Message 按指定策略交给应用选择的消息总线。 */
public interface MessageBus {

    /**
     * 分发消息。
     *
     * @return 当前调用已经完成的 Broker、事务回调或 Outbox 登记结果
     */
    @CheckReturnValue
    @NotNull
    DispatchReceipt dispatch(@NotNull Message message, @NotNull DispatchPolicy policy);

    /** 按指定策略向唯一的逻辑处理者发送命令。 */
    @CheckReturnValue
    default @NotNull DispatchReceipt send(@NotNull Command command, @NotNull DispatchPolicy policy) {
        return dispatch(command, policy);
    }

    /** 按指定策略向独立订阅者发布业务事实，允许没有订阅者。 */
    @CheckReturnValue
    default @NotNull DispatchReceipt publish(@NotNull Event<?> event, @NotNull DispatchPolicy policy) {
        return dispatch(event, policy);
    }
}
