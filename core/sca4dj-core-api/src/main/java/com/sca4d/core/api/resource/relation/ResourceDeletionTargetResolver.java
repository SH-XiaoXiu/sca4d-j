package com.sca4d.core.api.resource.relation;

import com.sca4d.core.api.call.CallExecution;
import com.sca4d.core.api.call.CallValueResolver;
import com.sca4d.core.api.resource.Resource;
import org.jetbrains.annotations.NotNull;

/** 从一次业务调用中解析明确的资源删除目标。 */
@FunctionalInterface
public interface ResourceDeletionTargetResolver extends CallValueResolver<Resource.Ref> {
    /** 解析本次调用将要删除的资源。 */
    @NotNull
    Resource.Ref resolve(@NotNull CallExecution execution);
}
