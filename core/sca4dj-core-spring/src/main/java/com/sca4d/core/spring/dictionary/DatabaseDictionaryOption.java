package com.sca4d.core.spring.dictionary;

import com.sca4d.core.api.dictionary.DictionaryOption;
import com.sca4d.core.api.i18n.LocalizedFields;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/** 保存动态字典选项或代码字典扩展项的配置。 */
@SuppressWarnings("ClassCanBeRecord") // 项目禁止声明 record，这里使用普通 class。
public class DatabaseDictionaryOption {

    private final LocalizedFields i18n;

    private final Long parentId;

    private final String label;

    private final String path;

    private final String value;

    private final boolean enabled;

    private final boolean featured;

    private final int level;

    private final int sortOrder;

    private final long id;

    private final long version;

    /**
     * 创建数据库字典选项。
     *
     * @param id 选项的内部主键
     * @param value 提交给业务接口的选项值
     * @param label 所有目标 Locale 都没有翻译时使用的回退标签
     * @param i18n 按 Locale 保存的完整多语言 label，可以不包含任何 Locale
     * @param parentId 父选项的主键，根选项为空
     * @param level 所在层级，根选项为 1
     * @param path 从根到本选项的 id 串，含自身，形如 {@code /12/45/}
     * @param featured 是否置顶展示
     * @param enabled 是否允许用于新的业务输入
     * @param sortOrder 同一字典内的展示顺序
     * @param version 当前乐观锁版本
     */
    public DatabaseDictionaryOption(
            long id,
            @NotNull String value,
            @NotNull String label,
            @NotNull LocalizedFields i18n,
            @Nullable Long parentId,
            int level,
            @NotNull String path,
            boolean featured,
            boolean enabled,
            int sortOrder,
            long version) {
        this.id = id;
        this.value = Objects.requireNonNull(value, "字典值不能为空");
        this.label = Objects.requireNonNull(label, "字典标签不能为空");
        this.i18n = Objects.requireNonNull(i18n, "字典多语言标签不能为空");
        this.parentId = parentId;
        this.level = level;
        this.path = Objects.requireNonNull(path, "字典选项路径不能为空");
        this.featured = featured;
        this.enabled = enabled;
        this.sortOrder = sortOrder;
        this.version = version;
    }

    /** @return 选项的内部主键 */
    public long id() {
        return id;
    }

    /** @return 提交给业务接口的值 */
    public @NotNull String value() {
        return value;
    }

    /** @return 管理端维护的展示文本 */
    public @NotNull String label() {
        return label;
    }

    /** @return 按 Locale 保存的完整多语言标签 */
    public @NotNull LocalizedFields i18n() {
        return i18n;
    }

    /** @return 父选项的主键；根选项返回空 */
    public @Nullable Long parentId() {
        return parentId;
    }

    /** @return 所在层级，根选项为 1 */
    public int level() {
        return level;
    }

    /** @return 从根到本选项的 id 串，含自身，形如 {@code /12/45/} */
    public @NotNull String path() {
        return path;
    }

    /** @return 置顶展示时返回 {@code true} */
    public boolean featured() {
        return featured;
    }

    /** @return 允许用于新的业务输入时返回 {@code true} */
    public boolean enabled() {
        return enabled;
    }

    /** @return 同一字典内的展示顺序 */
    public int sortOrder() {
        return sortOrder;
    }

    /** @return 当前乐观锁版本 */
    public long version() {
        return version;
    }

    /** @return 保留 id、层级和置顶状态的数据库 {@code DictionaryOption}，不含 path 和乐观锁版本 */
    public @NotNull DictionaryOption toOption() {
        return DictionaryOption.database(value, label, i18n, id, parentId, level, enabled, featured, sortOrder);
    }
}
