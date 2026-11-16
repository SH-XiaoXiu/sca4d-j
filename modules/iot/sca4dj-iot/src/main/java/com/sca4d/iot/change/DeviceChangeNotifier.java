package com.sca4d.iot.change;

import com.sca4d.core.spring.transaction.TransactionCallbacks;
import com.sca4d.iot.api.change.DeviceChange;
import com.sca4d.iot.api.change.DeviceChangeArea;
import com.sca4d.iot.api.change.DeviceChangePublisher;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 在事务提交后把 Device 数据失效通知交给具体应用安装的发布器。
 *
 * <p>发布器按需解析，不在构造期实例化：应用侧的发布器可能依赖会发出失效通知的 Iot 服务，
 * 构造期一次性取齐全部发布器会让这些服务与通知器形成循环依赖。
 */
public class DeviceChangeNotifier {

    private static final Logger LOG = LoggerFactory.getLogger(DeviceChangeNotifier.class);

    private final @NotNull Supplier<List<DeviceChangePublisher>> publishers;

    /** 创建允许具体应用不安装任何通知通道的变化通知器；发布器在每次发布时按需解析。 */
    public DeviceChangeNotifier(@NotNull Supplier<List<DeviceChangePublisher>> publishers) {
        this.publishers = Objects.requireNonNull(publishers, "Device 变化发布器不能为空");
    }

    /** 事务存在时在提交后发布；Redis 等非事务事实变化时立即发布。 */
    public void changed(
            long deviceId,
            @NotNull Collection<DeviceChangeArea> areas,
            @NotNull Instant occurredAt) {
        DeviceChange change = new DeviceChange(deviceId, areas, occurredAt);
        TransactionCallbacks.afterCommitOrNow(() -> publish(change));
    }

    /** 单独通知一个变化区域。 */
    public void changed(
            long deviceId,
            @NotNull DeviceChangeArea area,
            @NotNull Instant occurredAt) {
        changed(deviceId, List.of(Objects.requireNonNull(area, "Device 变化区域不能为空")), occurredAt);
    }

    /** 逐个调用发布器；一个允许丢失的通知通道失败不影响业务提交和其他通道。 */
    private void publish(@NotNull DeviceChange change) {
        for (DeviceChangePublisher publisher : publishers.get()) {
            try {
                publisher.publish(change);
            } catch (RuntimeException exception) {
                LOG.warn(
                        "Device 失效通知发布失败 | deviceId={} areas={}",
                        change.deviceId(),
                        change.areas(),
                        exception);
            }
        }
    }
}
