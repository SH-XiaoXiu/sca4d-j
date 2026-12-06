package com.sca4d.core.api.storage;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * 生成带原文件名的 HTTP {@code Content-Disposition} 响应头值，使浏览器在新标签页标题和默认下载名中显示原文件名，
 * 而不是对象键。
 *
 * <p>输出同时包含两种写法：{@code filename} 是只含可打印 ASCII 的回退值，供不识别扩展写法的客户端使用；
 * {@code filename*} 按 RFC 5987 使用 UTF-8 百分号编码，完整保留中文、空格和引号等字符，识别它的客户端优先使用它。
 * 两者的整体格式遵循 RFC 6266。
 */
public final class ContentDispositionHeader {
    /** RFC 5987 {@code attr-char} 中除字母和数字以外允许原样出现的符号。 */
    private static final @NotNull String ATTRIBUTE_SYMBOLS = "!#$&+-.^_`|~";

    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private ContentDispositionHeader() {
    }

    /**
     * 生成让浏览器直接预览内容并带有原文件名的响应头值。
     *
     * <p>文件名中的控制字符和不成对的代理字符按下划线处理，其余字符保持原样。
     *
     * @param filename 上传时保存的原始文件名，可以包含中文、空格和引号
     * @return 形如 {@code inline; filename="report.pdf"; filename*=UTF-8''report.pdf} 的响应头值
     */
    @Contract(pure = true)
    public static @NotNull String inline(@NotNull String filename) {
        Objects.requireNonNull(filename, "文件名不能为空");
        StringBuilder fallback = new StringBuilder();
        StringBuilder encoded = new StringBuilder();
        filename.codePoints().forEach(codePoint -> {
            boolean printable = !Character.isISOControl(codePoint)
                    && (codePoint < Character.MIN_SURROGATE || codePoint > Character.MAX_SURROGATE);
            int safe = printable ? codePoint : '_';
            appendFallback(fallback, safe);
            appendEncoded(encoded, safe);
        });
        return "inline; filename=\"" + fallback + "\"; filename*=UTF-8''" + encoded;
    }

    /** 追加回退文件名的一个字符：引号和反斜杠按引用对转义，百分号和非 ASCII 字符换成下划线。 */
    private static void appendFallback(@NotNull StringBuilder target, int codePoint) {
        if (codePoint == '"' || codePoint == '\\') {
            target.append('\\').append((char) codePoint);
        } else if (codePoint < 0x20 || codePoint > 0x7E || codePoint == '%') {
            target.append('_');
        } else {
            target.append((char) codePoint);
        }
    }

    /** 追加 RFC 5987 编码的一个字符：{@code attr-char} 原样写出，其余按 UTF-8 字节逐个百分号编码。 */
    private static void appendEncoded(@NotNull StringBuilder target, int codePoint) {
        boolean attributeChar = codePoint < 0x80
                && (Character.isLetterOrDigit(codePoint) || ATTRIBUTE_SYMBOLS.indexOf(codePoint) >= 0);
        if (attributeChar) {
            target.append((char) codePoint);
            return;
        }
        for (byte value : new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8)) {
            target.append('%').append(HEX[(value >> 4) & 0xF]).append(HEX[value & 0xF]);
        }
    }
}
