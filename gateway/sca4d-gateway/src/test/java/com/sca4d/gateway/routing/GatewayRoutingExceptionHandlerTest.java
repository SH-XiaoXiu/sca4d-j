package com.sca4d.gateway.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.netty.http.client.PrematureCloseException;

import java.net.ConnectException;

/** 验证 Gateway 把连接 Server 失败转换为 502，并让上游中断的 SSE 响应正常结束。 */
class GatewayRoutingExceptionHandlerTest {

    private final GatewayRoutingExceptionHandler handler = new GatewayRoutingExceptionHandler();

    @Test
    @DisplayName("响应未提交时连接 Server 失败返回 502")
    void returnsBadGatewayWhenServerConnectionFails() {
        MockServerWebExchange exchange = exchange();

        handler.handle(exchange, new ConnectException("refused")).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    @DisplayName("SSE 响应已提交后上游中断时正常结束，由客户端重连")
    void completesCommittedEventStreamWhenUpstreamCloses() {
        MockServerWebExchange exchange = exchange();
        exchange.getResponse().getHeaders().setContentType(MediaType.TEXT_EVENT_STREAM);
        exchange.getResponse().setComplete().block();

        assertThat(handler.handle(exchange, PrematureCloseException.TEST_EXCEPTION).blockOptional()).isEmpty();
    }

    @Test
    @DisplayName("非 SSE 响应已提交后上游中断时继续传播异常")
    void propagatesFailureWhenCommittedResponseIsNotEventStream() {
        MockServerWebExchange exchange = exchange();
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        exchange.getResponse().setComplete().block();

        assertThatThrownBy(() -> handler.handle(exchange, PrematureCloseException.TEST_EXCEPTION).block())
                .hasCause(PrematureCloseException.TEST_EXCEPTION);
    }

    private static MockServerWebExchange exchange() {
        return MockServerWebExchange.from(MockServerHttpRequest.get("/api/events").build());
    }
}
