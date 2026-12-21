package com.sca4d.core.spring.resource;

import com.sca4d.core.api.annotation.DeleteResource;
import com.sca4d.core.api.resource.relation.ResourceDeletionCallInterceptor;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/** 在所有单例完成装配后校验资源删除方法的目标声明，避免错误延迟到运行时。 */
final class ResourceDeletionDeclarationVerifier implements SmartInitializingSingleton {

    private final ConfigurableListableBeanFactory beanFactory;

    ResourceDeletionDeclarationVerifier(ConfigurableListableBeanFactory beanFactory) {
        this.beanFactory = Objects.requireNonNull(beanFactory, "BeanFactory 不能为空");
    }

    @Override
    public void afterSingletonsInstantiated() {
        Set<String> beanNames = new LinkedHashSet<>();
        beanNames.addAll(java.util.List.of(beanFactory.getBeanDefinitionNames()));
        beanNames.addAll(java.util.List.of(beanFactory.getSingletonNames()));
        for (String beanName : beanNames) {
            Class<?> type = beanFactory.getType(beanName, false);
            if (type == null || type == ResourceDeletionDeclarationVerifier.class) {
                continue;
            }
            DeleteResource typeDeclaration = AnnotatedElementUtils.findMergedAnnotation(type, DeleteResource.class);
            for (Method method : ReflectionUtils.getAllDeclaredMethods(type)) {
                DeleteResource declaration = AnnotatedElementUtils.findMergedAnnotation(method, DeleteResource.class);
                if (declaration == null) {
                    declaration = typeDeclaration;
                }
                if (declaration != null) {
                    ResourceDeletionCallInterceptor.validateDeclaration(method, declaration);
                }
            }
        }
    }
}
