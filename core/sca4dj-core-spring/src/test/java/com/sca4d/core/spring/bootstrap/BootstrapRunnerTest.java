package com.sca4d.core.spring.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.boot.test.context.assertj.AssertableApplicationContext.get;

import com.sca4d.core.api.bootstrap.BootstrapFailurePolicy;
import com.sca4d.core.api.bootstrap.BootstrapPhase;
import com.sca4d.core.api.bootstrap.BootstrapStep;
import com.sca4d.core.api.concurrent.DistributedLock;
import com.sca4d.core.api.concurrent.LockKey;
import com.sca4d.core.api.error.CoreErrorCode;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.spring.exception.CoreSpringException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** 验证只有指定初始化节点执行启动步骤、步骤在启动锁内按计划顺序运行，以及失败策略的结果。 */
class BootstrapRunnerTest {

    private static final Duration WAIT = Duration.ofSeconds(1);

    private final List<String> executed = new ArrayList<>();

    private final List<String> lockEvents = new ArrayList<>();

    private final DistributedLock lock = new DistributedLock() {
        @Override
        public <T> T execute(LockKey key, Duration waitTime, Supplier<T> task) {
            lockEvents.add("acquired");
            try {
                return task.get();
            } finally {
                lockEvents.add("released");
            }
        }
    };

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(BootstrapAutoConfiguration.class))
            .withBean(DistributedLock.class, () -> lock);

    @Test
    void runsStepsInPlanOrderWhileHoldingTheLock() {
        List<BootstrapStep> steps = List.of(
                new TestBootstrapStep("DATA:SECOND", BootstrapPhase.SEED, executed, "DATA:FIRST"),
                new TestBootstrapStep("DATA:FIRST", BootstrapPhase.SEED, executed));

        new BootstrapRunner(BootstrapPlan.of(steps), lock, WAIT).run(new DefaultApplicationArguments());

        assertThat(executed).containsExactly("DATA:FIRST", "DATA:SECOND");
        assertThat(lockEvents).containsExactly("acquired", "released");
    }

    @Test
    void runsAfterIdentityAndPasswordAndBeforeApplicationRunners() {
        try (ConfigurableApplicationContext started = new SpringApplicationBuilder(RunnerOrderConfiguration.class)
                .web(WebApplicationType.NONE)
                .initializers(application -> {
                    application.getBeanFactory().registerSingleton("distributedLock", lock);
                    application.getBeanFactory().registerSingleton("events", new RunnerEvents(executed));
                    application.getBeanFactory()
                            .registerSingleton(
                                    "defaultData",
                                    new TestBootstrapStep("DATA:DEFAULT", BootstrapPhase.SEED, executed));
                })
                .run("--spring.application.name=sca4d-test", "--sca4dj.bootstrap.enabled=true")) {
            assertThat(get(() -> started)).hasSingleBean(BootstrapRunner.class);
            assertThat(executed).containsExactly("identity", "password", "DATA:DEFAULT", "application");
        }
    }

    @Test
    void continuesAfterBusinessFailureOnlyWhenStepAllowsIt() {
        BusinessException rejected = new BusinessException(CoreErrorCode.CONFLICT);
        List<BootstrapStep> lenient = List.of(
                new TestBootstrapStep(
                        "DATA:FLAKY",
                        BootstrapPhase.SEED,
                        BootstrapFailurePolicy.WARN_AND_CONTINUE,
                        executed,
                        rejected),
                new TestBootstrapStep("DATA:NEXT", BootstrapPhase.SEED, executed, "DATA:FLAKY"));

        new BootstrapRunner(BootstrapPlan.of(lenient), lock, WAIT).run(new DefaultApplicationArguments());

        assertThat(executed).containsExactly("DATA:FLAKY", "DATA:NEXT");

        executed.clear();
        List<BootstrapStep> strict = List.of(
                new TestBootstrapStep(
                        "DATA:STRICT",
                        BootstrapPhase.SEED,
                        BootstrapFailurePolicy.ABORT_STARTUP,
                        executed,
                        rejected),
                new TestBootstrapStep("DATA:NEXT", BootstrapPhase.SEED, executed, "DATA:STRICT"));

        assertThatThrownBy(
                () -> new BootstrapRunner(BootstrapPlan.of(strict), lock, WAIT)
                        .run(new DefaultApplicationArguments()))
                .isInstanceOf(CoreSpringException.class)
                .hasMessageContaining("DATA:STRICT")
                .hasCause(rejected);
        assertThat(executed).containsExactly("DATA:STRICT");
        assertThat(lockEvents).endsWith("released");
    }

    @Test
    void abortsOnNonBusinessFailureEvenWhenStepAllowsContinuing() {
        IllegalStateException defect = new IllegalStateException("发布包不完整");
        List<BootstrapStep> steps = List.of(
                new TestBootstrapStep(
                        "DATA:BROKEN",
                        BootstrapPhase.SEED,
                        BootstrapFailurePolicy.WARN_AND_CONTINUE,
                        executed,
                        defect));

        assertThatThrownBy(
                () -> new BootstrapRunner(BootstrapPlan.of(steps), lock, WAIT)
                        .run(new DefaultApplicationArguments()))
                .isInstanceOf(CoreSpringException.class)
                .hasMessageContaining("DATA:BROKEN")
                .hasCause(defect);
    }

    @Test
    void ordinaryNodesDoNotRegisterTheRunner() {
        context.withBean(
                BootstrapStep.class,
                () -> new TestBootstrapStep("DATA:ONLY", BootstrapPhase.SEED, executed))
                .run(started -> assertThat(started).hasNotFailed().doesNotHaveBean(BootstrapRunner.class));
    }

    @Test
    void initializationNodeRunsDeclaredSteps() {
        context.withPropertyValues("sca4dj.bootstrap.enabled=true")
                .withBean(
                        BootstrapStep.class,
                        () -> new TestBootstrapStep("DATA:ONLY", BootstrapPhase.SEED, executed))
                .run(started -> {
                    assertThat(started).hasNotFailed().hasSingleBean(BootstrapRunner.class);
                    started.getBean(BootstrapRunner.class).run(new DefaultApplicationArguments());
                    assertThat(executed).containsExactly("DATA:ONLY");
                });
    }

    @Test
    void initializationNodeFailsToStartOnInvalidDeclarations() {
        context.withPropertyValues("sca4dj.bootstrap.enabled=true")
                .withBean(
                        BootstrapStep.class,
                        () -> new TestBootstrapStep("DATA:ORPHAN", BootstrapPhase.SEED, executed, "DATA:MISSING"))
                .run(
                        started -> assertThat(started)
                                .hasFailed()
                                .getFailure()
                                .hasRootCauseInstanceOf(IllegalStateException.class)
                                .hasStackTraceContaining("DATA:ORPHAN 依赖不存在的步骤 DATA:MISSING"));
    }

    /** 提供位于默认数据步骤前后的 Spring Boot 运行器。 */
    @Configuration(proxyBeanMethods = false)
    @Import(BootstrapAutoConfiguration.class)
    static class RunnerOrderConfiguration {

        @Bean
        @Order(0)
        ApplicationRunner identityRunner(RunnerEvents events) {
            return arguments -> events.names.add("identity");
        }

        @Bean
        @Order(100)
        ApplicationRunner passwordRunner(RunnerEvents events) {
            return arguments -> events.names.add("password");
        }

        @Bean
        @Order(200)
        ApplicationRunner applicationRunner(RunnerEvents events) {
            return arguments -> events.names.add("application");
        }
    }

    /** 保存运行器执行的先后顺序。 */
    private static final class RunnerEvents {

        private final List<String> names;

        private RunnerEvents(List<String> names) {
            this.names = names;
        }
    }
}
