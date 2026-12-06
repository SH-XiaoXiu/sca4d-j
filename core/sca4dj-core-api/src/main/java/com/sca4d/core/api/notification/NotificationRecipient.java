package com.sca4d.core.api.notification;

import com.sca4d.core.api.identity.Account;
import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.utils.TextUtils;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * 保存通知接收人的资源类型和稳定标识，不包含渠道地址。接收人是一个被引用的资源，
 * 如 Account 接收人的类型是 {@link Account#RESOURCE_TYPE}。
 */
public class NotificationRecipient {

    private static final int MAX_ID_LENGTH = 256;

    private static final int MAX_TYPE_LENGTH = 128;

    private final @NotNull TreeCode type;

    private final @NotNull String id;

    /**
     * 创建内部通知接收人。
     *
     * @param type 接收人的资源类型，斜杠格式最长 128 个字符
     * @param id   对应类型中的稳定内部标识，最长 256 个字符
     * @throws IllegalArgumentException 类型过长、标识为空白或过长时抛出
     */
    public NotificationRecipient(@NotNull TreeCode type, @NotNull String id) {
        this.type = Objects.requireNonNull(type, "通知接收人类型不能为空");
        if (this.type.format(NameFormat.SLASH).length() > MAX_TYPE_LENGTH) {
            throw new IllegalArgumentException("通知接收人类型不能超过 " + MAX_TYPE_LENGTH + " 个字符");
        }
        String checkedId = TextUtils.requireText(id, "通知接收人标识");
        if (checkedId.length() > MAX_ID_LENGTH) {
            throw new IllegalArgumentException("通知接收人标识不能超过 " + MAX_ID_LENGTH + " 个字符");
        }
        this.id = checkedId;
    }

    /**
     * 创建 Account 通知接收人。
     *
     * @param accountId 正数 Account 标识
     * @return 类型为 {@link Account#RESOURCE_TYPE} 的接收人
     */
    @Contract(pure = true)
    public static @NotNull NotificationRecipient account(long accountId) {
        if (accountId <= 0) {
            throw new IllegalArgumentException("通知 Account 标识必须为正数");
        }
        return new NotificationRecipient(Account.RESOURCE_TYPE, Long.toString(accountId));
    }

    /**
     * @return 接收人的资源类型
     */
    @Contract(pure = true)
    public @NotNull TreeCode type() {
        return type;
    }

    /**
     * @return 对应类型中的内部标识
     */
    @Contract(pure = true)
    public @NotNull String id() {
        return id;
    }
}
