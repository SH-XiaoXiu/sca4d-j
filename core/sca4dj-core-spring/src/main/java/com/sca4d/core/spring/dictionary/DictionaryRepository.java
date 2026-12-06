package com.sca4d.core.spring.dictionary;

import com.sca4d.core.api.dictionary.DictionaryOption;
import com.sca4d.core.api.i18n.LocalizedFields;
import com.sca4d.core.api.i18n.LocalizedFieldsSchema;
import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.persistence.AffectedRowCounts;
import com.sca4d.core.api.persistence.Patch;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/**
 * 封装 `DictionaryMapper` 的动态字典与数据库选项读写，并把影响行数转换为 `boolean` 结果。
 *
 * <p>选项按 {@code id} 定位。层级由 {@code parent_id}、{@code level} 和 {@code path} 表示，没有外键，
 * 写入选项的方法在事务内锁定所属动态字典行，再检查父子关系、层级上限和环，因此同一字典上的层级写入互相串行。
 */
public class DictionaryRepository {

    /** 动态字典允许设置的最大层级上限，保证最深的 {@code path} 不超过 1024 个字符。 */
    public static final int MAX_LEVEL_LIMIT = 20;

    private static final LocalizedFieldsSchema NAME_SCHEMA = new LocalizedFieldsSchema(
            Set.of("label"),
            Set.of("label"),
            Map.of("label", 160));

    private final DictionaryMapper mapper;

    private final IdGenerator ids;

    /**
     * 创建字典 Repository。
     *
     * @param mapper 动态字典和数据库选项的 MyBatis Mapper，不能为空
     * @param ids 生成动态字典和选项主键的生成器，不能为空
     */
    public DictionaryRepository(@NotNull DictionaryMapper mapper, @NotNull IdGenerator ids) {
        this.mapper = Objects.requireNonNull(mapper, "Dictionary Mapper 不能为空");
        this.ids = Objects.requireNonNull(ids, "Dictionary ID 生成器不能为空");
    }

    /** @return 全部数据库动态字典 */
    @CheckReturnValue
    public @NotNull @Unmodifiable List<@NotNull DynamicDictionary> findDictionaries() {
        return List.copyOf(mapper.selectDictionaries(null));
    }

    /** @return 指定数据库动态字典；不存在时返回空 */
    @CheckReturnValue
    public @NotNull Optional<DynamicDictionary> findDictionary(@NotNull String key) {
        return mapper.selectDictionaries(Objects.requireNonNull(key, "Dictionary 键不能为空")).stream().findFirst();
    }

    /** @return 指定字典保存的全部数据库选项，按排序值、选项值排序 */
    @CheckReturnValue
    public @NotNull @Unmodifiable List<@NotNull DatabaseDictionaryOption> findOptions(@NotNull String key) {
        return List.copyOf(mapper.selectOptions(Objects.requireNonNull(key, "Dictionary 键不能为空")));
    }

    /**
     * 按主键读取一个数据库选项。
     *
     * @param key 字典键
     * @param id 选项主键
     * @return 选项；不存在或属于其他字典时返回空
     */
    @CheckReturnValue
    public @NotNull Optional<DatabaseDictionaryOption> findOption(@NotNull String key, long id) {
        return Optional.ofNullable(mapper.selectOptionById(Objects.requireNonNull(key, "Dictionary 键不能为空"), id));
    }

    /**
     * 按值读取一个数据库选项。
     *
     * @param key 字典键
     * @param value 选项值，不区分大小写
     * @return 选项；不存在时返回空
     */
    @CheckReturnValue
    public @NotNull Optional<DatabaseDictionaryOption> findOptionByValue(@NotNull String key, @NotNull String value) {
        return Optional.ofNullable(
                mapper.selectOptionByValue(
                        Objects.requireNonNull(key, "Dictionary 键不能为空"),
                        Objects.requireNonNull(value, "Dictionary 值不能为空")));
    }

