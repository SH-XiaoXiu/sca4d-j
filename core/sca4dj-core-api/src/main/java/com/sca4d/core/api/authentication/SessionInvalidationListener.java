package com.sca4d.core.api.authentication;

import org.jetbrains.annotations.NotNull;

import java.util.Collection;

/**
 * 接收认证结果和权限的变化，让依据旧授权建立的派生状态失效，例如已经建立的浏览器实时连接。
 *
 * <p>监听器不改变失效代次，也不回滚已经提交的变化。单个监听器抛出异常时，调用方只记录日志，其他监听器照常执行。
 */
public interface SessionInvalidationListener {

    /**
     * 在指定 Account 的 Session 失效代次增加后执行操作。
     *
     * @param accountId Session 已失效的 Account 标识
     */
    void invalidated(long accountId);

    /**
     * 在单个 Session 终止后执行操作，调用时该 Session 的登录状态已经注销。
     *
     * @param sessionId 已终止的 Session 标识
     */
    default void terminated(@NotNull SessionId sessionId) {
    }

    /**
     * 在 Principal 的权限变化提交后执行操作，依据旧权限做出的授权都应当撤销。
     *
     * @param principalIds 权限发生变化的 Principal，不含重复标识
     */
    default void permissionsChanged(@NotNull Collection<@NotNull Long> principalIds) {
    }
}
