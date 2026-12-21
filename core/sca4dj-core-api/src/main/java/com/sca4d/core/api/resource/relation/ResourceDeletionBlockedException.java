package com.sca4d.core.api.resource.relation;

import com.sca4d.core.api.resource.Resource;
import org.jetbrains.annotations.NotNull;

/** 删除目标仍存在关联资源时抛出的业务异常。 */
public class ResourceDeletionBlockedException extends RuntimeException {
    private final ResourceDeletionAnalysis analysis;
    public ResourceDeletionBlockedException(@NotNull ResourceDeletionAnalysis analysis) {
        super("资源仍存在关联关系，不能删除: " + analysis.target().key());
        this.analysis = analysis;
    }
    public @NotNull ResourceDeletionAnalysis analysis() { return analysis; }
}
