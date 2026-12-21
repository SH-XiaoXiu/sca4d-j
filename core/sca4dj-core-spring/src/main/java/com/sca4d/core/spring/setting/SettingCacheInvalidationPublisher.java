package com.sca4d.core.spring.setting;

import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.setting.value.SettingOwner;
import org.jetbrains.annotations.NotNull;

/** 在设置成功提交后通知其他实例清理来源缓存。 */
public abstract class SettingCacheInvalidationPublisher {

    /**
     * 发布一次设置来源失效通知。
     *
     * @param source 来源编码，例如 {@code SETTING:DATABASE}
     * @param setting 设置编码
     * @param owner 设置归属
     */
    public abstract void publish(
            @NotNull TreeCode source,
            @NotNull TreeCode setting,
            @NotNull SettingOwner owner);
}
