package com.sca4d.core.spring.dictionary;

import com.sca4d.core.api.i18n.LocalizedFields;
import com.sca4d.core.api.persistence.Patch;
import org.apache.ibatis.annotations.Param;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** 定义动态字典和代码字典扩展项的最小查询与写入 SQL。 */
public interface DictionaryMapper {

    /** @return 全部或指定键的数据库动态字典 */
    @CheckReturnValue
    @NotNull
    List<@NotNull DynamicDictionary> selectDictionaries(@Param("key") @Nullable String key);

    /**
     * 锁定动态字典行并读取它的最大层级数，锁在当前事务结束时释放。
     *
     * @param key 字典键
     * @param exclusive {@code true} 取排他锁，会阻塞同一字典上的其他选项写入；
     *        {@code false} 取共享锁，只与排他锁和字典修改互斥
     * @return 字典的最大层级数；不存在动态字典行（例如代码字典）时为 {@code null}
     */
    @CheckReturnValue
    @Nullable
    Integer lockMaxLevel(@Param("key") @NotNull String key, @Param("exclusive") boolean exclusive);

    /** @return 指定字典保存的全部数据库选项，按排序值、选项值排序 */
    @CheckReturnValue
    @NotNull
    List<@NotNull DatabaseDictionaryOption> selectOptions(@Param("key") @NotNull String key);

    /** @return 指定字典中主键为 {@code id} 的选项；不存在或属于其他字典时为 {@code null} */
    @CheckReturnValue
    @Nullable
    DatabaseDictionaryOption selectOptionById(@Param("key") @NotNull String key, @Param("id") long id);

    /** @return 指定字典中值忽略大小写相同的选项；不存在时为 {@code null} */
    @CheckReturnValue
    @Nullable
    DatabaseDictionaryOption selectOptionByValue(
            @Param("key") @NotNull String key,
            @Param("value") @NotNull String value);

    /**
     * 分页读取一个节点的直接子选项。
     *
     * @param key 字典键
     * @param parentId 父选项主键；{@code null} 读取根层
     * @param enabledOnly 为 {@code true} 时只返回启用的选项
     * @param offset 跳过的行数
     * @param limit 最多返回的行数
     * @return 按排序值、选项值排序的子选项
     */
    @CheckReturnValue
    @NotNull
    List<@NotNull DatabaseDictionaryOption> selectChildren(
            @Param("key") @NotNull String key,
            @Param("parentId") @Nullable Long parentId,
            @Param("enabledOnly") boolean enabledOnly,
            @Param("offset") int offset,
            @Param("limit") int limit);

    /**
     * 搜索选项值、默认 label 和各语言 label。
     *
     * @param key 字典键
     * @param prefix 已转义 LIKE 通配符的选项值前缀模式，转义字符为反斜杠，例如 {@code ea%}
     * @param contains 已转义 LIKE 通配符的 label 包含模式，例如 {@code %east%}
     * @param enabledOnly 为 {@code true} 时只返回启用的选项
     * @param limit 最多返回的行数
     * @return 启用的选项在前，各自按排序值、选项值排序
     */
    @CheckReturnValue
    @NotNull
    List<@NotNull DatabaseDictionaryOption> searchOptions(
            @Param("key") @NotNull String key,
            @Param("prefix") @NotNull String prefix,
            @Param("contains") @NotNull String contains,
            @Param("enabledOnly") boolean enabledOnly,
            @Param("limit") int limit);

    /** @return 指定字典中存在值忽略大小写相同的启用选项时为 {@code true} */
    @CheckReturnValue
    boolean existsEnabledOption(@Param("key") @NotNull String key, @Param("value") @NotNull String value);

    /** @return 从根到值忽略大小写相同的选项、含自身的路径，按层级升序；选项不存在时为空 */
    @CheckReturnValue
    @NotNull
    List<@NotNull DatabaseDictionaryOption> selectPath(
            @Param("key") @NotNull String key,
            @Param("value") @NotNull String value);

    /** @return 指定选项的直接子选项数量 */
    @CheckReturnValue
    int countChildren(@Param("key") @NotNull String key, @Param("id") long id);

    /**
     * 读取路径以 {@code pathPrefix} 开头的选项中最深的层级。
     *
     * @param key 字典键
     * @param pathPrefix 子树根的 path；传入 {@code /} 表示整个字典
     * @return 最深层级；没有匹配的选项时为 {@code null}
     */
    @CheckReturnValue
    @Nullable
    Integer selectDeepestLevel(@Param("key") @NotNull String key, @Param("pathPrefix") @NotNull String pathPrefix);

