package com.sca4d.im;

import com.sca4d.core.api.error.ErrorCategory;
import com.sca4d.core.api.error.ErrorCode;
import com.sca4d.core.api.error.ErrorCodeRange;
import org.jetbrains.annotations.NotNull;

/** IM 会话和消息操作失败时返回的错误码。 */
@ErrorCodeRange(start = 3600, end = 3699)
public enum ImErrorCode implements ErrorCode {
    /** 会话不存在，或调用方代表的参与方不在会话中；两种情况返回同一结果，不暴露会话是否存在。 */
    CONVERSATION_NOT_FOUND("3600", ErrorCategory.NOT_FOUND, "error.im.conversation-not-found"),
    /** 打开会话时参与方少于两个、有重复，或发起成员不代表其中任何一方。 */
    PARTIES_INVALID("3601", ErrorCategory.VALIDATION, "error.im.parties-invalid"),
    /** 消息没有内容、内容项过多、文字过长，或使用了不支持的内联二进制内容。 */
    MESSAGE_INVALID("3602", ErrorCategory.VALIDATION, "error.im.message-invalid"),
    /** 客户端消息号已经进入归档且在线消息已删除，无法再按在线幂等记录重放。 */
    MESSAGE_ARCHIVED("3603", ErrorCategory.CONFLICT, "error.im.message-archived"),
    /** 归档目录、对象内容或归档水位校验失败。 */
    ARCHIVE_UNREADABLE("3604", ErrorCategory.UNAVAILABLE, "error.im.archive-unreadable");

    private final @NotNull String code;

    private final @NotNull ErrorCategory category;

    private final @NotNull String messageKey;

    ImErrorCode(@NotNull String code, @NotNull ErrorCategory category, @NotNull String messageKey) {
        this.code = code;
        this.category = category;
        this.messageKey = messageKey;
    }

    @Override
    public @NotNull String code() {
        return code;
    }

    @Override
    public @NotNull ErrorCategory category() {
        return category;
    }

    @Override
    public @NotNull String messageKey() {
        return messageKey;
    }
}
