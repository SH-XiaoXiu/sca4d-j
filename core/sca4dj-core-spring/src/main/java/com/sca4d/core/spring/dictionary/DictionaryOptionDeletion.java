package com.sca4d.core.spring.dictionary;

/** 表示 `DictionaryRepository.deleteOption` 的三种结果。 */
public enum DictionaryOptionDeletion {

    /** 选项已删除。 */
    DELETED,

    /** 选项不存在、属于其他字典，或调用方提供的乐观锁版本已变化，没有删除任何行。 */
    MISSING_OR_STALE,

    /** 选项仍有子选项，没有删除任何行；需要先删除或移走全部子选项。 */
    HAS_CHILDREN
}
