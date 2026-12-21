package com.sca4d.core.spring.resource;

import com.sca4d.core.api.resource.relation.ResourceDeletionRelation;
import com.sca4d.core.api.resource.relation.ResourceRelations;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.List;

/** 自动收集应用注册的资源关系，提供删除前分析入口。 */
@AutoConfiguration
public class ResourceRelationsAutoConfiguration {
    @Bean
    ResourceRelations resourceRelations(List<ResourceDeletionRelation> relations) {
        return new ResourceRelations(relations);
    }
}
