package com.sca4d.im.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 配置 IM 消息内容和分页的上限。 */
@ConfigurationProperties("sca4dj.im")
public class ImProperties {

    private int maxContents = 9;

    private int maxTextLength = 5000;

    private int maxPageSize = 100;

    /** 创建使用默认上限的配置。 */
    public ImProperties() {
    }

    /** @return 一条消息最多携带的内容项数 */
    public int getMaxContents() {
        return maxContents;
    }

    /** @param value 1 到 50 项 */
    public void setMaxContents(int value) {
        maxContents = bounded(value, 50, "IM 消息内容项数上限");
    }

    /** @return 一项文字内容最多的字符数 */
    public int getMaxTextLength() {
        return maxTextLength;
    }

    /** @param value 1 到 100000 个字符 */
    public void setMaxTextLength(int value) {
        maxTextLength = bounded(value, 100_000, "IM 文字长度上限");
    }

    /** @return 会话列表和消息列表一页最多的条数 */
    public int getMaxPageSize() {
        return maxPageSize;
    }

    /** @param value 1 到 500 条 */
    public void setMaxPageSize(int value) {
        maxPageSize = bounded(value, 500, "IM 分页条数上限");
    }

    private static int bounded(int value, int maximum, String name) {
        if (value < 1 || value > maximum) {
            throw new IllegalArgumentException(name + "必须在 1 到 " + maximum + " 之间");
        }
        return value;
    }
}
