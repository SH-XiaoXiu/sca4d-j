package com.sca4d.core.spring.logging;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 把一次调用、当前执行主体和请求的版本信息组合为紧凑的对象式日志上下文，注册为 {@code %context}。
 *
 * <p>只读取日志事件的 MDC：{@code callId}、{@code subjectId}、{@code accountId}、{@code principalId}，
 * 以及版本拦截器写入的 {@code clientName}、{@code clientVersion}、{@code clientBuild} 和 {@code serverBuild}。
 */
public final class LogContextConverter extends ClassicConverter {

    private static final String ACCOUNT_ID = "accountId";

    private static final String CALL_ID = "callId";

    private static final String CLIENT_BUILD = "clientBuild";

    private static final String CLIENT_NAME = "clientName";

    private static final String CLIENT_VERSION = "clientVersion";

    private static final String PRINCIPAL_ID = "principalId";

    private static final String SERVER_BUILD = "serverBuild";

    private static final String SUBJECT_ID = "subjectId";

    /** 创建日志上下文转换器。 */
    public LogContextConverter() {
    }

    @Override
    public String convert(ILoggingEvent event) {
        Map<String, String> context = event.getMDCPropertyMap();
        String callId = context.get(CALL_ID);
        return "Call[" + valueOrDash(callId) + "] " + actor(context, callId != null) + client(context)
                + server(context);
    }

    /** 请求带有客户端版本时追加 {@code Client[名称@发布版本 build=构建号]}，没有客户端名称时不输出。 */
    private static String client(Map<String, String> context) {
        String name = context.get(CLIENT_NAME);
        if (name == null) {
            return "";
        }
        return " Client[" + name + "@" + context.get(CLIENT_VERSION) + " build="
                + context.getOrDefault(CLIENT_BUILD, "unknown") + "]";
    }

    /** 请求经过版本拦截器时追加 {@code Server[构建号]}，其他日志不输出。 */
    private static String server(Map<String, String> context) {
        String build = context.get(SERVER_BUILD);
        return build == null ? "" : " Server[" + build + "]";
    }

    private static String actor(Map<String, String> context, boolean requestCall) {
        List<String> identities = new ArrayList<>(3);
        addIdentity(identities, "Subject", context.get(SUBJECT_ID));
        addIdentity(identities, "Account", context.get(ACCOUNT_ID));
        addIdentity(identities, "Principal", context.get(PRINCIPAL_ID));
        if (identities.isEmpty()) {
            return requestCall ? "Actor[anonymous]" : "Actor[system]";
        }
        return "Actor[" + String.join(" / ", identities) + "]";
    }

    private static void addIdentity(List<String> identities, String type, String id) {
        if (id != null && !id.isBlank()) {
            identities.add(type + "#" + id);
        }
    }

    private static String valueOrDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }
}
