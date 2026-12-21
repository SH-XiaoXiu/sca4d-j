package com.sca4d.im;

import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.resource.Resource;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 一个会话：种类、当前关联的业务对象、参与方及其已读水位、已登记成员和最近一条消息。
 * 种类由具体应用声明，如一对一咨询、客服会话；关联对象说明会话当前在谈什么，如一条信息。
 */
@SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
public class Conversation {

    /**
     * 供 Java 注解参数使用的资源类型文本。
     */
    public static final @NotNull String RESOURCE_TYPE_VALUE = "IM/CONVERSATION";

    /**
     * 会话作为 Resource 被引用时使用的类型，标识为会话标识的十进制文本，如会话附件绑定的目标。
     */
    public static final @NotNull TreeCode RESOURCE_TYPE = TreeCode.ofSlash(RESOURCE_TYPE_VALUE);

    private final @NotNull Instant createdAt;

    private final @NotNull List<@NotNull ConversationMember> members;

    private final @NotNull List<@NotNull ConversationParty> parties;

    private final @Nullable Message lastMessage;

    private final @Nullable Resource subject;

    private final @NotNull TreeCode kind;

    private final long id;

    private final long lastSeq;

    private final long archivedUpToSeq;

    /**
     * 创建会话快照。
     *
     * @param id 会话标识
     * @param kind 会话种类
     * @param subject 当前关联的业务对象；没有关联对象为空
     * @param lastSeq 已分配的最大消息序号，没有消息为 0
     * @param lastMessage 最近一条消息；没有消息为空
     * @param parties 仍在会话中的参与方
     * @param members 已登记的成员
     * @param createdAt 创建时间
     */
    public Conversation(
            long id,
            @NotNull TreeCode kind,
            @Nullable Resource subject,
            long lastSeq,
            @Nullable Message lastMessage,
            @NotNull List<? extends @NotNull ConversationParty> parties,
            @NotNull List<? extends @NotNull ConversationMember> members,
            @NotNull Instant createdAt) {
        this(id, kind, subject, lastSeq, lastMessage, parties, members, createdAt, 0);
    }

    Conversation(
            long id,
            @NotNull TreeCode kind,
            @Nullable Resource subject,
            long lastSeq,
            @Nullable Message lastMessage,
            @NotNull List<? extends @NotNull ConversationParty> parties,
            @NotNull List<? extends @NotNull ConversationMember> members,
            @NotNull Instant createdAt,
            long archivedUpToSeq) {
        if (id <= 0 || lastSeq < 0) {
            throw new IllegalArgumentException("会话标识或序号不合法");
        }
        this.id = id;
        this.kind = Objects.requireNonNull(kind, "会话种类不能为空");
        this.subject = subject;
        this.lastSeq = lastSeq;
        this.lastMessage = lastMessage;
        this.parties = List.copyOf(parties);
        this.members = List.copyOf(members);
        this.createdAt = Objects.requireNonNull(createdAt, "创建时间不能为空");
        if (archivedUpToSeq < 0 || archivedUpToSeq > lastSeq) {
            throw new IllegalArgumentException("归档水位不合法");
        }
        this.archivedUpToSeq = archivedUpToSeq;
    }

    /** @return 会话标识 */
    @Contract(pure = true)
    public long id() {
        return id;
    }

    /** @return 会话种类 */
    @Contract(pure = true)
    public @NotNull TreeCode kind() {
        return kind;
    }

    /** @return 当前关联的业务对象；没有关联对象为空 */
    @Contract(pure = true)
    public @Nullable Resource subject() {
        return subject;
    }

    /** @return 已分配的最大消息序号，没有消息为 0 */
    @Contract(pure = true)
    public long lastSeq() {
        return lastSeq;
    }

    /** @return 已连续转入归档的最大消息序号，尚未归档时为 0 */
    @Contract(pure = true)
    public long archivedUpToSeq() {
        return archivedUpToSeq;
    }

    /** @return 最近一条消息；没有消息为空 */
    @Contract(pure = true)
    public @Nullable Message lastMessage() {
        return lastMessage;
    }

    /** @return 仍在会话中的参与方 */
    @Contract(pure = true)
    public @NotNull @Unmodifiable List<@NotNull ConversationParty> parties() {
        return parties;
    }

    /** @return 已登记的成员，按槽位顺序 */
    @Contract(pure = true)
    public @NotNull @Unmodifiable List<@NotNull ConversationMember> members() {
        return members;
    }

    /** @return 创建时间 */
    @Contract(pure = true)
    public @NotNull Instant createdAt() {
        return createdAt;
    }

    /**
     * @return 会话列表翻页使用的最近活动标识：最近一条消息的标识，没有消息时为会话标识；消息标识随时间递增，
     *     因此按它倒序就是按最近活动倒序
     */
    @Contract(pure = true)
    public long activityId() {
        return lastMessage == null ? id : lastMessage.id();
    }

    /** @return 指定参与方在会话中的状态；不是该会话的参与方时为空 */
    @Contract(pure = true)
    public @NotNull Optional<ConversationParty> party(@NotNull Party party) {
        return parties.stream().filter(item -> item.party().equals(party)).findFirst();
    }

    /**
     * 返回指定参与方的未读消息数：最大序号减去该参与方的已读水位。参与方自己发出的消息在发送时已经算作已读。
     *
     * @param party 会话中的参与方
     * @return 未读消息数；不是该会话的参与方时为 0
     */
    @Contract(pure = true)
    public long unreadFor(@NotNull Party party) {
        return party(party).map(item -> Math.max(0, lastSeq - item.lastReadSeq())).orElse(0L);
    }
}
