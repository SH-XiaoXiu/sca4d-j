package com.sca4d.messaging.pulsar;

import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.messaging.EventHandler;
import com.sca4d.core.api.messaging.MessageHandler;
import com.sca4d.core.spring.retry.RetryRuleCodec;
import com.sca4d.messaging.MessageEnvelopeCodec;
import com.sca4d.messaging.MessageReceiver;
import com.sca4d.messaging.config.MessagingProperties;
import com.sca4d.messaging.outbox.MessageOutboxRepository;
import org.apache.pulsar.client.api.AuthenticationFactory;
import org.apache.pulsar.client.api.PulsarClient;
import org.apache.pulsar.client.api.PulsarClientException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;

/** 应用共享一个 Pulsar 客户端，关闭时释放网络连接。 */
@AutoConfiguration
public class PulsarMessagingAutoConfiguration {

    /** 使用部署环境提供的服务地址和可选令牌建立客户端。 */
    @Bean(destroyMethod = "close")
    PulsarClient pulsarClient(
            @Value("${sca4dj.messaging.pulsar.service-url:pulsar://localhost:6650}") String url,
            @Value("${sca4dj.messaging.pulsar.token:}") String token) throws PulsarClientException {
        var builder = PulsarClient.builder().serviceUrl(url);
        if (!token.isBlank()) {
            builder.authentication(AuthenticationFactory.token(token));
        }
        return builder.build();
    }

    /** 创建持久业务订阅及其定向重试订阅。 */
    @Bean
    PulsarTransport pulsarTransport(
            PulsarClient client,
            MessagingProperties properties,
            @Value("${sca4dj.messaging.pulsar.namespace:public/default}") String namespace,
            MessageEnvelopeCodec codec,
            MessageOutboxRepository outbox,
            IdGenerator ids,
            PlatformTransactionManager transactions,
            Clock clock,
            RetryRuleCodec rules,
            ObjectProvider<EventHandler<?>> events,
            ObjectProvider<MessageHandler<?>> handlers) {
        return new PulsarTransport(
                client,
                namespace,
                properties,
                rules,
                new MessageReceiver(codec, outbox, ids, transactions, clock, rules),
                events,
                handlers);
    }
}
