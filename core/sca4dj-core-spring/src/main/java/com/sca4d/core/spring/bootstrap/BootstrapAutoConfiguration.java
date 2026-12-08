package com.sca4d.core.spring.bootstrap;

import com.sca4d.core.api.bootstrap.BootstrapStep;
import com.sca4d.core.api.concurrent.DistributedLock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** 在指定初始化节点装配启动步骤执行器；普通运行节点不执行任何启动步骤。 */
@AutoConfiguration
@EnableConfigurationProperties(BootstrapProperties.class)
public class BootstrapAutoConfiguration {

    public BootstrapAutoConfiguration() {
    }

    /**
     * @return 校验并排序容器中全部 {@link BootstrapStep} 后，在应用启动时依次运行的执行器；
     *     步骤声明不合法时应用上下文创建失败
     */
    @Bean
    @ConditionalOnProperty(prefix = "sca4dj.bootstrap", name = "enabled", havingValue = "true")
    BootstrapRunner bootstrapRunner(
            ObjectProvider<BootstrapStep> steps,
            DistributedLock distributedLock,
            BootstrapProperties properties) {
        return new BootstrapRunner(
                BootstrapPlan.of(steps.stream().toList()),
                distributedLock,
                properties.getLockWait());
    }
}
