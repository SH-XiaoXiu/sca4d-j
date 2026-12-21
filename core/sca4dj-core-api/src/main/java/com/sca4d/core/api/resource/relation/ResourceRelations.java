package com.sca4d.core.api.resource.relation;

import com.sca4d.core.api.resource.Resource;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 统一分析资源删除前的关联关系。 */
public final class ResourceRelations {
    private final List<ResourceDeletionRelation> relations;

    public ResourceRelations(@NotNull List<ResourceDeletionRelation> relations) {
        this.relations = List.copyOf(Objects.requireNonNull(relations, "资源关系不能为空"));
    }

    public @NotNull ResourceDeletionAnalysis analyzeDeletion(@NotNull Resource.Ref target) {
        Resource.Ref checked = Objects.requireNonNull(target, "删除目标不能为空");
        List<ResourceDeletionAnalysis.Relation> result = new ArrayList<>();
        for (ResourceDeletionRelation relation : relations) {
            if (relation.sourceType().equals(checked.type().format(com.sca4d.core.api.name.NameFormat.SLASH))) {
                List<Resource.Ref> related = relation.findRelated(checked);
                if (!related.isEmpty()) {
                    result.add(new ResourceDeletionAnalysis.Relation(relation.description(), related));
                }
            }
        }
        return new ResourceDeletionAnalysis(checked, result);
    }
}
