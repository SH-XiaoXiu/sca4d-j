package com.sca4d.iot.api.change;

import org.jetbrains.annotations.NotNull;

/**
 * 把已提交的 Device 变化交给具体应用选择的通知通道。
 *
 * <p>它只携带 Device 标识和变化区域，在提交线程上按 Spring 顺序串行调用，失败只记录警告，不重试，也不跨实例。
 * 只适合推送浏览器失效通知，不适合保存必须落地的业务状态；需要根据设备事件更新业务状态时，应消费
 * `IotMessageTypes` 声明的平台事件。实现内不能再调用 `DeviceChangeNotifier.changed`，通知器不防止重入。
 */
public interface DeviceChangePublisher {

    /**
     * 发布允许丢失的失效通知；权威状态仍由 IoT 查询接口提供。
     *
     * @param change 已经完成数据库提交的 Device 变化
     */
    void publish(@NotNull DeviceChange change);
}
