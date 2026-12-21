package com.sca4d.core.spring.setting;

import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.setting.Setting;
import com.sca4d.core.api.setting.value.SettingValue;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/** 轮询设置最终值并在值变化后回调。首次登记会立即交付当前值。 */
public class SettingWatcher implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(SettingWatcher.class);

    private final ScheduledExecutorService scheduler;

    private final Map<TreeCode, ScheduledFuture<?>> watches = new ConcurrentHashMap<>();

    public SettingWatcher(@NotNull ScheduledExecutorService scheduler) {
        this.scheduler = Objects.requireNonNull(scheduler, "设置监听调度器不能为空");
    }

    /** 登记设置监听。回调参数依次是旧值和新值。 */
    public <T> void watch(
            @NotNull Setting<T> setting,
            @NotNull Duration interval,
            @NotNull BiConsumer<SettingValue<T>, SettingValue<T>> listener) {
        Setting<T> checked = Objects.requireNonNull(setting, "设置不能为空");
        if (interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("监听间隔必须为正数");
        }
        BiConsumer<SettingValue<T>, SettingValue<T>> callback = Objects.requireNonNull(listener, "设置监听回调不能为空");
        SettingValue<T> initial = checked.inspect();
        callback.accept(initial, initial);
        ScheduledFuture<?> previous = watches.put(
                checked.code(),
                scheduler.scheduleWithFixedDelay(
                        new Poll<>(checked, initial, callback),
                        interval.toMillis(),
                        interval.toMillis(),
                        TimeUnit.MILLISECONDS));
        if (previous != null) {
            previous.cancel(false);
        }
    }

    /** 取消指定设置的监听。 */
    public void unwatch(@NotNull TreeCode code) {
        ScheduledFuture<?> future = watches.remove(Objects.requireNonNull(code, "设置键不能为空"));
        if (future != null) {
            future.cancel(false);
        }
    }

    @Override
    public void close() {
        watches.values().forEach(future -> future.cancel(false));
        watches.clear();
    }

    private static final class Poll<T> implements Runnable {
        private final BiConsumer<SettingValue<T>, SettingValue<T>> listener;

        private final Setting<T> setting;

        private SettingValue<T> previous;

        private Poll(
                Setting<T> setting,
                SettingValue<T> initial,
                BiConsumer<SettingValue<T>, SettingValue<T>> listener) {
            this.setting = setting;
            this.previous = initial;
            this.listener = listener;
        }

        @Override
        public void run() {
            SettingValue<T> current;
            try {
                current = setting.inspect();
            } catch (RuntimeException failure) {
                LOG.warn(
                        "设置监听读取失败，下一轮继续重试 | setting={} errorType={}",
                        setting.code(),
                        failure.getClass().getSimpleName());
                return;
            }
            if (Objects.equals(previous.value(), current.value())) {
                return;
            }
            SettingValue<T> before = previous;
            try {
                listener.accept(before, current);
                previous = current;
            } catch (RuntimeException failure) {
                LOG.warn(
                        "设置监听回调失败，下一轮继续重试 | setting={} errorType={}",
                        setting.code(),
                        failure.getClass().getSimpleName());
            }
        }
    }
}
