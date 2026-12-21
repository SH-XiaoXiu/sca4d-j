package com.sca4d.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sca4d.core.api.dictionary.DictionaryAttributeRegistry;
import com.sca4d.core.api.dictionary.DictionaryAttributeSource;
import com.sca4d.core.api.dictionary.DictionaryAttributes;
import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.Attribute;
import com.sca4d.core.api.name.code.AttributeAxis;
import com.sca4d.core.api.name.code.AttributeConstraint;
import org.junit.jupiter.api.Test;

import java.util.List;

class DictionaryAttributeRegistryTest {

    private static final AttributeAxis CLASSIFICATION = new AttributeAxis(
            new Attribute("CLASSIFICATION"),
            AttributeConstraint.OPTIONAL_EXCLUSIVE);

    private static final AttributeAxis CHANNEL = new AttributeAxis(
            new Attribute("CHANNEL"),
            AttributeConstraint.REQUIRED_EXCLUSIVE);

    @Test
    void registersOptionalExclusiveAttributesWithoutBusinessSpecificVocabulary() {
        DictionaryAttributeRegistry registry = new DictionaryAttributeRegistry(
                List.<DictionaryAttributeSource>of(
                        () -> List.of(
                                new DictionaryAttributes(
                                        "example.status",
                                        new Attribute("CHANNEL:WEB"),
                                        new Attribute("CLASSIFICATION:PUBLIC")),
                                new DictionaryAttributes("example.generic", new Attribute("CHANNEL:APP")))),
                List.of(CLASSIFICATION, CHANNEL));

        assertEquals(2, registry.keys().size());
        assertTrue(registry.keys().contains("example.status"));
        assertTrue(registry.keys().contains("example.generic"));
        assertEquals(
                List.of("CHANNEL:WEB", "CLASSIFICATION:PUBLIC"),
                registry.attributes("example.status")
                        .stream()
                        .map(attribute -> attribute.format(NameFormat.COLON))
                        .sorted()
                        .toList());
    }

    @Test
    void rejectsMissingRequiredAxisAndMultipleOptionalExclusiveValues() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new DictionaryAttributeRegistry(
                        List.<DictionaryAttributeSource>of(
                                () -> List.of(
                                        new DictionaryAttributes(
                                                "example.missing",
                                                new Attribute("CLASSIFICATION:PUBLIC")))),
                        List.of(CLASSIFICATION, CHANNEL)));

        assertThrows(
                IllegalArgumentException.class,
                () -> new DictionaryAttributeRegistry(
                        List.<DictionaryAttributeSource>of(
                                () -> List.of(
                                        new DictionaryAttributes(
                                                "example.multiple",
                                                new Attribute("CHANNEL:WEB"),
                                                new Attribute("CHANNEL:APP")))),
                        List.of(CHANNEL)));
    }
}
