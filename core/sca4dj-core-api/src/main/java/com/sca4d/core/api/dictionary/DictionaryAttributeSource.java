package com.sca4d.core.api.dictionary;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/** 由拥有字典的应用领域实现，声明字典键携带的公共属性。 */
public interface DictionaryAttributeSource {

    /**
     * 返回该领域声明的字典属性。
     *
     * @return 不可修改的声明列表；没有声明时返回空列表
     */
    @NotNull
    @Unmodifiable
    List<@NotNull DictionaryAttributes> dictionaryAttributes();
}
