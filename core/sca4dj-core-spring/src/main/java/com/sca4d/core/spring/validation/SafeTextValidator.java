package com.sca4d.core.spring.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Set;

/** 按 Unicode 码点检查 SafeText 的长度和字符类别。 */
public class SafeTextValidator implements ConstraintValidator<SafeText, String> {

    private int max;

    private Set<SafeTextCharacter> characters;

    private boolean multiline;

    @Override
    public void initialize(@NotNull SafeText annotation) {
        if (annotation.max() < 0) {
            throw new IllegalArgumentException("@SafeText max 不能小于 0");
        }
        max = annotation.max();
        characters = annotation.characters().length == 0
                ? EnumSet.noneOf(SafeTextCharacter.class)
                : EnumSet.copyOf(Set.of(annotation.characters()));
        multiline = annotation.multiline();
        if (multiline) {
            characters.add(SafeTextCharacter.WHITESPACE);
        }
    }

    @Override
    public boolean isValid(@Nullable String value, @Nullable ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return true;
        }
        if (value.codePointCount(0, value.length()) > max) {
            return false;
        }
        for (int offset = 0; offset < value.length();) {
            int codePoint = value.codePointAt(offset);
            if (!allowed(codePoint)) {
                return false;
            }
            offset += Character.charCount(codePoint);
        }
        return true;
    }

    private boolean allowed(int codePoint) {
        if (codePoint == '\n' || codePoint == '\r') {
            return multiline;
        }
        if (Character.isWhitespace(codePoint)) {
            return characters.contains(SafeTextCharacter.WHITESPACE);
        }
        int type = Character.getType(codePoint);
        if (Character.isLetter(codePoint)) {
            return characters.contains(SafeTextCharacter.LETTER);
        }
        if (Character.isDigit(codePoint) || type == Character.LETTER_NUMBER || type == Character.OTHER_NUMBER) {
            return characters.contains(SafeTextCharacter.NUMBER);
        }
        if (type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK) {
            return characters.contains(SafeTextCharacter.MARK);
        }
        if (type >= Character.CONNECTOR_PUNCTUATION && type <= Character.OTHER_PUNCTUATION) {
            return characters.contains(SafeTextCharacter.PUNCTUATION);
        }
        if (type >= Character.MATH_SYMBOL && type <= Character.OTHER_SYMBOL) {
            return characters.contains(SafeTextCharacter.SYMBOL)
                    || (characters.contains(SafeTextCharacter.EMOJI) && isEmoji(codePoint));
        }
        return characters.contains(SafeTextCharacter.EMOJI) && isEmoji(codePoint);
    }

    private static boolean isEmoji(int codePoint) {
        return (codePoint >= 0x1F000 && codePoint <= 0x1FAFF)
                || (codePoint >= 0x2600 && codePoint <= 0x27BF)
                || codePoint == 0x00A9
                || codePoint == 0x00AE
                || codePoint == 0x203C
                || codePoint == 0x2049;
    }
}
