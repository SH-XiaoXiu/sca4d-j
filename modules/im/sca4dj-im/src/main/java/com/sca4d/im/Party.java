package com.sca4d.im;

import com.sca4d.core.api.identity.Account;
import com.sca4d.core.api.identity.Principal;
import com.sca4d.core.api.identity.Subject;
import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.resource.Resource;
import com.sca4d.core.api.webrealtime.WebRealtimeTarget;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * 会话的一方。它是一个 {@link Resource}：IAM 身份本身就是资源，类型为 {@link Principal#RESOURCE_TYPE}、
 * {@link Subject#RESOURCE_TYPE} 或 {@link Account#RESOURCE_TYPE} 的参与方（如 `IAM/PRINCIPAL:123`）直接代表一个身份；
 * 具体应用声明的资源（如一家企业或平台客服）代表一组可以替它发言的身份。
 *
 * <p>会话事件发往 {@link WebRealtimeTarget#resource(Resource)} 返回的目标：身份方的在线客户端自动接收；
 * 资源方的客户端需要订阅具体应用通过 `WebRealtimeSubscriptionPolicy` 授权的 Topic。
 */
@SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
public class Party implements Resource {

    private static final int MAX_ID_LENGTH = 256;

    private static final int MAX_TYPE_LENGTH = 128;

    private final @NotNull TreeCode type;

    private final @NotNull String id;

    /**
     * 创建参与方。
     *
     * @param type 参与方资源类型，斜杠格式不超过 128 个字符
     * @param id 类型内的稳定标识，非空白且不超过 256 个字符
     * @throws IllegalArgumentException 类型或标识超出长度、标识为空白时抛出
     */
    public Party(@NotNull TreeCode type, @NotNull String id) {
        this.type = Objects.requireNonNull(type, "参与方类型不能为空");
        if (type.format(NameFormat.SLASH).length() > MAX_TYPE_LENGTH) {
            throw new IllegalArgumentException("参与方类型不能超过 " + MAX_TYPE_LENGTH + " 个字符");
        }
        String checked = Objects.requireNonNull(id, "参与方标识不能为空").strip();
        if (checked.isEmpty() || checked.length() > MAX_ID_LENGTH) {
            throw new IllegalArgumentException("参与方标识必须是 1 到 " + MAX_ID_LENGTH + " 个字符");
        }
        this.id = checked;
    }

    /** @return 代表指定 Principal 的参与方 */
    @Contract(value = "_ -> new", pure = true)
    public static @NotNull Party principal(long principalId) {
        return new Party(Principal.RESOURCE_TYPE, positive(principalId, "Principal 标识"));
    }

    /** @return 代表指定 Subject 的参与方，用于没有 Principal 的应用身份，如 AI 助手 */
    @Contract(value = "_ -> new", pure = true)
    public static @NotNull Party subject(long subjectId) {
        return new Party(Subject.RESOURCE_TYPE, positive(subjectId, "Subject 标识"));
    }

    /** @return 代表指定 Account 的参与方 */
    @Contract(value = "_ -> new", pure = true)
    public static @NotNull Party account(long accountId) {
        return new Party(Account.RESOURCE_TYPE, positive(accountId, "Account 标识"));
    }

    /** @return 与指定资源类型和标识相同的参与方 */
    @Contract(value = "_ -> new", pure = true)
    public static @NotNull Party of(@NotNull Resource resource) {
        Resource checked = Objects.requireNonNull(resource, "参与方资源不能为空");
        return new Party(checked.type(), checked.id());
    }

    /**
     * 还原 {@link #key()} 生成的参与方键。
     *
     * @param key 资源键，格式见 {@link Resource.Ref#key()}
     * @throws IllegalArgumentException 键不含冒号或类型不合法时抛出
     */
    @Contract(value = "_ -> new", pure = true)
    public static @NotNull Party parse(@NotNull String key) {
        return of(Resource.Ref.parse(key));
    }

    @Override
    @Contract(pure = true)
    public @NotNull TreeCode type() {
        return type;
    }

    @Override
    @Contract(pure = true)
    public @NotNull String id() {
        return id;
    }

    /** @return 存储和比较使用的参与方键，即 {@link Resource.Ref#key()}，如 `IAM/PRINCIPAL:123` */
    @Contract(pure = true)
    public @NotNull String key() {
        return Resource.Ref.of(this).key();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Party party && type.equals(party.type) && id.equals(party.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, id);
    }

    @Override
    public @NotNull String toString() {
        return key();
    }

    private static @NotNull String positive(long value, @NotNull String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + "必须为正数");
        }
        return Long.toString(value);
    }
}
