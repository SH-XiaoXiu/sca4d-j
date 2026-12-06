package com.sca4d.gateway.routing;

import static org.assertj.core.api.Assertions.assertThat;

import com.sca4d.gateway.Sca4dGatewayApplication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.loadbalancer.core.ReactorServiceInstanceLoadBalancer;
import org.springframework.cloud.loadbalancer.support.LoadBalancerClientFactory;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;

/** 验证标准 Spring Cloud Gateway YAML 能够装载默认注册 Server 路由。 */
@SpringBootTest(classes = Sca4dGatewayApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "sca4dj.gateway.secret=test-secret",
        "sca4dj.gateway.backend-service-id=sca4d-server",
        "spring.profiles.active=test"
})
class GatewayRouteConfigurationTest {

    @Autowired
    private RouteLocator routeLocator;

    @Autowired
    private LoadBalancerClientFactory loadBalancerClientFactory;

    @LocalServerPort
    private int port;

    @Test
    @DisplayName("全局 CORS 配置允许 SCA4DJ_FRONTEND_ORIGIN 对应的来源跨域访问 API 路由")
    void allowsConfiguredFrontendOriginToCallApiRoutes() {
        WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build()
                .method(HttpMethod.OPTIONS)
                .uri("/api/login/attempts")
                .header("Origin", "http://localhost:5666")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,if-match,idempotency-key")
                .exchange()
                .expectStatus()
                .isOk()
                .expectHeader()
                .valueEquals("Access-Control-Allow-Origin", "http://localhost:5666");
    }

    @Test
    @DisplayName("全局 CORS 配置拒绝预检请求声明的未列出请求头")
    void rejectsPreflightWithUnlistedRequestHeader() {
        WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build()
                .method(HttpMethod.OPTIONS)
                .uri("/api/login/attempts")
                .header("Origin", "http://localhost:5666")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "x-unlisted-header")
                .exchange()
                .expectStatus()
                .isForbidden();
    }

    @Test
    @DisplayName("全局 CORS 配置放行 ETag 和 Location 响应头，跨域 JS 才能读到条件写入和新建资源定位需要的值")
    void exposesETagAndLocationHeadersForCrossOriginReads() {
        WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build()
                .get()
                .uri("/api/login/attempts")
                .header("Origin", "http://localhost:5666")
                .exchange()
                .expectHeader()
                .value(
                        "Access-Control-Expose-Headers",
                        value -> assertThat(value)
                                .contains("ETag", "Location"));
    }

    @Test
    @DisplayName("默认 YAML 注册 API、实时和回调路由")
    void loadsDefaultYamlRoutes() {
        var routes = routeLocator.getRoutes().collectList().block(Duration.ofSeconds(5));

        assertThat(routes)
                .isNotNull()
                .extracting(route -> route.getId())
                .contains(
                        "sca4d-events-websocket",
                        "sca4d-events-sse",
                        "sca4d-callbacks",
                        "sca4d-api");
        assertThat(routes)
                .filteredOn(route -> route.getId().startsWith("sca4d-"))
                .allSatisfy(
                        route -> assertThat(route.getUri().toString())
                                .contains("sca4d-server"));
        assertThat(
                loadBalancerClientFactory.getInstance(
                        "sca4d-server",
                        ReactorServiceInstanceLoadBalancer.class))
                .isInstanceOf(GatewayLoadBalancer.class);
    }
}
