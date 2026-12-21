package com.sca4d.im.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;

/** 配置 IM 消息内容和分页的上限。 */
@ConfigurationProperties("sca4dj.im")
public class ImProperties {

    private final Archive archive = new Archive();

    /** @return IM 消息归档配置；返回同一个可绑定 Spring 配置对象 */
    public @NotNull Archive getArchive() {
        return archive;
    }

    private int maxContents = 9;

    private int maxTextLength = 5000;

    private int maxPageSize = 100;

    /** 按段写入私有文件存储的 IM 归档配置。 */
    public static class Archive {

        private boolean enabled;

        private @Nullable Duration retention;

        private int keepRecentMessages = 100;

        private @NotNull Duration interval = Duration.ofHours(1);

        private int batchMessages = 5000;

        private @NotNull Duration dedupRetention = Duration.ofDays(30);

        private @Nullable String container;

        /** @return 是否启用周期归档；关闭时不创建归档对象和 Job */
        public boolean isEnabled() {
            return enabled;
        }

        /** @param value 是否启用归档；启用后还必须通过 {@link #validate()} 校验其余字段 */
        public void setEnabled(boolean value) {
            enabled = value;
        }

        /** @return 在线消息保留时长；未配置时为空，启用归档会启动失败 */
        public @Nullable Duration getRetention() {
            return retention;
        }

        /** @param value 在线消息保留时长；必须为正数 */
        public void setRetention(@Nullable Duration value) {
            retention = value;
        }

        /** @return 每个会话始终留在在线表中的最近消息数 */
        public int getKeepRecentMessages() {
            return keepRecentMessages;
        }

        /** @param value 在线保留消息数；必须为正数 */
        public void setKeepRecentMessages(int value) {
            keepRecentMessages = value;
        }

        /** @return 归档 Job 的固定扫描间隔 */
        public @NotNull Duration getInterval() {
            return interval;
        }

        /** @param value 归档 Job 的扫描间隔；必须为正数 */
        public void setInterval(@NotNull Duration value) {
            interval = value;
        }

        /** @return 单个归档对象最多包含的消息数 */
        public int getBatchMessages() {
            return batchMessages;
        }

        /** @param value 单个对象的消息数上限；必须为正数 */
        public void setBatchMessages(int value) {
            batchMessages = value;
        }

        /** @return 已归档客户端消息号的去重保留时长 */
        public @NotNull Duration getDedupRetention() {
            return dedupRetention;
        }

        /** @param value 去重记录保留时长；必须为正数 */
        public void setDedupRetention(@NotNull Duration value) {
            dedupRetention = value;
        }

        /** @return 归档对象所在的私有存储容器；启用归档时不能为空 */
        public @Nullable String getContainer() {
            return container;
        }

        /** @param value 归档对象所在的私有存储容器，必须等于 FileStorage 默认容器 */
        public void setContainer(@Nullable String value) {
            container = value;
        }

        /**
         * 校验启用归档时的存储位置和批次边界。
         *
         * @throws IllegalArgumentException 启用归档但缺少正保留期、容器或正批次配置时抛出
         */
        public void validate() {
            if (!enabled) {
                return;
            }
            if (retention == null || !retention.isPositive()) {
                throw new IllegalArgumentException("sca4dj.im.archive.retention 必须为正时长");
            }
            if (container == null || container.isBlank()) {
                throw new IllegalArgumentException("sca4dj.im.archive.container 必须指定私有存储容器");
            }
            if (keepRecentMessages < 1
                    || batchMessages < 1
                    || !interval.isPositive()
                    || !dedupRetention.isPositive()) {
                throw new IllegalArgumentException("归档的在线保留条数、分段条数、任务间隔与去重保留期必须为正");
            }
        }
    }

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
