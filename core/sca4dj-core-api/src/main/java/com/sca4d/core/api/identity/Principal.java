package com.sca4d.core.api.identity;

import com.sca4d.core.api.name.code.TreeCode;
import org.jetbrains.annotations.NotNull;

/** 表示请求执行、授权判断和数据归属使用的业务主体。 */
public interface Principal {

    /**
     * 供 Java 注解参数使用的资源类型文本。
     */
    @NotNull
    String RESOURCE_TYPE_VALUE = "IAM/PRINCIPAL";

    /**
     * Principal 作为 Resource 被引用时使用的稳定类型，标识为 Principal 标识的十进制文本。
     */
    @NotNull
    TreeCode RESOURCE_TYPE = TreeCode.ofSlash(RESOURCE_TYPE_VALUE);

    /**
     * 返回Principal 标识。
     *
     * @return Principal 标识
     */
    long principalId();

}
