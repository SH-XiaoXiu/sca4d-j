package com.sca4d.core.spring.bootstrap;

import com.sca4d.core.api.bootstrap.BootstrapFailurePolicy;
import com.sca4d.core.api.bootstrap.BootstrapPhase;
import com.sca4d.core.api.bootstrap.BootstrapStep;
import com.sca4d.core.api.bootstrap.BootstrapStepCode;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** 启动步骤测试使用的步骤，运行时把自己的编码追加到共享记录。 */
final class TestBootstrapStep implements BootstrapStep {

    private final @NotNull BootstrapFailurePolicy failurePolicy;

    private final @NotNull BootstrapPhase phase;

    private final @NotNull BootstrapStepCode code;

    private final @NotNull List<String> executed;

    private final RuntimeException failure;

    private final @NotNull Set<BootstrapStepCode> after;

    TestBootstrapStep(
            @NotNull String code,
            @NotNull BootstrapPhase phase,
            @NotNull List<String> executed,
            @NotNull String... after) {
        this(code, phase, BootstrapFailurePolicy.ABORT_STARTUP, executed, null, after);
    }

    TestBootstrapStep(
            @NotNull String code,
            @NotNull BootstrapPhase phase,
            @NotNull BootstrapFailurePolicy failurePolicy,
            @NotNull List<String> executed,
            RuntimeException failure,
            @NotNull String... after) {
        this.code = new BootstrapStepCode(code);
        this.phase = phase;
        this.after = Stream.of(after).map(BootstrapStepCode::new).collect(Collectors.toSet());
        this.failurePolicy = failurePolicy;
        this.executed = executed;
        this.failure = failure;
    }

    @Override
    public @NotNull BootstrapStepCode code() {
        return code;
    }

    @Override
    public @NotNull BootstrapPhase phase() {
        return phase;
    }

    @Override
    public @NotNull Set<BootstrapStepCode> after() {
        return after;
    }

    @Override
    public @NotNull BootstrapFailurePolicy failurePolicy() {
        return failurePolicy;
    }

    @Override
    public void run() {
        executed.add(code.toString());
        if (failure != null) {
            throw failure;
        }
    }
}
