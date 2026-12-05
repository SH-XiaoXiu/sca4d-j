package com.sca4d.web.realtime.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sca4d.web.realtime.config.WebRealtimeProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

/** 验证握手的来源检查：不在列表且不同源的 Origin 返回 403；没有 Origin 时只有允许原生客户端才继续检查票据。 */
class TicketHandshakeInterceptorTest {

    @Test
    @DisplayName("没有 Origin 的握手默认拒绝，允许原生客户端后进入票据检查，陌生 Origin 仍然拒绝")
    void acceptsMissingOriginOnlyWhenConfigured() {
        RedisTicketService tickets = mock(RedisTicketService.class);
        when(tickets.consume(any(), any())).thenReturn(Optional.empty());
        WebRealtimeProperties properties = new WebRealtimeProperties();
        properties.setAllowedOrigins(List.of("https://web.example.com"));

        ServerHttpResponse denied = mock(ServerHttpResponse.class);
        assertThat(handshake(new TicketHandshakeInterceptor(tickets, properties), null, denied)).isFalse();
        verify(denied).setStatusCode(HttpStatus.FORBIDDEN);
        verify(tickets, never()).consume(any(), any());

        properties.setAllowMissingOrigin(true);
        assertThat(handshake(new TicketHandshakeInterceptor(tickets, properties), null, mock(ServerHttpResponse.class)))
                .isFalse();
        verify(tickets).consume("t-1", "/events/ws");

        ServerHttpResponse foreign = mock(ServerHttpResponse.class);
        assertThat(handshake(new TicketHandshakeInterceptor(tickets, properties), "https://evil.example.com", foreign))
                .isFalse();
        verify(foreign).setStatusCode(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("Origin 与请求自身来源相同时按同源进入票据检查，端口或协议不同仍然拒绝")
    void acceptsSameOriginRequestedThroughGateway() {
        RedisTicketService tickets = mock(RedisTicketService.class);
        when(tickets.consume(any(), any())).thenReturn(Optional.empty());
        WebRealtimeProperties properties = new WebRealtimeProperties();
        properties.setAllowedOrigins(List.of("https://web.example.com"));
        TicketHandshakeInterceptor interceptor = new TicketHandshakeInterceptor(tickets, properties);

        assertThat(handshake(interceptor, "http://localhost", mock(ServerHttpResponse.class))).isFalse();
        verify(tickets).consume("t-1", "/events/ws");

        ServerHttpResponse otherPort = mock(ServerHttpResponse.class);
        assertThat(handshake(interceptor, "http://localhost:8080", otherPort)).isFalse();
        verify(otherPort).setStatusCode(HttpStatus.FORBIDDEN);
        ServerHttpResponse otherScheme = mock(ServerHttpResponse.class);
        assertThat(handshake(interceptor, "https://localhost", otherScheme)).isFalse();
        verify(otherScheme).setStatusCode(HttpStatus.FORBIDDEN);
        verify(tickets, times(1)).consume(any(), any());
    }

    private static boolean handshake(
            TicketHandshakeInterceptor interceptor,
            String origin,
            ServerHttpResponse response) {
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        HttpHeaders headers = new HttpHeaders();
        if (origin != null) {
            headers.setOrigin(origin);
        }
        when(request.getHeaders()).thenReturn(headers);
        when(request.getURI()).thenReturn(URI.create("http://localhost/events/ws?ticket=t-1"));
        return interceptor.beforeHandshake(request, response, mock(WebSocketHandler.class), new HashMap<>());
    }
}
