package com.sca4d.web.realtime.ticket;

import com.sca4d.core.api.authentication.Session;
import com.sca4d.core.spring.gateway.TrustedGatewayRequest;
import com.sca4d.web.realtime.config.WebRealtimeProperties;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.util.MultiValueMap;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.WebUtils;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 在 HTTP Upgrade 前校验 Origin，并原子消费一次性票据绑定 Session。 */
@ApiStatus.Internal
public class TicketHandshakeInterceptor implements HandshakeInterceptor {

    private static final Logger LOG = LoggerFactory.getLogger(TicketHandshakeInterceptor.class);

    /** 握手完成后保存 `Session` 的属性键。 */
    public static final String SESSION_ATTRIBUTE = TicketHandshakeInterceptor.class.getName() + ".session";

    /** 握手完成后保存远端 IP 的属性键。 */
    public static final String IP_ATTRIBUTE = TicketHandshakeInterceptor.class.getName() + ".ip";

    private final @NotNull RedisTicketService tickets;

    private final @NotNull List<@NotNull String> allowedOrigins;

    private final boolean allowMissingOrigin;

    /** 创建使用明确 Origin 列表和 Redis 票据服务的握手拦截器。 */
    public TicketHandshakeInterceptor(
            @NotNull RedisTicketService tickets,
            @NotNull WebRealtimeProperties properties) {
        this.tickets = Objects.requireNonNull(tickets, "Web Realtime 票据服务不能为空");
        WebRealtimeProperties checked = Objects.requireNonNull(properties, "Web Realtime 配置不能为空");
        this.allowedOrigins = checked.getAllowedOrigins();
        this.allowMissingOrigin = checked.isAllowMissingOrigin();
    }

    /**
     * 校验 Origin 和唯一 ticket 参数，成功时把权威 Session 放入握手属性。
     * Origin 不在允许列表、缺少或重复 ticket、ticket 失效或已被消费时返回 403，客户端应重新签发票据而不是原样重试。
     * 没有 Origin 头时，只有配置允许原生客户端握手才继续检查票据。
     * Origin 与请求自身的来源（协议、主机、端口）相同时按同源接受：经 Gateway 转发的握手，客户端没有 Origin 时
     * Reactor Netty 会按上游地址补出这个同源值，不接受它就会拒绝所有不带 Origin 的原生客户端。
     */
    @Override
    public boolean beforeHandshake(
            @NotNull ServerHttpRequest request,
            @NotNull ServerHttpResponse response,
            @NotNull WebSocketHandler wsHandler,
            @NotNull Map<String, Object> attributes) {
        String origin = request.getHeaders().getOrigin();
        boolean originAccepted = origin == null
                ? allowMissingOrigin
                : allowedOrigins.contains(origin) || WebUtils.isSameOrigin(request);
        if (!originAccepted) {
            LOG.debug("WebSocket 握手来源不在允许列表 | origin={}", origin);
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        MultiValueMap<String, String> query = UriComponentsBuilder.fromUri(request.getURI())
                .build()
                .getQueryParams();
        List<String> ticketValues = query.get("ticket");
        if (ticketValues == null || ticketValues.size() != 1) {
            LOG.debug("WebSocket 握手缺少唯一票据 | count={}", ticketValues == null ? 0 : ticketValues.size());
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        Session session = tickets.consume(ticketValues.getFirst(), request.getURI().getPath())
                .orElse(null);
        if (session == null) {
            LOG.debug("WebSocket 握手票据无效或已使用 | path={}", request.getURI().getPath());
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        attributes.put(SESSION_ATTRIBUTE, session);
        attributes.put(IP_ATTRIBUTE, clientAddress(request));
        response.getHeaders().set(HttpHeaders.CACHE_CONTROL, "no-store");
        return true;
    }

    /** 握手完成后没有额外状态需要保留。 */
    @Override
    public void afterHandshake(
            @NotNull ServerHttpRequest request,
            @NotNull ServerHttpResponse response,
            @NotNull WebSocketHandler wsHandler,
            @Nullable Exception exception) {
    }

    /** 可信 Gateway 转发时返回真实客户端地址，否则返回连接地址，供 CONNECT 按 IP 限流使用。 */
    private static @NotNull String clientAddress(@NotNull ServerHttpRequest request) {
        if (request instanceof ServletServerHttpRequest servletRequest) {
            return TrustedGatewayRequest.clientIp(servletRequest.getServletRequest());
        }
        return remoteAddress(request.getRemoteAddress());
    }

    /** 返回远端 IP；地址未解析时保留主机文本。 */
    private static @NotNull String remoteAddress(InetSocketAddress remote) {
        if (remote == null) {
            return "unknown";
        }
        return remote.getAddress() == null
                ? remote.getHostString()
                : remote.getAddress().getHostAddress();
    }
}