    /**
     * 分页读取一个节点的直接数据库子选项。
     *
     * @param key 字典键
     * @param parentId 父选项主键；为空读取根层
     * @param enabledOnly 为 {@code true} 时只返回启用的选项，分页在过滤之后计算
     * @param offset 跳过的行数，不能为负数
     * @param limit 最多返回的行数，必须为正数
     * @return 按排序值、选项值排序的子选项；{@code enabledOnly} 为 {@code false} 时包含停用的选项
     * @throws IllegalArgumentException offset 为负数或 limit 不是正数时抛出
     */
    @CheckReturnValue
    public @NotNull @Unmodifiable List<@NotNull DatabaseDictionaryOption> findChildren(
            @NotNull String key,
            @Nullable Long parentId,
            boolean enabledOnly,
            int offset,
            int limit) {
        if (offset < 0 || limit <= 0) {
            throw new IllegalArgumentException("offset 不能为负数，limit 必须为正数");
        }
        return List.copyOf(
                mapper.selectChildren(
                        Objects.requireNonNull(key, "Dictionary 键不能为空"),
                        parentId,
                        enabledOnly,
                        offset,
                        limit));
    }

    /**
     * 搜索数据库选项的值和名称。
     *
     * @param key 字典键
     * @param query 搜索文本，去除首尾空白后不能为空；选项值按前缀匹配，默认 label 和各语言 label 按包含匹配，不区分大小写
     * @param enabledOnly 为 {@code true} 时只返回启用的选项
     * @param limit 最多返回的行数，必须为正数
     * @return 启用的选项在前，各自按排序值、选项值排序
     * @throws IllegalArgumentException query 为空白或 limit 不是正数时抛出
     */
    @CheckReturnValue
    public @NotNull @Unmodifiable List<@NotNull DatabaseDictionaryOption> searchOptions(
            @NotNull String key,
            @NotNull String query,
            boolean enabledOnly,
            int limit) {
        String text = Objects.requireNonNull(query, "Dictionary 搜索文本不能为空").strip();
        if (text.isEmpty() || limit <= 0) {
            throw new IllegalArgumentException("搜索文本不能为空白，limit 必须为正数");
        }

        // LIKE 通配符在搜索文本里按普通字符匹配，所以先用反斜杠转义。
        String escaped = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return List.copyOf(
                mapper.searchOptions(
                        Objects.requireNonNull(key, "Dictionary 键不能为空"),
                        escaped + "%",
                        "%" + escaped + "%",
                        enabledOnly,
                        limit));
    }

    /**
     * 用一次带索引的单条查询判断是否存在启用的同值选项。
     *
     * @param key 字典键
     * @param value 选项值，不区分大小写
     * @return 存在启用的同值数据库选项时为 {@code true}
     */
    @CheckReturnValue
    public boolean hasEnabledOption(@NotNull String key, @NotNull String value) {
        return mapper.existsEnabledOption(
                Objects.requireNonNull(key, "Dictionary 键不能为空"),
                Objects.requireNonNull(value, "Dictionary 值不能为空"));
    }

    /**
     * 读取从根到指定选项、含自身的路径。
     *
     * @param key 字典键
     * @param value 目标选项值，不区分大小写
     * @return 按层级升序的路径；选项不存在时为空列表
     */
    @CheckReturnValue
    public @NotNull @Unmodifiable List<@NotNull DatabaseDictionaryOption> findPath(
            @NotNull String key,
            @NotNull String value) {
        return List.copyOf(
                mapper.selectPath(
                        Objects.requireNonNull(key, "Dictionary 键不能为空"),
                        Objects.requireNonNull(value, "Dictionary 值不能为空")));
    }

    /**
     * 统计一个选项的直接子选项。
     *
     * @param key 字典键
     * @param id 选项主键
     * @return 直接子选项数量
     */
    @CheckReturnValue
    public int countChildren(@NotNull String key, long id) {
        return mapper.countChildren(Objects.requireNonNull(key, "Dictionary 键不能为空"), id);
    }

    /**
     * 新增动态字典。
     *
     * @param key 字典键，全局唯一
     * @param label 默认字典名称
     * @param i18n 按 Locale 保存的完整多语言名称，只允许 {@code label} 字段，可以不包含任何 Locale
     * @param maxLevel 选项允许的最大层级数，1 表示平铺，范围是 1 到 {@link #MAX_LEVEL_LIMIT}
     * @param enabled 字典是否启用
     * @param sortOrder 字典排序值
     * @return 新增成功时为 {@code true}；键已经存在时为 {@code false}，原字典不变
     * @throws IllegalArgumentException i18n 不符合名称限制或 maxLevel 超出范围时抛出
     */
    @CheckReturnValue
    public boolean createDictionary(
            @NotNull String key,
            @NotNull String label,
            @NotNull LocalizedFields i18n,
            int maxLevel,
            boolean enabled,
            int sortOrder) {
        return AffectedRowCounts.changed(
                mapper.insertDictionary(
                        ids.nextId().value(),
                        Objects.requireNonNull(key, "Dictionary 键不能为空"),
                        Objects.requireNonNull(label, "Dictionary 名称不能为空"),
                        NAME_SCHEMA.validate(Objects.requireNonNull(i18n, "Dictionary 多语言名称不能为空")),
                        requireMaxLevel(maxLevel),
                        enabled,
                        sortOrder),
                "新增动态字典");
    }

