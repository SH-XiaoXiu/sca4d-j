package com.sca4d.core.api.dictionary;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** 查询 Java 枚举与数据库选项聚合后的字典。 */
public interface Dictionaries {

    /**
     * 返回当前应用声明或数据库创建的全部字典键。
     *
     * @return 按键排序的不可修改集合
     */
    @CheckReturnValue
    @NotNull
    @Unmodifiable
    Set<@NotNull String> keys();

    /**
     * 返回代码字典是否明确允许数据库增加选项。
     *
     * @param key 字典键
     * @return 可扩展代码字典返回 {@code true}；动态字典和封闭代码字典返回 {@code false}
     * @throws IllegalArgumentException 字典不存在时抛出
     */
    @CheckReturnValue
    boolean allowsDatabaseOptions(@NotNull String key);

    /**
     * 查询一个字典的代码选项与数据库选项。
     *
     * <p>层级字典返回全部层级的节点，只适合选项总数很小的字典；选项可能很多时使用
     * {@link #children(String, Long, boolean, int, int)} 和 {@link #search(String, String, boolean, int)}。
     *
     * @param key 字典键
     * @return 先按排序值、再按选项值排序的不可修改选项，包含停用的选项
     * @throws IllegalArgumentException 字典不存在时抛出
     */
    @CheckReturnValue
    @NotNull
    @Unmodifiable
    List<@NotNull DictionaryOption> options(@NotNull String key);

    /**
     * 判断字典中是否存在指定值的启用选项。
     *
     * <p>值按不区分大小写比较，只有启用的选项算包含，停用的选项返回 {@code false}。
     * 数据库字典只执行一次带索引的单条查询，不读取整个字典。
     *
     * @param key 字典键
     * @param value 选项值
     * @return 存在启用的同值选项时返回 {@code true}
     * @throws IllegalArgumentException 字典不存在时抛出
     */
    @CheckReturnValue
    boolean contains(@NotNull String key, @NotNull String value);

    /**
     * 按值查询一个选项，包含停用的选项。
     *
     * @param key 字典键
     * @param value 选项值，不区分大小写
     * @return 匹配的选项；字典中没有该值时返回空
     * @throws IllegalArgumentException 字典不存在时抛出
     */
    @CheckReturnValue
    @NotNull
    Optional<DictionaryOption> option(@NotNull String key, @NotNull String value);

    /**
     * 分页查询某个节点的直接子选项。
     *
     * <p>结果按排序值、再按选项值排序；不会把置顶选项提前，是否提前由调用方决定。
     * 代码字典和平铺字典没有层级：{@code parentId} 为空时分页返回全部选项，不为空时返回空列表。
     *
     * @param key 字典键
     * @param parentId 父选项的主键；为空表示取根层
     * @param enabledOnly 为 {@code true} 时只返回启用的选项，分页在过滤之后计算，不会因为过滤得到不足一页的结果
     * @param offset 跳过的选项数，不能为负数
     * @param limit 返回的最大选项数，必须为正数
     * @return 不可修改的子选项
     * @throws IllegalArgumentException 字典不存在、offset 为负数或 limit 不是正数时抛出
     */
    @CheckReturnValue
    @NotNull
    @Unmodifiable
    List<@NotNull DictionaryOption> children(
            @NotNull String key,
            @Nullable Long parentId,
            boolean enabledOnly,
            int offset,
            int limit);

    /**
     * 在一个字典的全部层级中搜索选项。
     *
     * <p>选项值按前缀匹配；默认 label 和 i18n 中各语言的 label 按包含匹配；全部不区分大小写。
     * 代码选项的名称来自消息键，只按选项值匹配。启用的选项排在停用的选项前，各自再按排序值、选项值排序。
     *
     * @param key 字典键
     * @param query 搜索文本，去除首尾空白后不能为空
     * @param enabledOnly 为 {@code true} 时只返回启用的选项
     * @param limit 返回的最大选项数，必须为正数
     * @return 不可修改的匹配选项
     * @throws IllegalArgumentException 字典不存在、query 为空白或 limit 不是正数时抛出
     */
    @CheckReturnValue
    @NotNull
    @Unmodifiable
    List<@NotNull DictionaryOption> search(
            @NotNull String key,
            @NotNull String query,
            boolean enabledOnly,
            int limit);

    /**
     * 查询从根选项到指定选项的路径。
     *
     * @param key 字典键
     * @param value 目标选项值，不区分大小写
     * @return 从根到目标、包含目标自身的选项；字典中没有该值时返回空列表
     * @throws IllegalArgumentException 字典不存在时抛出
     */
    @CheckReturnValue
    @NotNull
    @Unmodifiable
    List<@NotNull DictionaryOption> path(@NotNull String key, @NotNull String value);
}
