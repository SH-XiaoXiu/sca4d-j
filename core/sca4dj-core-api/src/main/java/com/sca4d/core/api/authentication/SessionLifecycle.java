package com.sca4d.core.api.authentication;

import com.sca4d.core.api.identity.Account;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/** 建立、读取和终止单个权威登录会话。 */
public interface SessionLifecycle {

    /**
     * 使用已经完成的认证事实建立一次登录会话。
     *
     * @param account 已认证账号
     * @param authentications 本次登录接受的认证事实
     * @param loginDevice 登录端标识，例如浏览器、桌面客户端或移动端名称
     * @return 服务端保存的会话，以及只交付给本次调用方的访问令牌
     */
    @CheckReturnValue
    @NotNull
    EstablishedSession establish(
            @NotNull Account account,
            @NotNull List<Authentication> authentications,
            @Nullable String loginDevice);

    /** 按会话标识读取仍然有效的登录会话。 */
    @CheckReturnValue
    @NotNull
    Optional<Session> resolve(@NotNull SessionId sessionId);

    /** 按不透明访问令牌读取仍然有效的登录会话。 */
    @CheckReturnValue
    @NotNull
    Optional<Session> resolveToken(@NotNull String tokenValue);

    /** 读取建立会话时登记的登录端标识。 */
    @CheckReturnValue
    @NotNull
    Optional<String> loginDevice(@NotNull SessionId sessionId);

    /** 终止指定的登录会话，重复调用保持幂等。 */
    void terminate(@NotNull SessionId sessionId, @NotNull SessionTerminationReason reason);
}
