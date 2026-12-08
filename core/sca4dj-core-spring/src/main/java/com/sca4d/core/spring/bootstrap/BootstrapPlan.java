package com.sca4d.core.spring.bootstrap;

import com.sca4d.core.api.bootstrap.BootstrapFailurePolicy;
import com.sca4d.core.api.bootstrap.BootstrapPhase;
import com.sca4d.core.api.bootstrap.BootstrapStep;
import com.sca4d.core.api.bootstrap.BootstrapStepCode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

/** 已校验步骤声明并按阶段和依赖排好顺序的启动步骤。 */
final class BootstrapPlan {

    private final @NotNull @Unmodifiable List<BootstrapStep> steps;

    private BootstrapPlan(@NotNull List<BootstrapStep> steps) {
        this.steps = List.copyOf(steps);
    }

    /**
     * 校验步骤声明并计算执行顺序。
     *
     * <p>顺序先按 {@link BootstrapPhase} 排列，同一阶段内先执行依赖已经完成的步骤，
     * 多个步骤同时就绪时选择编码最小的，使顺序和日志可以重复得到。
     *
     * @param declared 容器中的全部启动步骤
     * @throws IllegalStateException 编码重复、依赖不存在、依赖更晚阶段的步骤、核对步骤只警告，
     *     或依赖成环时抛出；消息一次列出全部问题
     */
    static @NotNull BootstrapPlan of(@NotNull Collection<? extends BootstrapStep> declared) {
        // 先收集全部声明问题，启动失败时一次报告，避免逐个修复逐次重启。
        List<String> problems = new ArrayList<>();
        TreeMap<BootstrapStepCode, BootstrapStep> byCode = new TreeMap<>();
        for (BootstrapStep step : declared) {
            if (byCode.putIfAbsent(step.code(), step) != null) {
                problems.add("步骤编码重复: " + step.code());
            }
        }
        for (BootstrapStep step : byCode.values()) {
            for (BootstrapStepCode dependency : step.after()) {
                BootstrapStep target = byCode.get(dependency);
                if (target == null) {
                    problems.add("步骤 " + step.code() + " 依赖不存在的步骤 " + dependency);
                } else if (target.phase().compareTo(step.phase()) > 0) {
                    problems.add(
                            "步骤 " + step.code() + "（" + step.phase() + "）不能依赖更晚阶段的步骤 "
                                    + dependency + "（" + target.phase() + "）");
                }
            }

            // 核对只读且不修改数据，只警告不阻止启动会让不一致的数据带病运行。
            if (step.phase() == BootstrapPhase.VERIFY
                    && step.failurePolicy() == BootstrapFailurePolicy.WARN_AND_CONTINUE) {
                problems.add("核对步骤 " + step.code() + " 的失败策略必须是 ABORT_STARTUP");
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("启动步骤声明不合法:\n- " + String.join("\n- ", problems));
        }

        // 同一阶段内反复选出依赖已经完成的步骤；一轮选不出而仍有剩余步骤，说明依赖成环。
        List<BootstrapStep> ordered = new ArrayList<>(byCode.size());
        Set<BootstrapStepCode> completed = new HashSet<>();
        for (BootstrapPhase phase : BootstrapPhase.values()) {
            TreeMap<BootstrapStepCode, BootstrapStep> pending = new TreeMap<>();
            byCode.forEach((code, step) -> {
                if (step.phase() == phase) {
                    pending.put(code, step);
                }
            });
            while (!pending.isEmpty()) {
                BootstrapStep next = pending.values()
                        .stream()
                        .filter(step -> completed.containsAll(step.after()))
                        .findFirst()
                        .orElseThrow(
                                () -> new IllegalStateException(
                                        "启动步骤依赖成环，阶段 " + phase + " 无法继续排序: " + pending.keySet()));
                pending.remove(next.code());
                completed.add(next.code());
                ordered.add(next);
            }
        }
        return new BootstrapPlan(ordered);
    }

    /** @return 按执行顺序排列的步骤 */
    @NotNull
    @Unmodifiable
    List<BootstrapStep> steps() {
        return steps;
    }
}
