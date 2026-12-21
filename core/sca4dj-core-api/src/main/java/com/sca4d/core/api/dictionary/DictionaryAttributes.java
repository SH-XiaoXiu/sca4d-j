package com.sca4d.core.api.dictionary;

import com.sca4d.core.api.name.code.Attribute;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** 保存一个字典键声明的属性值。具体属性由应用层提供，公共 API 不定义业务轴。 */
public class DictionaryAttributes {

    private final @NotNull String key;

    private final @NotNull @Unmodifiable List<@NotNull Attribute> attributes;

    /**
     * 创建字典属性声明。
     *
     * @param key 字典稳定键
     * @param attributes 字典携带的属性，可以为空
     * @throws NullPointerException 字典键、属性数组或数组元素为空时抛出
     * @throws IllegalArgumentException 字典键为空白或属性重复时抛出
     */
    public DictionaryAttributes(@NotNull String key, @NotNull Attribute... attributes) {
        String checkedKey = Objects.requireNonNull(key, "字典键不能为空").strip();
        if (checkedKey.isEmpty()) {
            throw new IllegalArgumentException("字典键不能为空白");
        }
        List<Attribute> checked = Arrays.stream(Objects.requireNonNull(attributes, "字典属性不能为空"))
                .map(attribute -> Objects.requireNonNull(attribute, "字典属性不能为空"))
                .toList();
        if (checked.stream().distinct().count() != checked.size()) {
            throw new IllegalArgumentException("同一字典属性不能重复声明 | key=" + checkedKey);
        }
        this.key = checkedKey;
        this.attributes = List.copyOf(checked);
    }

    /** @return 字典稳定键 */
    public @NotNull String key() {
        return key;
    }

    /** @return 不可修改的字典属性列表 */
    public @NotNull @Unmodifiable List<@NotNull Attribute> attributes() {
        return attributes;
    }
}
