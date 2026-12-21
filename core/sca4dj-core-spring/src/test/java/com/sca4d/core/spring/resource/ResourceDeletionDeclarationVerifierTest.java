package com.sca4d.core.spring.resource;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sca4d.core.api.annotation.DeleteResource;
import com.sca4d.core.api.annotation.DeleteTarget;
import com.sca4d.core.api.resource.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

/** 验证资源删除声明在单例装配完成时就拒绝缺少目标的业务方法。 */
@SuppressWarnings("unused") // 测试方法由 JUnit 反射调用，测试夹具参数由声明校验读取。
class ResourceDeletionDeclarationVerifierTest {

    @Test
    void rejectsMethodWithoutDeleteTarget() {
        DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
        factory.registerSingleton("badService", new BadService());

        assertThatThrownBy(() -> new ResourceDeletionDeclarationVerifier(factory).afterSingletonsInstantiated())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("必须且只能声明一种删除目标");
    }

    @Test
    void acceptsExplicitDeleteTargetParameter() {
        DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
        factory.registerSingleton("goodService", new GoodService());

        new ResourceDeletionDeclarationVerifier(factory).afterSingletonsInstantiated();
    }

    static class BadService {
        @DeleteResource
        void delete() {
        }
    }

    static class GoodService {
        @DeleteResource
        void delete(@DeleteTarget Resource resource) {
        }
    }
}
