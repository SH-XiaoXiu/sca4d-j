package com.sca4d.core.api.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/** 验证内联预览的 Content-Disposition 值同时给出 ASCII 回退名和 RFC 5987 编码名。 */
class ContentDispositionHeaderTest {

    @Test
    @DisplayName("ASCII 文件名原样写入两种参数")
    void keepsPlainAsciiFilename() {
        assertEquals(
                "inline; filename=\"quotation-2026.pdf\"; filename*=UTF-8''quotation-2026.pdf",
                ContentDispositionHeader.inline("quotation-2026.pdf"));
    }

    @Test
    @DisplayName("中文和空格按 UTF-8 百分号编码，回退名用下划线占位")
    void encodesChineseAndSpaces() {
        assertEquals(
                "inline; filename=\"__ 2026.pdf\"; filename*=UTF-8''%E6%8A%A5%E4%BB%B7%202026.pdf",
                ContentDispositionHeader.inline("报价 2026.pdf"));
    }

    @Test
    @DisplayName("引号和反斜杠在回退名中转义，在编码名中百分号编码")
    void escapesQuotesAndBackslashes() {
        assertEquals(
                "inline; filename=\"a\\\"b\\\\c.pdf\"; filename*=UTF-8''a%22b%5Cc.pdf",
                ContentDispositionHeader.inline("a\"b\\c.pdf"));
    }

    @Test
    @DisplayName("百分号、分号和控制字符不能破坏响应头")
    void neutralizesHeaderMetacharacters() {
        String header = ContentDispositionHeader.inline("100%;\r\nSet-Cookie: x=1.pdf");

        assertFalse(header.contains("\r"));
        assertFalse(header.contains("\n"));
        assertEquals(
                "inline; filename=\"100_;__Set-Cookie: x=1.pdf\"; filename*=UTF-8''100%25%3B__Set-Cookie%3A%20x%3D1.pdf",
                header);
    }

    @Test
    @DisplayName("编码名还原后与原文件名一致")
    void roundTripsThroughEncodedParameter() {
        for (String filename : new String[] {
                "报价 2026.pdf",
                "合同 \"终稿\" 副本.pdf",
                "សន្យា.pdf",
                "견적서 (최종).pdf",
                "emoji 😀.png",
                "a+b&c=d'e.txt"
        }) {
            String header = ContentDispositionHeader.inline(filename);
            String encoded = header.substring(header.indexOf("filename*=UTF-8''") + "filename*=UTF-8''".length());

            assertTrue(encoded.chars().allMatch(c -> c < 0x80 && c > 0x20), filename);
            assertEquals(filename, URLDecoder.decode(encoded.replace("+", "%2B"), StandardCharsets.UTF_8));
        }
    }

    @Test
    @DisplayName("不成对的代理字符按下划线处理")
    void replacesLoneSurrogate() {
        assertEquals(
                "inline; filename=\"a_b\"; filename*=UTF-8''a_b",
                ContentDispositionHeader.inline("a\uD800b"));
    }
}
