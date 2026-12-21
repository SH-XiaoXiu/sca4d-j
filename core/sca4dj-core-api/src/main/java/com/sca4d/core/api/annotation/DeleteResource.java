package com.sca4d.core.api.annotation;

import com.sca4d.core.api.call.CallLifecycle;
import java.lang.annotation.*;

/** 标记会删除资源的业务方法，删除前由资源关系服务执行关联检查。 */
@Documented
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@CallLifecycle.Intercepted
public @interface DeleteResource {
    /** 删除目标 SpEL 表达式，与自定义解析器二选一。 */
    String target() default "";
    /** 删除目标解析器类型。 */
    Class<?> resolver() default Void.class;
}
