package com.sca4d.core.api.webrealtime;

import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.messaging.DispatchPolicy;
import com.sca4d.core.api.messaging.DispatchReceipt;
import org.jetbrains.annotations.NotNull;

/** 向浏览器实时连接发布允许丢失且不回放的消息。 */
public interface WebRealtimePublisher {

    /**
     * 发布实时消息。投递时机由 policy 决定：`DispatchPolicy.afterCommit()` 在事务提交后投递，没有事务时立即投递；回滚时不投递。
     *
     * @param target 由共享索引解析的目标
     * @param event 发送给浏览器的业务事件
     * @param policy 投递时机，通常使用 `DispatchPolicy.afterCommit()`
     */
    @NotNull
    DispatchReceipt publish(
            @NotNull WebRealtimeTarget target,
            @NotNull Event<?> event,
            @NotNull DispatchPolicy policy);

    /**
     * 撤销目标匹配的全部连接：同步删除共享索引，使这些连接立即收不到后续消息，再通知所在节点关闭连接。
     * 存在活跃事务时在提交后执行，否则立即执行。
     *
     * <p>用于 RBAC 之外由应用自己判断的授权发生变化后，例如成员关系被移除。浏览器的连接被关闭后重新建连，
     * 重新建连时订阅会被重新授权。关闭通知允许丢失，丢失时连接在下一次租约续期时发现索引已删除并自行关闭。
     *
     * @param target 要撤销的目标；Account、Subject、Principal、Session、Resource、Topic 均可
     */
    void revoke(@NotNull WebRealtimeTarget target);
}
