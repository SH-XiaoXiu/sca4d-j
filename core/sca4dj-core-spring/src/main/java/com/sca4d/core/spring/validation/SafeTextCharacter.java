package com.sca4d.core.spring.validation;

/** SafeText 可允许的字符类别。类别按 Unicode 码点判断。 */
public enum SafeTextCharacter {
    /** 字母，包括中文、日文、韩文等文字。 */
    LETTER,
    /** 组合标记，例如重音符号。 */
    MARK,
    /** 十进制数字及其他 Unicode 数字。 */
    NUMBER,
    /** 标点符号。 */
    PUNCTUATION,
    /** 数学、货币、装饰等符号。 */
    SYMBOL,
    /** 空格、制表符、换行和回车。 */
    WHITESPACE,
    /** 常见 Unicode Emoji 码点。 */
    EMOJI
}
