package com.sca4d.core.spring.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sca4d.core.api.bootstrap.BootstrapFailurePolicy;
import com.sca4d.core.api.bootstrap.BootstrapPhase;
import com.sca4d.core.api.bootstrap.BootstrapStep;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/** 验证启动步骤先按阶段、再按依赖、最后按编码排序，并在启动时一次报告全部声明错误。 */
class BootstrapPlanTest {

    private final List<String> executed = new ArrayList<>();

    @Test
    void ordersByPhaseThenDependencyThenCode() {
        List<BootstrapStep> declared = List.of(
                new TestBootstrapStep("CHECK:ALL", BootstrapPhase.VERIFY, executed),
                new TestBootstrapStep("DATA:REBUILD", BootstrapPhase.RECONCILE, executed),
                new TestBootstrapStep("DATA:CHILD", BootstrapPhase.SEED, executed, "DATA:PARENT"),
                new TestBootstrapStep("DATA:PARENT", BootstrapPhase.SEED, executed),
                new TestBootstrapStep("AAA:FIRST", BootstrapPhase.SEED, executed));

        BootstrapPlan plan = BootstrapPlan.of(declared);

        assertThat(plan.steps().stream().map(step -> step.code().toString()))
                .containsExactly("AAA:FIRST", "DATA:PARENT", "DATA:CHILD", "DATA:REBUILD", "CHECK:ALL");
    }

    @Test
    void reportsEveryInvalidDeclarationAtOnce() {
        List<BootstrapStep> declared = List.of(
                new TestBootstrapStep("DATA:DUPLICATE", BootstrapPhase.SEED, executed),
                new TestBootstrapStep("DATA:DUPLICATE", BootstrapPhase.SEED, executed),
                new TestBootstrapStep("DATA:ORPHAN", BootstrapPhase.SEED, executed, "DATA:MISSING"),
                new TestBootstrapStep("DATA:EARLY", BootstrapPhase.SEED, executed, "CHECK:LATE"),
                new TestBootstrapStep(
                        "CHECK:LATE",
                        BootstrapPhase.VERIFY,
                        BootstrapFailurePolicy.WARN_AND_CONTINUE,
                        executed,
                        null));

        assertThatThrownBy(() -> BootstrapPlan.of(declared))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("步骤编码重复: DATA:DUPLICATE")
                .hasMessageContaining("DATA:ORPHAN 依赖不存在的步骤 DATA:MISSING")
                .hasMessageContaining("DATA:EARLY（SEED）不能依赖更晚阶段的步骤 CHECK:LATE（VERIFY）")
                .hasMessageContaining("核对步骤 CHECK:LATE 的失败策略必须是 ABORT_STARTUP");
    }

    @Test
    void rejectsCyclicDependencies() {
        List<BootstrapStep> declared = List.of(
                new TestBootstrapStep("DATA:A", BootstrapPhase.SEED, executed, "DATA:B"),
                new TestBootstrapStep("DATA:B", BootstrapPhase.SEED, executed, "DATA:A"),
                new TestBootstrapStep("DATA:C", BootstrapPhase.SEED, executed));

        assertThatThrownBy(() -> BootstrapPlan.of(declared))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("依赖成环")
                .hasMessageContaining("DATA:A")
                .hasMessageContaining("DATA:B");
    }
}
