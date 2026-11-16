package com.sca4d.core.spring.dictionary;

import com.sca4d.core.api.i18n.LocalizedFields;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/** 保存数据库动态字典的管理配置。 */
@SuppressWarnings("ClassCanBeRecord") // 项目禁止声明 record，这里使用普通 class。
public class DynamicDictionary {

    private final LocalizedFields i18n;

    private final String key;

    private final String label;

    private final boolean enabled;

    private final int maxLevel;

    private final int sortOrder;

    private final long id;

    private final long version;

    /**
     * 创建动态字典配置。
     *
     * @param id 字典的内部主键
     * @param key 字典键
     * @param label 目标 Locale 没有翻译时使用的默认名称
     * @param i18n 按 Locale 保存的完整多语言名称，可以不包含任何 Locale
     * @param maxLevel 选项允许的最大层级数，1 表示平铺
     * @param enabled 字典是否允许查询和选择
     * @param sortOrder 管理端展示顺序
     * @param version 当前乐观锁版本
     */
    public DynamicDictionary(
            long id,
            @NotNull String key,
            @NotNull String label,
            @NotNull LocalizedFields i18n,
            int maxLevel,
            boolean enabled,
            int sortOrder,
            long version) {
        this.id = id;
        this.key = Objects.requireNonNull(key, "动态字典键不能为空");
        this.label = Objects.requireNonNull(label, "动态字典名称不能为空");
        this.i18n = Objects.requireNonNull(i18n, "动态字典多语言名称不能为空");
        this.maxLevel = maxLevel;
        this.enabled = enabled;
        this.sortOrder = sortOrder;
        this.version = version;
    }

    /** @return 字典的内部主键 */
    public long id() {
        return id;
    }

    /** @return 动态字典键 */
    public @NotNull String key() {
        return key;
    }

    /** @return 动态字典默认展示名称 */
    public @NotNull String label() {
        return label;
    }

    /** @return 按 Locale 保存的完整多语言名称 */
    public @NotNull LocalizedFields i18n() {
        return i18n;
    }

    /** @return 选项允许的最大层级数，1 表示平铺 */
    public int maxLevel() {
        return maxLevel;
    }

    /** @return 字典允许查询和选择时返回 {@code true} */
    public boolean enabled() {
        return enabled;
    }

    /** @return 管理端展示顺序 */
    public int sortOrder() {
        return sortOrder;
    }

    /** @return 当前乐观锁版本 */
    public long version() {
        return version;
    }
}
