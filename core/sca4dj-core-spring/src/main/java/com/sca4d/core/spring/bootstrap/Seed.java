package com.sca4d.core.spring.bootstrap;

import com.sca4d.core.api.bootstrap.BootstrapFailurePolicy;
import com.sca4d.core.api.bootstrap.BootstrapPhase;
import com.sca4d.core.api.bootstrap.BootstrapStep;
import com.sca4d.core.api.bootstrap.BootstrapStepCode;
import com.sca4d.core.api.error.exception.BusinessException;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 逐条补齐应用声明的默认数据。
 *
 * <p>一个条目可以是单个业务对象，也可以是需要一起补齐的聚合，例如一个字典及其选项。
 * 判断完整性时检查声明的对象是否齐全，已经存在的对象保留原值。软删除是否视为存在由业务决定；
 * 物理删除后，条目仍在声明中且没有其他存在凭据时，下次执行会重新创建。
 *
 * <p>子类通过 {@code super(code)} 登记编码，阶段固定为 {@link BootstrapPhase#SEED}；
 * 需要依赖其他步骤或放过业务拒绝时，覆盖 {@link #after()} 和 {@link #failurePolicy()}。
 * 条目之间互相独立，{@link BootstrapFailurePolicy#WARN_AND_CONTINUE} 下一个条目失败不影响后面的条目。
 *
 * @param <T> 一个条目的类型，例如从 {@link SeedResource} 读取的定义
 */
public abstract class Seed<T> implements BootstrapStep {

    private static final Logger LOG = LoggerFactory.getLogger(Seed.class);

    private final @NotNull BootstrapStepCode code;

    /**
     * @param code 步骤编码
     */
    protected Seed(@NotNull BootstrapStepCode code) {
        this.code = Objects.requireNonNull(code, "启动步骤编码不能为空");
    }

    @Override
    public final @NotNull BootstrapStepCode code() {
        return code;
    }

    @Override
    public final @NotNull BootstrapPhase phase() {
        return BootstrapPhase.SEED;
    }

    /**
     * 返回声明的全部条目，每次执行读取一次。
     *
     * @return 按创建顺序排列的条目；资源缺失或结构不合法时抛出异常，使启动失败
     * @throws Exception 读取条目失败时抛出
     */
    protected abstract @NotNull List<@NotNull T> items() throws Exception;

    /**
     * 返回日志中标识条目的文本。
     *
     * @return 同一步骤内唯一的稳定标识，例如字典键或角色编码，不含敏感数据
     */
    protected abstract @NotNull String label(@NotNull T item);

    /**
     * 判断条目声明的对象是否齐全。
     *
     * @return 声明的对象全部存在时返回 {@code true}，已修改的对象仍视为存在
     */
    protected abstract boolean exists(@NotNull T item);

    /**
     * 补齐一个不完整的条目。
     *
     * <p>已有一部分对象时只写入缺失的对象。写入中途失败后，下一次调用应能继续补齐。
     * 写入及其事务由具体步骤调用的服务或 Repository 负责。
     *
     * @throws BusinessException 业务规则拒绝写入时抛出，按 {@link #failurePolicy()} 处理
     * @throws Exception 其他失败，例如读取随条目发布的文件失败；使节点启动失败
     */
    protected abstract void create(@NotNull T item) throws Exception;

    /**
     * 按声明顺序补种并记录汇总。
     *
     * @throws IllegalStateException 同一步骤中存在重复条目标识时抛出
     * @throws BusinessException 条目被业务规则拒绝且 {@link #failurePolicy()} 为
     *     {@link BootstrapFailurePolicy#ABORT_STARTUP} 时抛出
     * @throws Exception 读取条目失败，或 {@link #create(Object)} 抛出其他异常时抛出
     */
    @Override
    public final void run() throws Exception {
        long started = System.nanoTime();

        // 在访问业务数据前校验整份声明，避免重复条目导致部分写入。
        Map<String, T> itemsByLabel = new LinkedHashMap<>();
        for (T item : items()) {
            String label = label(item);
            if (itemsByLabel.putIfAbsent(label, item) != null) {
                throw new IllegalStateException("种子条目标识重复 | step=" + code + " item=" + label);
            }
        }

        int created = 0;
        int existing = 0;
        int failed = 0;
        for (Map.Entry<String, T> entry : itemsByLabel.entrySet()) {
            String label = entry.getKey();
            T item = entry.getValue();

            // 已经存在的对象可能由管理员修改过，保持原样，不与声明比较。
            if (exists(item)) {
                existing++;
                LOG.trace("默认数据已存在 | step={} item={}", code, label);
                continue;
            }
            try {
                create(item);
                created++;
                LOG.debug("默认数据已写入 | step={} item={}", code, label);
            } catch (BusinessException exception) {
                if (failurePolicy() == BootstrapFailurePolicy.ABORT_STARTUP) {
                    throw exception;
                }
                failed++;
                LOG.warn(
                        "默认数据写入失败，已按策略继续启动 | step={} item={} reason={}",
                        code,
                        label,
                        exception.errorCode().code(),
                        exception);
            }
        }
        LOG.info(
                "默认数据检查完成 | step={} created={} existing={} failed={} elapsedMs={}",
                code,
                created,
                existing,
                failed,
                (System.nanoTime() - started) / 1_000_000);
    }
}
