package com.sca4d.notification.inbox;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jetbrains.annotations.Contract;

/** 通知在线浏览器重新读取指定 Account 收件箱。 */
@SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
public class InboxChanged {

    private final long accountId;

    /** @param accountId 收件箱所属 Account */
    public InboxChanged(long accountId) {
        if (accountId <= 0) {
            throw new IllegalArgumentException("Account 标识必须为正数");
        }
        this.accountId = accountId;
    }

    /** @return 收件箱所属 Account；浏览器事件载荷的 `accountId` 字段 */
    @JsonProperty("accountId")
    @Contract(pure = true)
    public long accountId() {
        return accountId;
    }
}
