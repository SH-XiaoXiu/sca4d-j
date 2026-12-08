package com.sca4d.app.server.platform;

import com.sca4d.app.server.service.PlatformAccountApplicationService;
import com.sca4d.core.api.bootstrap.BootstrapPhase;
import com.sca4d.core.api.bootstrap.BootstrapStep;
import com.sca4d.core.api.bootstrap.BootstrapStepCode;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * 复核已有资料对应的 {@code EMAIL} 登录标识。
 *
 * <p>属于 {@link BootstrapPhase#RECONCILE} 阶段，因此一定在默认资料等 {@link BootstrapPhase#SEED} 步骤之后执行，
 * 不需要再声明依赖。
 */
@Component
public final class PlatformEmailIdentifierReconciliation implements BootstrapStep {

    /** 步骤编码。 */
    public static final @NotNull BootstrapStepCode CODE = new BootstrapStepCode("APP:PLATFORM_EMAIL_IDENTIFIER");

    private final @NotNull PlatformAccountApplicationService accounts;

    /** @param accounts Platform Profile 与 IAM Email 标识事务入口 */
    public PlatformEmailIdentifierReconciliation(@NotNull PlatformAccountApplicationService accounts) {
        this.accounts = Objects.requireNonNull(accounts, "Platform Account 应用服务不能为空");
    }

    @Override
    public @NotNull BootstrapStepCode code() {
        return CODE;
    }

    @Override
    public @NotNull BootstrapPhase phase() {
        return BootstrapPhase.RECONCILE;
    }

    /**
     * 复核全部非空 Profile 邮箱；规范值冲突或身份关系异常时阻止应用带着不一致数据启动。
     */
    @Override
    public void run() {
        accounts.synchronizeProfileEmailIdentifiers();
    }
}
