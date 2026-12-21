package com.sca4d.core.api.annotation;

import com.sca4d.core.api.call.CallLifecycle;
import com.sca4d.core.api.resource.relation.ResourceDeletionTargetResolver;
import org.jetbrains.annotations.NotNull;

import java.lang.annotation.*;

/** 标记会删除资源的业务方法，删除前由资源关系服务执行关联检查。 */
@Documented
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@CallLifecycle.Intercepted
public @interface DeleteResource {
    /** 未声明 SpEL 或自定义解析器时的占位解析器。 */
    final class NoDeleteResourceTargetResolver implements ResourceDeletionTargetResolver {
        @Override
        public @NotNull com.sca4d.core.api.resource.Resource.Ref resolve(
                @NotNull com.sca4d.core.api.call.CallExecution execution) {
            throw new IllegalStateException("@DeleteResource 未声明删除目标解析器");
        }
    }

    /** 删除目标 SpEL 表达式，与自定义解析器二选一。 */
    String target() default "";

    /** 删除目标解析器类型。 */
    Class<? extends ResourceDeletionTargetResolver> resolver() default NoDeleteResourceTargetResolver.class;
}
