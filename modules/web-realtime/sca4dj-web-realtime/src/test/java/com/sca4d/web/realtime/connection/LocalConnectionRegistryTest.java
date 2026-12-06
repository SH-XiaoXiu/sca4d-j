package com.sca4d.web.realtime.connection;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sca4d.core.api.connection.ConnectionId;
import com.sca4d.core.api.connection.ConnectionProtocol;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

class LocalConnectionRegistryTest {

    private static final Instant NOW = Instant.parse("2026-11-14T08:00:00Z");

    private final RedisConnectionRegistry shared = mock(RedisConnectionRegistry.class);

    private final LocalConnectionRegistry registry = new LocalConnectionRegistry(
            shared,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    @DisplayName("共享索引已经删除时续约关闭连接，续约成功的连接保持打开")
    void closesConnectionsWhoseSharedIndexIsGone() {
        LocalConnection revoked = connection("revoked", NOW.plusSeconds(60));
        LocalConnection alive = connection("alive", NOW.plusSeconds(60));
        when(shared.renew(revoked.id())).thenReturn(false);
        when(shared.renew(alive.id())).thenReturn(true);
        registry.add(revoked);
        registry.add(alive);

        registry.renew();

        verify(revoked).close();
        verify(alive, never()).close();
    }

    @Test
    @DisplayName("Session 已经过期的连接关闭，且不再续约")
    void closesConnectionsWhoseSessionHasExpired() {
        LocalConnection expired = connection("expired", NOW);
        registry.add(expired);

        registry.renew();

        verify(expired).close();
        verify(shared, never()).renew(expired.id());
    }

    @Test
    @DisplayName("续约抛出异常时保留连接等待下一轮，不影响其他连接")
    void keepsConnectionsWhenRenewalFailsTemporarily() {
        LocalConnection unlucky = connection("unlucky", NOW.plusSeconds(60));
        LocalConnection revoked = connection("revoked", NOW.plusSeconds(60));
        when(shared.renew(unlucky.id())).thenThrow(new IllegalStateException("redis unavailable"));
        when(shared.renew(revoked.id())).thenReturn(false);
        registry.add(unlucky);
        registry.add(revoked);

        registry.renew();

        verify(unlucky, never()).close();
        verify(revoked).close();
    }

    @Test
    @DisplayName("单个连接投递失败时只关闭该连接，不向调用方抛出")
    void isolatesDeliveryFailureToTheFailingConnection() {
        LocalConnection failing = connection("failing", NOW.plusSeconds(60));
        LocalConnection healthy = connection("healthy", NOW.plusSeconds(60));
        BrowserWrite delivery = mock(BrowserWrite.class);
        doThrow(new IllegalStateException("queue broken")).when(failing).offer(delivery);
        registry.add(failing);
        registry.add(healthy);

        assertThatCode(() -> {
            registry.deliver(failing.id(), delivery);
            registry.deliver(healthy.id(), delivery);
        }).doesNotThrowAnyException();

        verify(failing).close();
        verify(healthy).offer(delivery);
        verify(healthy, never()).close();
    }

    @Test
    @DisplayName("关闭失败不会中断对其他连接的续约")
    void continuesRenewingWhenAConnectionFailsToClose() {
        LocalConnection stubborn = connection("stubborn", NOW);
        LocalConnection revoked = connection("revoked", NOW.plusSeconds(60));
        doThrow(new IllegalStateException("close failed")).when(stubborn).close();
        when(shared.renew(any(ConnectionId.class))).thenReturn(false);
        registry.add(stubborn);
        registry.add(revoked);

        assertThatCode(registry::renew).doesNotThrowAnyException();

        verify(revoked).close();
    }

    /** 创建指定 Session 过期时间的本机连接替身。 */
    private static LocalConnection connection(String id, Instant sessionExpiresAt) {
        LocalConnection connection = mock(LocalConnection.class);
        when(connection.id()).thenReturn(new ConnectionId(id));
        when(connection.protocol()).thenReturn(new ConnectionProtocol("web-realtime/test"));
        when(connection.sessionExpiresAt()).thenReturn(sessionExpiresAt);
        return connection;
    }
}