    /**
     * 按乐观版本完整修改动态字典的名称、层级上限、启用状态和排序值。
     *
     * <p>先锁定字典行，降低 {@code maxLevel} 时检查现有选项没有超过新上限。
     *
     * @param key 字典键
     * @param label 修改后的默认字典名称
     * @param i18n 修改后的完整多语言名称
     * @param maxLevel 修改后的最大层级数，范围是 1 到 {@link #MAX_LEVEL_LIMIT}
     * @param enabled 修改后的启用状态
     * @param sortOrder 修改后的排序值
     * @param version 调用方读取到的乐观锁版本
     * @return 修改成功时为 {@code true}；目标不存在或版本变化时为 {@code false}
     * @throws IllegalArgumentException i18n 不符合名称限制、maxLevel 超出范围，
     *         或现有选项的最深层级超过 maxLevel 时抛出
     */
    @CheckReturnValue
    @Transactional
    public boolean updateDictionary(
            @NotNull String key,
            @NotNull String label,
            @NotNull LocalizedFields i18n,
            int maxLevel,
            boolean enabled,
            int sortOrder,
            long version) {
        String checked = Objects.requireNonNull(key, "Dictionary 键不能为空");
        LocalizedFields checkedName = NAME_SCHEMA.validate(Objects.requireNonNull(i18n, "Dictionary 多语言名称不能为空"));
        requireMaxLevel(maxLevel);

        // 先锁字典行再读取最深层级，避免与并发的选项写入交错；字典不存在时没有可修改的行。
        if (mapper.lockMaxLevel(checked, true) == null) {
            return false;
        }
        Integer deepest = mapper.selectDeepestLevel(checked, "/");
        if (deepest != null && deepest > maxLevel) {
            throw new IllegalArgumentException("字典现有选项的最深层级 " + deepest + " 超过 maxLevel " + maxLevel);
        }
        return AffectedRowCounts.changed(
                mapper.updateDictionary(
                        checked,
                        Patch.set(Objects.requireNonNull(label, "Dictionary 名称不能为空")),
                        Patch.set(checkedName),
                        Patch.set(maxLevel),
                        Patch.set(enabled),
                        Patch.set(sortOrder),
                        version),
                "修改动态字典");
    }

    /**
     * 删除动态字典及其数据库选项。
     *
     * <p>先按版本删除字典，再删除选项，整体提交；版本冲突返回 {@code false} 且不改动选项。
     */
    @CheckReturnValue
    @Transactional
    public boolean deleteDictionary(@NotNull String key, long version) {
        String checked = Objects.requireNonNull(key, "Dictionary 键不能为空");
        if (!AffectedRowCounts.changed(mapper.deleteDictionary(checked, version), "删除动态字典")) {
            return false;
        }
        mapper.deleteOptions(checked);
        return true;
    }

