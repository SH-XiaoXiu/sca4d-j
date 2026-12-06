package com.sca4d.web.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sca4d.core.api.call.Call;
import com.sca4d.core.api.error.CoreErrorCode;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.webrealtime.WebRealtimeTarget;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

class WebRealtimeSubscriptionsTest {

    private final Call call = mock(Call.class);

    @Test
    @DisplayName("按订阅编码精确选择策略，只按第一个冒号拆分，标识可以包含冒号")
    void routesByCodeAndKeepsEverythingAfterFirstColonAsId() {
        WebRealtimeTarget target = WebRealtimeTarget.topic("room:1:2");
        WebRealtimeSubscriptionPolicy rooms = policy("DOC/ROOM", "1:2", target);
        WebRealtimeSubscriptionPolicy devices = policy("IOT/DEVICE", "9", WebRealtimeTarget.topic("device:9"));
        WebRealtimeSubscriptions subscriptions = new WebRealtimeSubscriptions(List.of(devices, rooms));

        assertThat(subscriptions.authorize(call, "DOC/ROOM:1:2")).isEqualTo(target);
    }

    @Test
    @DisplayName("格式无效、编码不合法或没有对应策略的订阅被拒绝")
    void rejectsMalformedAndUnknownSubscriptions() {
        WebRealtimeSubscriptions subscriptions = new WebRealtimeSubscriptions(
                List.of(policy("IOT/DEVICE", "9", WebRealtimeTarget.topic("device:9"))));

        for (String subscription : List.of("IOT/DEVICE", ":9", "IOT/DEVICE:", "IOT/*:9", "IOT:9", "iot device:9")) {
            assertThatThrownBy(() -> subscriptions.authorize(call, subscription))
                    .as(subscription)
                    .isInstanceOf(BusinessException.class);
        }
        assertThatThrownBy(() -> subscriptions.authorize(call, "IOT/DEVICE:" + "9".repeat(600)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("策略认为标识无效时转换为校验失败，权限异常原样传出")
    void translatesInvalidIdsButKeepsPermissionFailures() {
        WebRealtimeSubscriptionPolicy policy = mock(WebRealtimeSubscriptionPolicy.class);
        when(policy.code()).thenReturn(TreeCode.ofSlash("IOT/DEVICE"));
        when(policy.authorize(any(Call.class), eq("bad"))).thenThrow(new IllegalArgumentException("bad"));
        BusinessException denied = new BusinessException(CoreErrorCode.PERMISSION_DENIED);
        when(policy.authorize(any(Call.class), eq("1"))).thenThrow(denied);
        WebRealtimeSubscriptions subscriptions = new WebRealtimeSubscriptions(List.of(policy));

        assertThatThrownBy(() -> subscriptions.authorize(call, "IOT/DEVICE:bad"))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(CoreErrorCode.VALIDATION_FAILED));
        assertThatThrownBy(() -> subscriptions.authorize(call, "IOT/DEVICE:1")).isSameAs(denied);
    }

    @Test
    @DisplayName("策略返回 Resource 和 Topic 以外的目标时拒绝，避免订阅身份目标")
    void rejectsIdentityTargetsFromPolicy() {
        WebRealtimeSubscriptions subscriptions = new WebRealtimeSubscriptions(
                List.of(policy("BILLING/ACCOUNT", "999", WebRealtimeTarget.account(999))));

        assertThatThrownBy(() -> subscriptions.authorize(call, "BILLING/ACCOUNT:999"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("两个策略使用相同编码或编码包含通配符时启动失败")
    void rejectsAmbiguousPolicyCodes() {
        WebRealtimeSubscriptionPolicy first = policy("IOT/DEVICE", "1", WebRealtimeTarget.topic("a"));
        WebRealtimeSubscriptionPolicy second = policy("IOT/DEVICE", "2", WebRealtimeTarget.topic("b"));
        WebRealtimeSubscriptionPolicy wildcard = policy("IOT/*", "3", WebRealtimeTarget.topic("c"));

        assertThatThrownBy(() -> new WebRealtimeSubscriptions(List.of(first, second)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new WebRealtimeSubscriptions(List.of(wildcard)))
                .isInstanceOf(IllegalStateException.class);
    }

    /** 创建只负责一个编码、只授权指定 id 的策略。 */
    private WebRealtimeSubscriptionPolicy policy(String code, String id, WebRealtimeTarget target) {
        WebRealtimeSubscriptionPolicy policy = mock(WebRealtimeSubscriptionPolicy.class);
        when(policy.code()).thenReturn(TreeCode.ofSlash(code));
        when(policy.authorize(any(Call.class), eq(id))).thenReturn(target);
        return policy;
    }
}
