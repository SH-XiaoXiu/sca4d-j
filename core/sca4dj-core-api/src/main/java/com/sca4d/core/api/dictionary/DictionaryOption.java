package com.sca4d.core.api.dictionary;

import com.sca4d.core.api.i18n.LocalizableText;
import com.sca4d.core.api.i18n.LocalizedFields;
import com.sca4d.core.api.i18n.LocalizedFieldsSchema;
import com.sca4d.core.api.i18n.MessageText;
import com.sca4d.core.api.i18n.TranslatedText;
import com.sca4d.core.api.utils.TextUtils;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 保存字典查询返回的一个代码选项或数据库选项。 */
@SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
public class DictionaryOption {

    private static final LocalizedFieldsSchema I18N_SCHEMA = new LocalizedFieldsSchema(
            Set.of("label"),
            Set.of("label"),
            Map.of("label", 160));

    private final LocalizedFields i18n;

    private final Long id;

    private final Long parentId;

    private final String label;

    private final String labelKey;

    private final String value;

    private final boolean codeDefined;

    private final boolean enabled;

    private final boolean featured;

    private final int level;

    private final int sortOrder;

    /**
     * 创建由 Java 枚举声明的代码选项。代码选项没有主键和父选项，层级恒为 1，不能置顶。
     *
     * @param value 提交给业务接口的值
     * @param labelKey 国际化消息键
     * @param enabled 是否允许用于新的业务输入
     * @param sortOrder 同一字典内的展示顺序
     * @return 代码选项
     * @throws IllegalArgumentException value 或 labelKey 为空白时抛出
     */
    public static @NotNull DictionaryOption code(
            @NotNull String value,
            @NotNull String labelKey,
            boolean enabled,
            int sortOrder) {
        return new DictionaryOption(
                value,
                TextUtils.requireText(labelKey, "字典标签消息键"),
                null,
                null,
                true,
                enabled,
                sortOrder,
                null,
                null,
                1,
                false);
    }

    /**
     * 创建数据库维护的选项。
     *
     * @param value 提交给业务接口的值
     * @param label 默认展示文本
     * @param i18n 按 Locale 保存的 label，可以不包含任何 Locale
     * @param id 主键，必须为正数
     * @param parentId 父选项的主键；根选项为空，不能与 id 相同
     * @param level 所在层级，根选项必须为 1，子选项必须大于 1
     * @param enabled 是否允许用于新的业务输入
     * @param featured 是否置顶展示
     * @param sortOrder 同一字典内的展示顺序
     * @return 数据库选项
     * @throws IllegalArgumentException label、i18n 或 id 不合法，i18n 含未声明字段，
     *         parentId 与 id 相同，或 level 与是否有父选项不匹配时抛出
     */
    public static @NotNull DictionaryOption database(
            @NotNull String value,
            @NotNull String label,
            @NotNull LocalizedFields i18n,
            long id,
            @Nullable Long parentId,
            int level,
            boolean enabled,
            boolean featured,
            int sortOrder) {
        return new DictionaryOption(
                value,
                null,
                label,
                i18n,
                false,
                enabled,
                sortOrder,
                id,
                parentId,
                level,
                featured);
    }

    private DictionaryOption(
            @NotNull String value,
            @Nullable String labelKey,
            @Nullable String label,
            @Nullable LocalizedFields i18n,
            boolean codeDefined,
            boolean enabled,
            int sortOrder,
            @Nullable Long id,
            @Nullable Long parentId,
            int level,
            boolean featured) {
        this.value = TextUtils.requireText(value, "字典值");
        this.labelKey = optionalText(labelKey, "字典标签消息键");
        this.label = optionalText(label, "字典标签");
        this.i18n = i18n == null ? null : I18N_SCHEMA.validate(i18n);
        this.codeDefined = codeDefined;
        this.enabled = enabled;
        this.sortOrder = sortOrder;
        this.id = id;
        this.parentId = parentId;
        this.level = level;
        this.featured = featured;
        if (!codeDefined) {
            if (this.label == null || this.i18n == null) {
                throw new IllegalArgumentException("数据库字典项必须使用 label 和 i18n");
            }
            if (id == null || id <= 0) {
                throw new IllegalArgumentException("数据库字典项必须有正数 id");
            }
            if (parentId != null && (parentId <= 0 || parentId.equals(id))) {
                throw new IllegalArgumentException("数据库字典项的 parentId 必须是其他选项的正数 id");
            }
            if (parentId == null ? level != 1 : level < 2) {
                throw new IllegalArgumentException("根字典项层级必须为 1，子字典项层级必须大于 1");
            }
        }
    }

    /** @return 提交给业务接口的值 */
    @Contract(pure = true)
    public @NotNull String value() {
        return value;
    }

    /** @return 代码选项的国际化消息键；数据库选项返回空 */
    @Contract(pure = true)
    public @Nullable String labelKey() {
        return labelKey;
    }

    /** @return 数据库维护的展示文本；代码选项返回空 */
    @Contract(pure = true)
    public @Nullable String label() {
        return label;
    }

    /** @return 数据库选项的完整多语言 label；代码选项返回空 */
    @Contract(pure = true)
    public @Nullable LocalizedFields i18n() {
        return i18n;
    }

    /** @return 可以按请求 Locale 解析的代码消息或数据库标签 */
    @Contract(pure = true)
    public @NotNull LocalizableText labelText() {
        if (codeDefined) {
            return MessageText.of(Objects.requireNonNull(labelKey));
        }
        Map<Locale, String> translations = new LinkedHashMap<>();
        Objects.requireNonNull(i18n)
                .locales()
                .forEach(
                        locale -> i18n.find(locale, "label")
                                .ifPresent(text -> translations.put(locale, text)));
        return TranslatedText.of(translations, Objects.requireNonNull(label));
    }

    /** @return 由 Java 枚举声明时返回 {@code true} */
    @Contract(pure = true)
    public boolean codeDefined() {
        return codeDefined;
    }

    /** @return 允许用于新的业务输入时返回 {@code true} */
    @Contract(pure = true)
    public boolean enabled() {
        return enabled;
    }

    /** @return 同一字典内的展示顺序 */
    @Contract(pure = true)
    public int sortOrder() {
        return sortOrder;
    }

    /** @return 数据库选项的主键；代码选项返回空 */
    @Contract(pure = true)
    public @Nullable Long id() {
        return id;
    }

    /** @return 父选项的主键；根选项和代码选项返回空 */
    @Contract(pure = true)
    public @Nullable Long parentId() {
        return parentId;
    }

    /** @return 所在层级，根选项和代码选项为 1 */
    @Contract(pure = true)
    public int level() {
        return level;
    }

    /** @return 置顶展示时返回 {@code true}；代码选项恒为 {@code false} */
    @Contract(pure = true)
    public boolean featured() {
        return featured;
    }

    /** 校验可空展示文本并清除首尾空白。 */
    private static @Nullable String optionalText(@Nullable String value, @NotNull String name) {
        if (value == null) {
            return null;
        }
        return TextUtils.requireText(Objects.requireNonNull(value), name);
    }
}
