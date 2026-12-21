package com.sca4d.core.api.resource.relation;

import com.sca4d.core.api.annotation.DeleteResource;
import com.sca4d.core.api.annotation.DeleteTarget;
import com.sca4d.core.api.call.CallExecution;
import com.sca4d.core.api.call.CallLifecycle;
import com.sca4d.core.api.call.CallValueResolverLookup;
import com.sca4d.core.api.call.SPICallValueResolver;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.resource.Resource;
import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Objects;

/** 解析删除目标并在业务方法执行前检查资源关联关系。 */
public class ResourceDeletionCallInterceptor implements CallLifecycle.Before {
    public static final TreeCode CODE = TreeCode.of("CALL/RESOURCE_DELETE");

    private final CallValueResolverLookup resolverLookup;

    private final ResourceRelations relations;

    private final SPICallValueResolver expressionResolver;

    public ResourceDeletionCallInterceptor(
            @NotNull ResourceRelations relations,
            @NotNull CallValueResolverLookup resolverLookup,
            @NotNull SPICallValueResolver expressionResolver) {
        this.relations = Objects.requireNonNull(relations, "资源关系服务不能为空");
        this.resolverLookup = Objects.requireNonNull(resolverLookup, "调用值解析器目录不能为空");
        this.expressionResolver = Objects.requireNonNull(expressionResolver, "表达式解析器不能为空");
    }

    @Override
    public @NotNull TreeCode code() {
        return CODE;
    }

    @Override
    public boolean supports(@NotNull CallExecution execution) {
        return execution.declaration(DeleteResource.class).isPresent();
    }

    @Override
    public void before(@NotNull CallExecution execution) {
        DeleteResource declaration = execution.declaration(DeleteResource.class).orElseThrow();
        Resource.Ref target = resolveTarget(execution, declaration);
        ResourceDeletionAnalysis analysis = relations.analyzeDeletion(target);
        if (!analysis.canDelete()) {
            throw new ResourceDeletionBlockedException(analysis);
        }
    }

    private Resource.Ref resolveTarget(CallExecution execution, DeleteResource declaration) {
        validateDeclaration(execution.method(), declaration);
        boolean expression = !declaration.target().isBlank();
        boolean custom = declaration.resolver() != DeleteResource.NoDeleteResourceTargetResolver.class;
        boolean parameter = targetParameter(execution) != null;
        if ((expression ? 1 : 0) + (custom ? 1 : 0) + (parameter ? 1 : 0) != 1) {
            throw new IllegalStateException("@DeleteResource 必须且只能声明一种删除目标：@DeleteTarget 参数、SpEL 或自定义解析器");
        }
        Object value;
        if (expression) {
            value = expressionResolver.resolve(declaration.target(), execution);
        } else if (custom) {
            value = resolverLookup.resolver(declaration.resolver()).resolve(execution);
        } else {
            Parameter parameterDeclaration = targetParameter(execution);
            int index = parameterIndex(execution, parameterDeclaration);
            value = execution.arguments()[index];
        }
        if (!(value instanceof Resource resource)) {
            throw new IllegalStateException("删除目标必须是 Resource 或 Resource.Ref");
        }
        return Resource.Ref.of(resource);
    }

    /** 启动期和运行期共用删除声明校验，保证缺失目标不会等到真实删除请求才暴露。 */
    public static void validateDeclaration(@NotNull Method method, @NotNull DeleteResource declaration) {
        Parameter[] parameters = method.getParameters();
        Parameter found = null;
        for (Parameter parameter : parameters) {
            if (parameter.isAnnotationPresent(DeleteTarget.class)) {
                if (found != null) {
                    throw new IllegalStateException("@DeleteTarget 只能标注一个参数");
                }
                found = parameter;
            }
        }
        boolean expression = !declaration.target().isBlank();
        boolean custom = declaration.resolver() != DeleteResource.NoDeleteResourceTargetResolver.class;
        if ((expression ? 1 : 0) + (custom ? 1 : 0) + (found == null ? 0 : 1) != 1) {
            throw new IllegalStateException(
                    "@DeleteResource 必须且只能声明一种删除目标：@DeleteTarget 参数、SpEL 或自定义解析器: " + method);
        }
    }

    private static Parameter targetParameter(CallExecution execution) {
        Parameter[] parameters = execution.method().getParameters();
        Parameter found = null;
        for (Parameter parameter : parameters) {
            if (parameter.isAnnotationPresent(DeleteTarget.class)) {
                if (found != null) {
                    throw new IllegalStateException("@DeleteTarget 只能标注一个参数");
                }
                found = parameter;
            }
        }
        return found;
    }

    private static int parameterIndex(CallExecution execution, Parameter target) {
        Parameter[] parameters = execution.method().getParameters();
        for (int index = 0; index < parameters.length; index++) {
            if (parameters[index].equals(target)) {
                return index;
            }
        }
        throw new IllegalStateException("删除目标参数不属于当前方法");
    }
}
