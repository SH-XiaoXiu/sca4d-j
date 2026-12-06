package com.sca4d.im;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * 以某个参与方名义在会话中发言或阅读的 IAM 身份。Subject 必填；Account 和 Principal 按身份实际情况提供：
 * 企业接待成员以企业参与方的名义出现，带自己的成员 Principal；AI 助手是没有 Principal 的应用 Subject。
 *
 * <p>同一参与方名义下，Subject 与 Principal 相同即是同一个成员；Account 只记录最近一次使用的登录账号。
 */
@SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
public class Member {

    private final @Nullable Long accountId;

    private final @Nullable Long principalId;

    private final @NotNull Party party;

    private final long subjectId;

    /**
     * 创建成员。
     *
     * @param party 成员代表的参与方
     * @param subjectId 成员的正数 Subject 标识
     * @param accountId 成员当前使用的 Account 标识；系统或应用身份为空
     * @param principalId 成员当前使用的 Principal 标识；没有业务身份的 Subject 为空
     * @throws IllegalArgumentException 标识不是正数时抛出
     */
    public Member(
            @NotNull Party party,
            long subjectId,
            @Nullable Long accountId,
            @Nullable Long principalId) {
        this.party = Objects.requireNonNull(party, "成员参与方不能为空");
        if (subjectId <= 0
                || (accountId != null && accountId <= 0)
                || (principalId != null && principalId <= 0)) {
            throw new IllegalArgumentException("成员身份标识必须为正数");
        }
        this.subjectId = subjectId;
        this.accountId = accountId;
        this.principalId = principalId;
    }

    /** @return 成员代表的参与方 */
    @Contract(pure = true)
    public @NotNull Party party() {
        return party;
    }

    /** @return 成员的 Subject 标识 */
    @Contract(pure = true)
    public long subjectId() {
        return subjectId;
    }

    /** @return 成员使用的 Account 标识；系统或应用身份为空 */
    @Contract(pure = true)
    public @Nullable Long accountId() {
        return accountId;
    }

    /** @return 成员的 Principal 标识；没有业务身份的 Subject 为空 */
    @Contract(pure = true)
    public @Nullable Long principalId() {
        return principalId;
    }

    /** @return 是否与另一个成员是同一参与方名义下的同一 Subject 与 Principal */
    @Contract(pure = true)
    public boolean sameAs(@NotNull Member other) {
        return party.equals(other.party)
                && subjectId == other.subjectId
                && Objects.equals(principalId, other.principalId);
    }
}
