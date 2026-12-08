package com.sca4d.core.api.bootstrap;

/**
 * 启动步骤的操作类型，同时决定步骤之间的先后：先写入，再对账，最后核对。
 *
 * <p>同一阶段内的先后由 {@link BootstrapStep#after()} 声明。步骤不能依赖更晚阶段的步骤。
 */
public enum BootstrapPhase {

    /** 写入默认数据和部署配置给出的设置，已经存在的数据保持不变。 */
    SEED,

    /** 根据已有数据重建派生数据，例如索引和冗余标识。 */
    RECONCILE,

    /** 只读核对持久数据与代码登记是否一致，不一致时抛出异常；失败策略必须是 {@link BootstrapFailurePolicy#ABORT_STARTUP}。 */
    VERIFY
}
