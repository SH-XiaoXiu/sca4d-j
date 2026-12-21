package com.sca4d.core.api.resource.relation;

import com.sca4d.core.api.resource.Resource;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** 描述删除某类资源前需要检查的关联资源。 */
public interface ResourceDeletionRelation {
    /** 被删除资源类型。 */
    @NotNull
    String sourceType();

    /** 查询与源资源关联的资源。 */
    @NotNull
    List<Resource.Ref> findRelated(@NotNull Resource.Ref source);

    /** 面向业务提示的关联说明。 */
    @NotNull
    String description();
}