    /**
     * 新增数据库选项，主键由 Repository 生成。
     *
     * <p>在事务内共享锁定动态字典行，根据父选项计算 {@code level} 和 {@code path}。
     * 没有动态字典行的键（可扩展的代码字典）不是层级字典，选项只能是根选项。
     *
     * @param key 动态字典或允许扩展的代码字典键
     * @param value 选项值，字典内忽略大小写唯一，创建后不能修改
     * @param label 默认展示名称
     * @param i18n 按 Locale 保存的完整多语言 label
     * @param parentId 父选项主键；根选项为空
     * @param featured 是否置顶展示
     * @param enabled 是否允许用于新的业务输入
     * @param sortOrder 同一父节点下的展示顺序
     * @return 新选项的主键；同一字典中已有忽略大小写相同的值时为空，没有写入任何行
     * @throws IllegalArgumentException parentId 指向的选项不存在或不属于该字典、代码字典指定了父选项、
     *         新选项层级超过字典 maxLevel，或 label、i18n 不符合限制时抛出
     */
    @CheckReturnValue
    @Transactional
    public @NotNull OptionalLong createOption(
            @NotNull String key,
            @NotNull String value,
            @NotNull String label,
            @NotNull LocalizedFields i18n,
            @Nullable Long parentId,
            boolean featured,
            boolean enabled,
            int sortOrder) {
        String checkedKey = Objects.requireNonNull(key, "Dictionary 键不能为空");
        long id = ids.nextId().value();

        // 共享锁与移动、删除的排他锁互斥，保证读取父选项后它的位置不会在写入前变化。
        Integer maxLevel = mapper.lockMaxLevel(checkedKey, false);
        int level = 1;
        String path = "/" + id + "/";
        if (parentId != null) {
            DatabaseDictionaryOption parent = requireParent(checkedKey, maxLevel, parentId);
            level = parent.level() + 1;
            if (level > maxLevel) {
                throw new IllegalArgumentException("选项层级 " + level + " 超过字典 maxLevel " + maxLevel);
            }
            path = parent.path() + id + "/";
        }

        // 经过 DictionaryOption 校验 label、i18n 和层级字段的组合是否合法。
        DictionaryOption checked = DictionaryOption.database(
                value,
                label,
                i18n,
                id,
                parentId,
                level,
                enabled,
                featured,
                sortOrder);
        int inserted = mapper.insertOption(
                checkedKey,
                id,
                checked.value(),
                Objects.requireNonNull(checked.label(), "Dictionary 标签不能为空"),
                Objects.requireNonNull(checked.i18n(), "Dictionary 多语言标签不能为空"),
                parentId,
                level,
                path,
                featured,
                enabled,
                sortOrder);
        return AffectedRowCounts.changed(inserted, "新增字典选项") ? OptionalLong.of(id) : OptionalLong.empty();
    }

    /**
     * 按选项主键和乐观版本修改名称、置顶、启用状态和排序值。
     *
     * <p>选项值、父选项和层级不会被修改；移动选项使用 {@link #moveOption}。
     *
     * @param key 动态字典或允许扩展的代码字典键
     * @param option 要写入的数据库选项，{@code id()} 指定目标，只使用 label、i18n、featured、enabled 和 sortOrder
     * @param version 调用方读取到的乐观锁版本
     * @return 修改成功时为 {@code true}；目标不存在、属于其他字典或版本变化时为 {@code false}
     * @throws IllegalArgumentException option 是代码定义项时抛出
     */
    @CheckReturnValue
    public boolean updateOption(
            @NotNull String key,
            @NotNull DictionaryOption option,
            long version) {
        DictionaryOption checked = requireDatabaseOption(option);
        return AffectedRowCounts.changed(
                mapper.updateOption(
                        Objects.requireNonNull(key, "Dictionary 键不能为空"),
                        Objects.requireNonNull(checked.id()),
                        Patch.set(Objects.requireNonNull(checked.label(), "Dictionary 标签不能为空")),
                        Patch.set(Objects.requireNonNull(checked.i18n(), "Dictionary 多语言标签不能为空")),
                        Patch.set(checked.featured()),
                        Patch.set(checked.enabled()),
                        Patch.set(checked.sortOrder()),
                        version),
                "修改字典选项");
    }

