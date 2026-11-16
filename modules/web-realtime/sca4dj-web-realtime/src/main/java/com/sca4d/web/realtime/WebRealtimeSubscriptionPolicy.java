package com.sca4d.web.realtime;

import com.sca4d.core.api.call.Call;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.webrealtime.WebRealtimeTarget;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;

/**
 * 由具体应用授权一种 Resource 或 Topic 订阅，SSE 连接和 STOMP {@code SUBSCRIBE} 使用同一个策略。
 *
 * <p>浏览器把订阅写成 {@code <code>:<id>}，例如 {@code IOT/DEVICE:123}。模块按 {@code code} 精确选择策略，
 * 把冒号后面的文本原样交给 {@link #authorize(Call, String)}。
 */
public interface WebRealtimeSubscriptionPolicy {

    /**
     * 返回本策略负责的订阅编码，例如 {@code IOT/DEVICE}。
     *
     * @return 不含通配符的固定编码；同一应用内不能有两个策略返回相同编码，否则启动失败
     */
    @NotNull
    TreeCode code();

    /**
     * 检查当前请求或 STOMP 帧的 Session、Principal 与权限，并返回要登记的共享目标。
     *
     * @param call 当前 SSE 请求或 SUBSCRIBE 帧的 Call
     * @param id 订阅中第一个冒号之后的文本，格式由应用定义
     * @return 已授权的 Resource 或 Topic 目标，其他种类的目标会被模块拒绝
     * @throws IllegalArgumentException {@code id} 格式无效时抛出，模块转换为 {@code VALIDATION_FAILED}，SSE 返回 400，STOMP 返回 ERROR 帧
     * @throws RuntimeException 身份或权限不满足时抛出，该订阅和同一 SSE 连接的其余订阅都不会登记
     */
    @CheckReturnValue
    @NotNull
    WebRealtimeTarget authorize(
            @NotNull Call call,
            @NotNull String id);
}
