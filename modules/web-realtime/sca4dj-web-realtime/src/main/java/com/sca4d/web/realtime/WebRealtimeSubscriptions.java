package com.sca4d.web.realtime;

import com.sca4d.core.api.call.Call;
import com.sca4d.core.api.error.CoreErrorCode;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.webrealtime.WebRealtimeTarget;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 按订阅编码选择应用的 {@link WebRealtimeSubscriptionPolicy}，SSE 和 STOMP 共用同一个入口。 */
@ApiStatus.Internal
public class WebRealtimeSubscriptions {

    private static final Logger LOG = LoggerFactory.getLogger(WebRealtimeSubscriptions.class);

    /** 单个订阅文本的最大长度，超过时拒绝，不交给策略。 */
    private static final int MAX_SUBSCRIPTION_LENGTH = 512;

    private final @NotNull Map<TreeCode, WebRealtimeSubscriptionPolicy> policies;

    /**
     * 按编码建立策略表。
     *
     * @param policies 应用提供的全部订阅策略
     * @throws IllegalStateException 编码包含通配符，或两个策略使用相同编码时抛出
     */
    public WebRealtimeSubscriptions(@NotNull List<? extends @NotNull WebRealtimeSubscriptionPolicy> policies) {
        Map<TreeCode, WebRealtimeSubscriptionPolicy> indexed = new LinkedHashMap<>();
        for (WebRealtimeSubscriptionPolicy policy : Objects.requireNonNull(policies, "订阅策略不能为空")) {
            TreeCode code = Objects.requireNonNull(policy.code(), "订阅策略编码不能为空");
            if (code.nodes().contains("*")) {
                throw new IllegalStateException("订阅策略编码不能包含通配符: " + code);
            }
            if (indexed.putIfAbsent(code, policy) != null) {
                throw new IllegalStateException("多个订阅策略使用了相同编码: " + code);
            }
        }
        this.policies = Map.copyOf(indexed);
        LOG.debug("Web Realtime 订阅策略注册完成 | policyCount={}", this.policies.size());
    }

    /**
     * 授权一个订阅，订阅写成 {@code <code>:<id>}，只按第一个冒号拆分，{@code id} 可以包含冒号。
     *
     * @param call 当前请求或 STOMP 帧的 Call
     * @param subscription 浏览器提交的订阅文本
     * @return 策略返回的 Resource 或 Topic 目标
     * @throws BusinessException 格式无效、编码没有对应策略或策略认为 {@code id} 无效时抛出，错误码为
     *         {@code VALIDATION_FAILED}，HTTP 响应为 400；策略自己抛出的权限等异常原样传出
     * @throws IllegalStateException 策略返回了 Resource 和 Topic 以外的目标时抛出
     */
    public @NotNull WebRealtimeTarget authorize(@NotNull Call call, @NotNull String subscription) {
        String value = Objects.requireNonNull(subscription, "订阅不能为空");
        int separator = value.indexOf(':');
        if (value.length() > MAX_SUBSCRIPTION_LENGTH || separator <= 0 || separator == value.length() - 1) {
            LOG.trace("订阅格式无效 | length={}", value.length());
            throw new BusinessException(CoreErrorCode.VALIDATION_FAILED);
        }
        TreeCode code;
        try {
            code = TreeCode.ofSlash(value.substring(0, separator));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(CoreErrorCode.VALIDATION_FAILED, exception);
        }
        WebRealtimeSubscriptionPolicy policy = policies.get(code);
        if (policy == null) {
            LOG.trace("订阅编码没有对应策略 | code={}", code);
            throw new BusinessException(CoreErrorCode.VALIDATION_FAILED);
        }
        WebRealtimeTarget target;
        try {
            target = policy.authorize(Objects.requireNonNull(call, "Call 不能为空"), value.substring(separator + 1));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(CoreErrorCode.VALIDATION_FAILED, exception);
        }
        if (target.type() != WebRealtimeTarget.Type.RESOURCE && target.type() != WebRealtimeTarget.Type.TOPIC) {
            throw new IllegalStateException("订阅策略只能返回 Resource 或 Topic 目标");
        }
        LOG.trace("订阅已授权 | code={} targetType={}", code, target.type());
        return target;
    }
}