    /**
     * 把选项连同它的整棵子树移到另一个父选项下，并重算后代的 {@code level} 和 {@code path}。
     *
     * <p>在事务内排他锁定动态字典行。选项自身的版本加一，后代的版本不变。
     *
     * @param key 动态字典键
     * @param id 要移动的选项主键
     * @param newParentId 新父选项主键；为空移到根层
     * @param version 调用方读取到的被移动选项的乐观锁版本
     * @return 移动成功时为 {@code true}；选项不存在、属于其他字典或版本变化时为 {@code false}
     * @throws IllegalArgumentException 新父选项不存在或不属于该字典、新父选项是选项自身或它的后代、
     *         字典不是层级字典却指定了父选项，或移动后子树最深层级超过 maxLevel 时抛出
     */
    @CheckReturnValue
    @Transactional
    public boolean moveOption(@NotNull String key, long id, @Nullable Long newParentId, long version) {
        String checkedKey = Objects.requireNonNull(key, "Dictionary 键不能为空");

        // 排他锁使同一字典上的移动、创建和删除串行，两次并发移动不会各自通过环检查后互相成为对方的后代。
        Integer maxLevel = mapper.lockMaxLevel(checkedKey, true);
        DatabaseDictionaryOption node = mapper.selectOptionById(checkedKey, id);
        if (node == null || node.version() != version) {
            return false;
        }
        int newLevel = 1;
        String newPath = "/" + id + "/";
        if (newParentId != null) {
            DatabaseDictionaryOption parent = requireParent(checkedKey, maxLevel, newParentId);

            // 新父选项的 path 以被移动选项的 path 开头，说明它是选项自身或后代。
            if (parent.path().startsWith(node.path())) {
                throw new IllegalArgumentException("选项不能移到自身或它的后代之下");
            }
            newLevel = parent.level() + 1;
            newPath = parent.path() + id + "/";
        }
        int levelDelta = newLevel - node.level();
        Integer deepest = mapper.selectDeepestLevel(checkedKey, node.path());
        int allowed = maxLevel == null ? 1 : maxLevel;
        if (deepest != null && deepest + levelDelta > allowed) {
            throw new IllegalArgumentException("移动后子树的最深层级 " + (deepest + levelDelta) + " 超过字典 maxLevel " + allowed);
        }
        if (!AffectedRowCounts.changed(mapper.updateOptionParent(checkedKey, id, newParentId, version), "移动字典选项")) {
            return false;
        }
        AffectedRowCounts.requireAtLeast(
                mapper.updateSubtreePath(checkedKey, node.path(), newPath, levelDelta),
                1,
                "重算字典选项子树路径");
        return true;
    }

    /**
     * 按主键和乐观版本删除一个数据库选项；有子选项时不删除。
     *
     * <p>在事务内排他锁定动态字典行，检查子选项与删除之间不会插入新的子选项。
     *
     * @param key 字典键
     * @param id 要删除的选项主键
     * @param version 调用方读取到的选项乐观锁版本
     * @return 删除成功、选项不存在或版本变化、选项仍有子选项三种结果之一
     */
    @CheckReturnValue
    @Transactional
    public @NotNull DictionaryOptionDeletion deleteOption(@NotNull String key, long id, long version) {
        String checked = Objects.requireNonNull(key, "Dictionary 键不能为空");
        mapper.lockMaxLevel(checked, true);
        if (mapper.countChildren(checked, id) > 0) {
            return DictionaryOptionDeletion.HAS_CHILDREN;
        }
        return AffectedRowCounts.changed(mapper.deleteOption(checked, id, version), "删除字典选项")
                ? DictionaryOptionDeletion.DELETED
                : DictionaryOptionDeletion.MISSING_OR_STALE;
    }

    /**
     * 读取并检查父选项。
     *
     * @param maxLevel 所属动态字典的最大层级数；没有动态字典行时为空
     * @throws IllegalArgumentException 没有动态字典行（代码字典不是层级字典），
     *         或父选项不存在、不属于该字典时抛出
     */
    private @NotNull DatabaseDictionaryOption requireParent(
            @NotNull String key,
            @Nullable Integer maxLevel,
            long parentId) {
        if (maxLevel == null) {
            throw new IllegalArgumentException("代码字典的数据库选项不能有父选项: " + key);
        }
        DatabaseDictionaryOption parent = mapper.selectOptionById(key, parentId);
        if (parent == null) {
            throw new IllegalArgumentException("父选项不存在或不属于字典 " + key + ": " + parentId);
        }
        return parent;
    }

    /**
     * 检查动态字典的最大层级数。
     *
     * @throws IllegalArgumentException 小于 1 或大于 {@link #MAX_LEVEL_LIMIT} 时抛出
     */
    private static int requireMaxLevel(int maxLevel) {
        if (maxLevel < 1 || maxLevel > MAX_LEVEL_LIMIT) {
            throw new IllegalArgumentException("maxLevel 必须在 1 到 " + MAX_LEVEL_LIMIT + " 之间: " + maxLevel);
        }
        return maxLevel;
    }

    /**
     * 检查待写入选项是否来自数据库；代码定义的选项只存在于 Java 枚举中，不能写入数据库。
     *
     * @throws IllegalArgumentException option 的 `codeDefined()` 为 {@code true} 时抛出
     */
    private static @NotNull DictionaryOption requireDatabaseOption(@NotNull DictionaryOption option) {
        DictionaryOption checked = Objects.requireNonNull(option, "Dictionary 选项不能为空");
        if (checked.codeDefined()) {
            throw new IllegalArgumentException("代码 Dictionary 选项不能写入数据库");
        }
        return checked;
    }
}
