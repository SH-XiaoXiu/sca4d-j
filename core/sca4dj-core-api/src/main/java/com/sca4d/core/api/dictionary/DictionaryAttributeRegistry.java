package com.sca4d.core.api.dictionary;

import com.sca4d.core.api.name.code.Attribute;
import com.sca4d.core.api.name.code.AttributeAxis;
import com.sca4d.core.api.name.code.AttributeConstraint;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 收集并校验字典属性声明。
 *
 * <p>注册器不定义业务轴。调用方必须传入应用声明的 {@link AttributeAxis}，启动时会检查属性归属、字典键重复和每条轴的数量约束。
 * 校验失败时构造失败，成功后只读返回登记结果。
 */
public class DictionaryAttributeRegistry {

    private final @NotNull Map<String, List<Attribute>> byKey;

    private final @NotNull List<AttributeAxis> axes;

    /**
     * 创建字典属性注册表。
     *
     * @param sources 应用提供的字典属性声明
     * @param axes 应用提供的属性轴及其约束
     * @throws IllegalArgumentException 属性不属于任一轴、同一属性匹配多个轴、字典键重复或轴约束不满足时抛出
     */
    public DictionaryAttributeRegistry(
            @NotNull Collection<? extends DictionaryAttributeSource> sources,
            @NotNull Collection<? extends AttributeAxis> axes) {
        this.axes = List.copyOf(Objects.requireNonNull(axes, "属性轴不能为空"));
        Map<String, List<Attribute>> declared = new LinkedHashMap<>();
        for (DictionaryAttributeSource source : Objects.requireNonNull(sources, "字典属性来源不能为空")) {
            DictionaryAttributeSource checkedSource = Objects.requireNonNull(source, "字典属性来源不能为空");
            for (DictionaryAttributes attributes : Objects.requireNonNull(
                    checkedSource.dictionaryAttributes(),
                    "字典属性来源不能返回 null")) {
                DictionaryAttributes checked = Objects.requireNonNull(attributes, "字典属性声明不能为空");
                if (declared.putIfAbsent(checked.key(), checked.attributes()) != null) {
                    throw new IllegalArgumentException("字典属性被声明多次 | key=" + checked.key());
                }
                for (Attribute attribute : checked.attributes()) {
                    matchingAxis(attribute);
                }
                validateConstraints(checked.attributes());
            }
        }
        byKey = Map.copyOf(declared);
    }

    /** @return 全部已登记字典键的不可修改集合 */
    @CheckReturnValue
    public @NotNull @Unmodifiable Set<@NotNull String> keys() {
        return Set.copyOf(byKey.keySet());
    }

    /**
     * 读取一个字典的属性。
     *
     * @param key 字典稳定键
     * @return 不可修改的属性列表；未声明时返回空列表
     */
    @CheckReturnValue
    public @NotNull @Unmodifiable List<@NotNull Attribute> attributes(@NotNull String key) {
        return byKey.getOrDefault(Objects.requireNonNull(key, "字典键不能为空"), List.of());
    }

    /** @param key 字典稳定键 @return 已声明返回 true，未声明返回 false */
    @CheckReturnValue
    public boolean contains(@NotNull String key) {
        return byKey.containsKey(Objects.requireNonNull(key, "字典键不能为空"));
    }

    private @NotNull AttributeAxis matchingAxis(@NotNull Attribute attribute) {
        List<AttributeAxis> matches = axes.stream().filter(axis -> axis.contains(attribute)).toList();
        if (matches.isEmpty()) {
            throw new IllegalArgumentException("字典属性不在登记的轴上 | attribute=" + attribute);
        }
        if (matches.size() > 1) {
            throw new IllegalArgumentException("字典属性匹配多个属性轴 | attribute=" + attribute);
        }
        return matches.getFirst();
    }

    private void validateConstraints(@NotNull List<Attribute> attributes) {
        for (AttributeAxis axis : axes) {
            int count = 0;
            for (Attribute attribute : attributes) {
                if (axis.contains(attribute)) {
                    count++;
                }
            }
            AttributeConstraint constraint = axis.constraint();
            if ((constraint == AttributeConstraint.REQUIRED_EXCLUSIVE && count != 1)
                    || (constraint == AttributeConstraint.OPTIONAL_EXCLUSIVE && count > 1)) {
                throw new IllegalArgumentException(
                        "字典属性数量不满足轴约束 | axis=" + axis.root() + " count=" + count);
            }
        }
    }
}
