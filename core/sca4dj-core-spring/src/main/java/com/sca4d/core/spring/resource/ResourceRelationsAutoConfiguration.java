package com.sca4d.core.spring.resource;

import com.sca4d.core.api.resource.relation.ResourceDeletionRelation;
import com.sca4d.core.api.resource.relation.ResourceRelations;
import com.sca4d.core.api.resource.relation.ResourceDeletionCallInterceptor;
import com.sca4d.core.api.call.CallLifecycle;
import com.sca4d.core.api.call.CallValueResolverLookup;
import com.sca4d.core.api.call.SPICallValueResolver;
import com.sca4d.core.spring.call.CallLifecycleAdvisor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Role;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;

import java.util.List;

/** 自动收集应用注册的资源关系，提供删除前分析入口。 */
@AutoConfiguration
public class ResourceRelationsAutoConfiguration {
    @Bean
    ResourceRelations resourceRelations(List<ResourceDeletionRelation> relations) {
        return new ResourceRelations(relations);
    }

    @Bean
    CallLifecycle.Participant resourceDeletionCallInterceptor(
            ResourceRelations relations,
            CallValueResolverLookup resolverLookup,
            SPICallValueResolver expressionResolver) {
        return new ResourceDeletionCallInterceptor(relations, resolverLookup, expressionResolver);
    }

    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    CallLifecycleAdvisor.AnnotationBinding<com.sca4d.core.api.annotation.DeleteResource> deleteResourceCallBinding() {
        return () -> com.sca4d.core.api.annotation.DeleteResource.class;
    }

    /** 在所有业务单例装配完成后校验删除目标声明。 */
    @Bean
    ResourceDeletionDeclarationVerifier resourceDeletionDeclarationVerifier(
            ConfigurableListableBeanFactory beanFactory) {
        return new ResourceDeletionDeclarationVerifier(beanFactory);
    }
}
