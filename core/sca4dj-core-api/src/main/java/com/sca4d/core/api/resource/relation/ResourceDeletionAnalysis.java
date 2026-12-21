package com.sca4d.core.api.resource.relation;

import com.sca4d.core.api.resource.Resource;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** 一次资源删除预览的结果。 */
public final class ResourceDeletionAnalysis {
    private final List<Relation> relations;

    private final Resource.Ref target;

    public ResourceDeletionAnalysis(@NotNull Resource.Ref target, @NotNull List<Relation> relations) {
        this.target = target;
        this.relations = List.copyOf(relations);
    }

    public @NotNull Resource.Ref target() {
        return target;
    }

    public @NotNull List<Relation> relations() {
        return relations;
    }

    public boolean canDelete() {
        return relations.isEmpty();
    }

    public static final class Relation {
        private final List<Resource.Ref> resources;

        private final String description;

        public Relation(String description, List<Resource.Ref> resources) {
            this.description = java.util.Objects.requireNonNull(description, "关系说明不能为空");
            this.resources = List.copyOf(resources);
        }

        public String description() {
            return description;
        }

        public List<Resource.Ref> resources() {
            return resources;
        }
    }
}
