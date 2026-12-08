package com.sca4d.core.api.bootstrap;

/** 启动步骤失败时节点的启动结果。 */
public enum BootstrapFailurePolicy {

    /** 抛出异常，节点启动失败。 */
    ABORT_STARTUP,

    /**
     * 只放过 {@link com.sca4d.core.api.error.exception.BusinessException}：记录警告后继续启动，
     * 管理员之后可以在管理端补配。其他异常仍使节点启动失败。
     */
    WARN_AND_CONTINUE
}
