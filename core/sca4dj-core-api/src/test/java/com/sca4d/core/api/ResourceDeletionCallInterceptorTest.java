package com.sca4d.core.api;

import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sca4d.core.api.annotation.DeleteResource;
import com.sca4d.core.api.annotation.DeleteTarget;
import com.sca4d.core.api.call.Call;
import com.sca4d.core.api.call.CallExecution;
import com.sca4d.core.api.resource.Resource;
import com.sca4d.core.api.resource.relation.ResourceDeletionCallInterceptor;
import com.sca4d.core.api.resource.relation.ResourceRelations;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;

class ResourceDeletionCallInterceptorTest {

    private final ResourceDeletionCallInterceptor interceptor = new ResourceDeletionCallInterceptor(
            new ResourceRelations(List.of()),
            resolverType -> {
                throw new AssertionError("不应解析自定义删除目标");
            },
            (expression, execution) -> {
                throw new AssertionError("不应解析 SpEL 删除目标");
            });

    @Test
    void rejectsMoreThanOneDeleteTargetParameter() throws Exception {
        Method method = SampleDeletes.class.getDeclaredMethod("duplicate", Resource.class, Resource.class);
        CallExecution execution = execution(method, resource("A"), resource("B"));

        assertThrows(IllegalStateException.class, () -> interceptor.before(execution));
    }

    @Test
    void rejectsDeleteDeclarationWithoutExplicitTarget() throws Exception {
        Method method = SampleDeletes.class.getDeclaredMethod("missing", Resource.class);
        CallExecution execution = execution(method, resource("A"));

        assertThrows(IllegalStateException.class, () -> interceptor.before(execution));
    }

    private static CallExecution execution(Method method, Object... arguments) {
        return new CallExecution(
                new Call("resource-delete-test", Instant.parse("2026-12-21T00:00:00Z")),
                SampleDeletes.class,
                method,
                arguments,
                void.class);
    }

    private static Resource.Ref resource(String id) {
        return new Resource.Ref("TEST", id);
    }

    static final class SampleDeletes {
        @DeleteResource
        void missing(Resource resource) {
        }

        @DeleteResource
        void duplicate(@DeleteTarget Resource first, @DeleteTarget Resource second) {
        }
    }
}
