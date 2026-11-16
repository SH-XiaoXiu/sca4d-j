package com.sca4d.core.api.dictionary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sca4d.core.api.i18n.LocalizedFields;
import com.sca4d.core.api.i18n.MessageText;
import com.sca4d.core.api.i18n.TranslatedText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.Map;

class DictionaryOptionTest {

    @Test
    @DisplayName("代码字典项使用消息键且不携带数据库翻译、id 和层级信息")
    void createsCodeOptionWithMessageKey() {
        DictionaryOption option = DictionaryOption.code("ACTIVE", "dictionary.status.active", true, 10);

        assertTrue(option.codeDefined());
        assertNull(option.label());
        assertNull(option.i18n());
        assertNull(option.id());
        assertNull(option.parentId());
        assertEquals(1, option.level());
        assertFalse(option.featured());
        assertEquals("dictionary.status.active", assertInstanceOf(MessageText.class, option.labelText()).key());
    }

    @Test
    @DisplayName("数据库字典项使用多语言 label 保留默认回退，并携带主键、父选项和层级")
    void createsDatabaseOptionWithTranslatedLabel() {
        LocalizedFields i18n = LocalizedFields.of(
                Map.of(Locale.SIMPLIFIED_CHINESE, Map.of("label", "启用")));
        DictionaryOption option = DictionaryOption.database("ACTIVE", "Active", i18n, 45L, 12L, 2, true, true, 10);

        TranslatedText label = assertInstanceOf(TranslatedText.class, option.labelText());
        assertEquals("Active", label.fallback());
        assertEquals("启用", label.translations().get(Locale.SIMPLIFIED_CHINESE));
        assertEquals(i18n, option.i18n());
        assertEquals(45L, option.id());
        assertEquals(12L, option.parentId());
        assertEquals(2, option.level());
        assertTrue(option.featured());
    }

    @Test
    @DisplayName("数据库字典项拒绝未知多语言字段")
    void rejectsUnknownI18nField() {
        LocalizedFields i18n = LocalizedFields.of(
                Map.of(Locale.SIMPLIFIED_CHINESE, Map.of("name", "启用")));

        assertThrows(
                IllegalArgumentException.class,
                () -> DictionaryOption.database("ACTIVE", "Active", i18n, 1L, null, 1, true, false, 10));
    }

    @Test
    @DisplayName("数据库字典项必须有正数主键，子选项层级必须大于 1，根选项层级必须为 1")
    void rejectsInvalidIdentifierAndLevel() {
        LocalizedFields i18n = LocalizedFields.of(Map.of());
        assertThrows(
                IllegalArgumentException.class,
                () -> DictionaryOption.database("A", "a", i18n, 0L, null, 1, true, false, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> DictionaryOption.database("A", "a", i18n, 1L, 1L, 1, true, false, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> DictionaryOption.database("A", "a", i18n, 2L, null, 2, true, false, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> DictionaryOption.database("A", "a", i18n, 3L, 2L, 1, true, false, 0));
    }
}
