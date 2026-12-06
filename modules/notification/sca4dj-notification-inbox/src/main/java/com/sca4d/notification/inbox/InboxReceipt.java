package com.sca4d.notification.inbox;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

/** 站内信实际写入与首次阅读的时间，不包含通知内容。 */
public class InboxReceipt {
    private final @NotNull Instant deliveredAt;

    private final @Nullable Instant readAt;

    private final long accountId;

    private final long messageId;

    /**
     * 创建已写入收件箱的站内信回执。
     *
     * @param messageId 原始通知消息标识
     * @param accountId 收件账号标识
     * @param deliveredAt 站内信写入时间
     * @param readAt 首次标记已读的时间，未读时为空
     */
    public InboxReceipt(long messageId, long accountId, @NotNull Instant deliveredAt, @Nullable Instant readAt) {
        this.messageId = messageId;
        this.accountId = accountId;
        this.deliveredAt = Objects.requireNonNull(deliveredAt, "送达时间不能为空");
        this.readAt = readAt;
    }

    /** @return 原始通知消息标识 */
    public long messageId() {
        return messageId;
    }

    /** @return 收件账号标识 */
    public long accountId() {
        return accountId;
    }

    /** @return 站内信写入收件箱的时间 */
    public @NotNull Instant deliveredAt() {
        return deliveredAt;
    }

    /** @return 首次标记已读的时间；未读时为空 */
    public @Nullable Instant readAt() {
        return readAt;
    }
}
