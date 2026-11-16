package com.sca4d.web.realtime.sse;

import com.sca4d.core.api.authentication.Session;
import com.sca4d.core.api.error.exception.BusinessException;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/** 使用已经认证的 Session 建立由共享索引路由的 Server-Sent Events 连接。 */
public interface WebRealtimeSseConnector extends AutoCloseable {

    /**
     * 建立自动订阅当前 Account、Subject、Principal、Session 和 Connection 的 SSE 连接。
     *
     * @param session 已认证 Session
     * @return 已登记共享索引并开始串行写出的 SseEmitter
     */
    @CheckReturnValue
    @NotNull
    SseEmitter connect(@NotNull Session session);

    /**
     * 建立同时订阅身份目标及指定 Resource、Topic 的 SSE 连接。
     *
     * <p>订阅写成 {@code <code>:<id>}，由模块在当前请求的 Call 中交给对应的
     * {@link com.sca4d.web.realtime.WebRealtimeSubscriptionPolicy} 授权。任一订阅授权失败时整条连接都不建立，
     * 异常原样抛出。订阅集合在连接期间固定，需要变化时关闭连接后重新授权建连。登记失败时清理本机连接和共享索引。
     *
     * @param session 已认证 Session
     * @param subscriptions 浏览器提交的订阅，数量不能超过 {@code sca4dj.web-realtime.sse-max-subscriptions}
     * @return 已登记共享索引并开始串行写出的 SseEmitter
     * @throws IllegalStateException 当前线程不在受管理的 Call 中时抛出
     * @throws BusinessException 订阅过多、格式无效或编码没有对应策略时抛出，错误码为 {@code VALIDATION_FAILED}，HTTP 响应为 400
     */
    @CheckReturnValue
    @NotNull
    SseEmitter connect(@NotNull Session session, @NotNull List<@NotNull String> subscriptions);

    /** 关闭当前进程的全部 SSE 连接、心跳和写出任务。 */
    @Override
    void close();
}
