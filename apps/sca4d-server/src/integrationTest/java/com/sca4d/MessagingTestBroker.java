package com.sca4d;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import java.time.Duration;

/** 为应用测试创建构建时选定的隔离 Broker，并登记随机映射的连接地址。 */
public final class MessagingTestBroker {
    private MessagingTestBroker() {
    }

    /** 等待 Pulsar 完成默认命名空间初始化，避免客户端在资源创建前订阅。 */
    public static GenericContainer<?> create() {
        return "rabbitmq".equals(System.getProperty("sca4dj.test.mq"))
                ? new RabbitMQContainer("rabbitmq:4-alpine").withAdminUser("sca4dj").withAdminPassword("sca4dj")
                : new GenericContainer<>("apachepulsar/pulsar:4.0.11")
                        .withExposedPorts(6650, 8080)
                        .withEnv("PULSAR_MEM", "-Xms256m -Xmx512m -XX:MaxDirectMemorySize=512m")
                        .withCommand("bin/pulsar", "standalone", "--advertised-address", "localhost")
                        .waitingFor(
                                Wait.forHttp("/admin/v2/namespaces/public/default")
                                        .forPort(8080)
                                        .forStatusCode(200)
                                        .withStartupTimeout(Duration.ofMinutes(3)));
    }

    /** 将已启动容器的地址登记到本次测试的 Spring 环境中。 */
    public static void register(GenericContainer<?> broker, DynamicPropertyRegistry registry) {
        if (broker instanceof RabbitMQContainer rabbit) {
            registry.add("spring.rabbitmq.host", rabbit::getHost);
            registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
            registry.add("spring.rabbitmq.username", () -> "sca4dj");
            registry.add("spring.rabbitmq.password", () -> "sca4dj");
        } else {
            registry.add(
                    "sca4dj.messaging.pulsar.service-url",
                    () -> "pulsar://" + broker.getHost() + ":" + broker.getMappedPort(6650));
        }
    }

}