    /** @return 新增动态字典行数；键冲突时为 {@code 0} */
    @CheckReturnValue
    int insertDictionary(
            @Param("id") long id,
            @Param("key") @NotNull String key,
            @Param("label") @NotNull String label,
            @Param("i18n") @NotNull LocalizedFields i18n,
            @Param("maxLevel") int maxLevel,
            @Param("enabled") boolean enabled,
            @Param("sortOrder") int sortOrder);

    /** @return 按键和版本修改动态字典的行数 */
    @CheckReturnValue
    int updateDictionary(
            @Param("key") @NotNull String key,
            @Param("label") @NotNull Patch<String> label,
            @Param("i18n") @NotNull Patch<LocalizedFields> i18n,
            @Param("maxLevel") @NotNull Patch<Integer> maxLevel,
            @Param("enabled") @NotNull Patch<Boolean> enabled,
            @Param("sortOrder") @NotNull Patch<Integer> sortOrder,
            @Param("version") long version);

    /** @return 按键和版本删除动态字典的行数 */
    @CheckReturnValue
    int deleteDictionary(@Param("key") @NotNull String key, @Param("version") long version);

    /** 删除指定字典的全部数据库选项。 */
    void deleteOptions(@Param("key") @NotNull String key);

    /**
     * 新增一个数据库字典选项。
     *
     * @param key 字典键
     * @param id 选项主键
     * @param value 选项值
     * @param label 缺少翻译时使用的回退标签
     * @param i18n 按 Locale 保存的完整多语言 label
     * @param parentId 父选项主键，根选项为 {@code null}
     * @param level 所在层级
     * @param path 从根到本选项的 id 串，含自身
     * @param featured 是否置顶展示
     * @param enabled 是否允许用于新的业务输入
     * @param sortOrder 同一字典内的展示顺序
     * @return 新增行数；值忽略大小写冲突时为 {@code 0}
     */
    @CheckReturnValue
    int insertOption(
            @Param("key") @NotNull String key,
            @Param("id") long id,
            @Param("value") @NotNull String value,
            @Param("label") @NotNull String label,
            @Param("i18n") @NotNull LocalizedFields i18n,
            @Param("parentId") @Nullable Long parentId,
            @Param("level") int level,
            @Param("path") @NotNull String path,
            @Param("featured") boolean featured,
            @Param("enabled") boolean enabled,
            @Param("sortOrder") int sortOrder);

    /**
     * 按字典键、主键和版本修改选项的名称、置顶、启用状态和排序值；选项值和层级位置不在这里修改。
     *
     * @return 修改行数；目标不存在、属于其他字典或版本变化时为 {@code 0}
     */
    @CheckReturnValue
    int updateOption(
            @Param("key") @NotNull String key,
            @Param("id") long id,
            @Param("label") @NotNull Patch<String> label,
            @Param("i18n") @NotNull Patch<LocalizedFields> i18n,
            @Param("featured") @NotNull Patch<Boolean> featured,
            @Param("enabled") @NotNull Patch<Boolean> enabled,
            @Param("sortOrder") @NotNull Patch<Integer> sortOrder,
            @Param("version") long version);

    /**
     * 按字典键、主键和版本修改选项的父节点并递增版本，不改动后代。
     *
     * @return 修改行数；目标不存在、属于其他字典或版本变化时为 {@code 0}
     */
    @CheckReturnValue
    int updateOptionParent(
            @Param("key") @NotNull String key,
            @Param("id") long id,
            @Param("parentId") @Nullable Long parentId,
            @Param("version") long version);

    /**
     * 把路径以 {@code oldPrefix} 开头的选项改为以 {@code newPrefix} 开头，并同步调整层级。
     * 包含子树根自身；不递增版本。
     *
     * @param key 字典键
     * @param oldPrefix 子树根移动前的 path
     * @param newPrefix 子树根移动后的 path
     * @param levelDelta 层级增量，可以为负数
     * @return 更新的选项数
     */
    @CheckReturnValue
    int updateSubtreePath(
            @Param("key") @NotNull String key,
            @Param("oldPrefix") @NotNull String oldPrefix,
            @Param("newPrefix") @NotNull String newPrefix,
            @Param("levelDelta") int levelDelta);

    /** @return 按字典键、主键和版本删除数据库选项的行数 */
    @CheckReturnValue
    int deleteOption(
            @Param("key") @NotNull String key,
            @Param("id") long id,
            @Param("version") long version);
}
