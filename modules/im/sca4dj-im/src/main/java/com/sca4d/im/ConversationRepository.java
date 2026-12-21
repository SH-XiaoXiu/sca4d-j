package com.sca4d.im;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.message.MessageContent;
import com.sca4d.core.api.message.MessageContentCodec;
import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.resource.Resource;
import com.sca4d.im.mapper.ConversationMapper;
import com.sca4d.im.mapper.ConversationMemberMapper;
import com.sca4d.im.mapper.ConversationPartyMapper;
import com.sca4d.im.mapper.ConversationState;
import com.sca4d.im.mapper.MemberState;
import com.sca4d.im.mapper.MessageMapper;
import com.sca4d.im.mapper.MessageState;
import com.sca4d.im.mapper.PartyState;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 读写 IM 会话聚合：会话、参与方、成员和消息。隐藏 Mapper、行类型、内容 JSON 编码和已读位图的文本表示。
 *
 * <p>标注「调用方持有会话行锁」的方法要求同一事务内先调用过 {@link #lock(long)}，由锁保证消息序号和成员槽位不重复。
 */
public class ConversationRepository {

    private final @NotNull ConversationMapper conversations;

    private final @NotNull ConversationMemberMapper members;

    private final @NotNull ConversationPartyMapper parties;

    private final @NotNull MessageMapper messages;

    private final @NotNull ObjectMapper json;

    private final @NotNull IdGenerator ids;

    private final @NotNull MessageContentCodec contents = new MessageContentCodec();

    /**
     * 读取会话已经提交的连续归档水位。
     *
     * @param conversationId 会话标识
     * @return 已归档的最大连续消息序号；没有归档记录时为 0
     */
    long archivedThrough(long conversationId) {
        return messages.selectArchivedThrough(conversationId);
    }

    /**
     * 检查归档去重表中是否已经保存客户端消息号。
     *
     * @param conversationId 会话标识
     * @param memberId 发送成员标识
     * @param clientMessageId 客户端消息号
     * @return 已归档过返回 true，否则返回 false
     */
    boolean archived(long conversationId, long memberId, @NotNull String clientMessageId) {
        return messages.existsByArchivedClientId(conversationId, memberId, clientMessageId);
    }

    /**
     * @param conversations 会话 Mapper
     * @param parties 参与方 Mapper
     * @param members 成员 Mapper
     * @param messages 消息 Mapper
     * @param ids 为参与方和成员记录生成标识
     * @param json 读写消息内容 JSON 的映射器
     */
    public ConversationRepository(
            @NotNull ConversationMapper conversations,
            @NotNull ConversationPartyMapper parties,
            @NotNull ConversationMemberMapper members,
            @NotNull MessageMapper messages,
            @NotNull IdGenerator ids,
            @NotNull ObjectMapper json) {
        this.conversations = Objects.requireNonNull(conversations, "ConversationMapper 不能为空");
        this.parties = Objects.requireNonNull(parties, "ConversationPartyMapper 不能为空");
        this.members = Objects.requireNonNull(members, "ConversationMemberMapper 不能为空");
        this.messages = Objects.requireNonNull(messages, "MessageMapper 不能为空");
        this.ids = Objects.requireNonNull(ids, "IdGenerator 不能为空");
        this.json = Objects.requireNonNull(json, "ObjectMapper 不能为空");
    }

    /** @return 指定参与方键的会话标识；没有时为空 */
    @CheckReturnValue
    public @NotNull Optional<Long> findIdByPartyKey(@NotNull String partyKey) {
        return Optional.ofNullable(conversations.selectIdByPartyKey(partyKey));
    }

    /**
     * 新建会话并登记参与方。参与方键已被其他会话占用时什么也不写。
     *
     * @param id 新会话标识
     * @param kind 会话种类
     * @param partyKey 参与方键；为空表示不按参与方去重
     * @param subject 关联的业务对象；可为空
     * @param members 创始参与方
     * @param createdAt 创建时间
     * @return 是否新建；参与方键冲突时为 false
     */
    public boolean create(
            long id,
            @NotNull TreeCode kind,
            @Nullable String partyKey,
            @Nullable Resource subject,
            @NotNull List<@NotNull Party> members,
            @NotNull Instant createdAt) {
        boolean created = conversations.insert(
                id,
                kind.format(NameFormat.COLON),
                partyKey,
                subject == null ? null : subject.type().format(NameFormat.SLASH),
                subject == null ? null : subject.id(),
                createdAt) == 1;
        if (!created) {
            return false;
        }
        for (Party party : members) {
            parties.insert(
                    ids.nextId().longValue(),
                    id,
                    party.type().format(NameFormat.SLASH),
                    party.id(),
                    party.key(),
                    id,
                    createdAt);
        }
        return true;
    }

    /**
     * 对会话加行锁并读取完整会话。同一事务内消息追加、成员登记都要求先调用它。
     *
     * @return 会话；不存在时为空
     */
    @CheckReturnValue
    public @NotNull Optional<Conversation> lock(long id) {
        ConversationState state = conversations.selectForUpdate(id);
        return state == null ? Optional.empty() : Optional.of(assemble(List.of(state)).getFirst());
    }

    /** @return 不加锁读取的会话；不存在时为空 */
    @CheckReturnValue
    public @NotNull Optional<Conversation> find(long id) {
        List<Conversation> found = assemble(conversations.selectByIds(List.of(id)));
        return found.isEmpty() ? Optional.empty() : Optional.of(found.getFirst());
    }

    /**
     * 读取参与方未隐藏的会话，按最近活动倒序。
     *
     * @param party 参与方
     * @param beforeActivityId 上一页最后一个会话的 {@link Conversation#activityId()}；为空从最新开始
     * @param limit 本页条数
     * @return 会话页，没有时为空列表
     */
    @CheckReturnValue
    public @NotNull @Unmodifiable List<@NotNull Conversation> pageFor(
            @NotNull Party party,
            @Nullable Long beforeActivityId,
            int limit) {
        List<Long> page = parties.selectConversationPage(party.key(), beforeActivityId, limit);
        if (page.isEmpty()) {
            return List.of();
        }
        Map<Long, Conversation> byId = assemble(conversations.selectByIds(page)).stream()
                .collect(Collectors.toMap(Conversation::id, Function.identity()));
        return page.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    /**
     * 汇总指定参与方未隐藏且未退出的会话水位差，负值按 0 计算。
     *
     * @param party 读取范围的参与方
     * @return 数据库同一快照内的未读消息总数；没有会话时为 0
     */
    @CheckReturnValue
    public long sumUnreadFor(@NotNull Party party) {
        return parties.selectUnreadSum(party.key());
    }

    /** 修改会话当前关联的业务对象；为空表示取消关联。 */
    public void changeSubject(long id, @Nullable Resource subject) {
        conversations.updateSubject(
                id,
                subject == null ? null : subject.type().format(NameFormat.SLASH),
                subject == null ? null : subject.id());
    }

    /** @return 参与方是否在会话中并被标记为隐藏 */
    public boolean hide(long id, @NotNull Party party, @NotNull Instant hiddenAt) {
        return parties.updateHidden(id, party.key(), hiddenAt) == 1;
    }

    /** 让参与方重新在列表中看到会话。 */
    public void show(long id, @NotNull Party party) {
        parties.updateHidden(id, party.key(), null);
    }

    /**
     * 在会话中登记成员并分配下一个槽位。调用方持有会话行锁，并已确认成员尚未登记。
     *
     * @return 新登记的成员，已读水位为 0
     */
    public @NotNull ConversationMember addMember(
            long conversationId,
            @NotNull Member member,
            @NotNull Instant joinedAt) {
        int slot = conversations.allocateSlot(conversationId);
        long id = ids.nextId().longValue();
        members.insert(
                id,
                conversationId,
                member.party().key(),
                member.subjectId(),
                member.accountId(),
                member.principalId(),
                slot,
                joinedAt);
        return new ConversationMember(id, member, slot, 0, null);
    }

    /** @return 加行锁读取的成员；成员记录不存在时抛出 {@link IllegalStateException} */
    public @NotNull ConversationMember lockMember(long memberId) {
        MemberState state = members.selectForUpdate(memberId);
        if (state == null) {
            throw new IllegalStateException("会话成员不存在: " + memberId);
        }
        return member(state);
    }

    /**
     * 把成员的已读水位推进到 upToSeq：更新成员水位，把序号在旧水位与新水位之间的消息的该成员位置为 1，
     * 并让参与方水位不低于新水位。调用方已通过 {@link #lockMember(long)} 锁定成员并确认 upToSeq 大于旧水位。
     *
     * @return 本次新标记已读的消息数
     */
    public int advanceRead(
            long conversationId,
            @NotNull ConversationMember member,
            long upToSeq,
            @NotNull Instant readAt) {
        members.updateRead(member.id(), upToSeq, readAt);
        int marked = messages.setReadBit(conversationId, member.slot(), member.lastReadSeq(), upToSeq);
        parties.advanceRead(conversationId, member.member().party().key(), upToSeq);
        return marked;
    }

    /**
     * 追加一条消息：写入消息并只置发送成员自己的已读位，更新会话最大序号和最近消息，
     * 刷新各参与方的列表活动并让隐藏了会话的参与方重新看到它。调用方持有会话行锁。
     *
     * @param conversation 已加锁的会话
     * @param messageId 新消息标识
     * @param sender 已登记的发送成员
     * @param body 已校验的消息内容
     * @param clientMessageId 客户端消息号
     * @param sentAt 接收时间
     * @return 新消息，序号为会话原最大序号加 1
     */
    public @NotNull Message append(
            @NotNull Conversation conversation,
            long messageId,
            @NotNull ConversationMember sender,
            @NotNull List<@NotNull MessageContent> body,
            @NotNull String clientMessageId,
            @NotNull Instant sentAt) {
        long seq = conversation.lastSeq() + 1;
        messages.insert(
                messageId,
                conversation.id(),
                seq,
                sender.id(),
                encode(body),
                "0".repeat(sender.slot()) + "1",
                clientMessageId,
                sentAt);
        conversations.updateLastMessage(conversation.id(), seq, messageId, sentAt);
        parties.updateActivity(conversation.id(), messageId);
        return new Message(
                messageId,
                conversation.id(),
                seq,
                sender.member(),
                body,
                List.of(sender.member()),
                clientMessageId,
                sentAt);
    }

    /** @return 发送成员以该客户端消息号发送过的消息；没有时为空 */
    @CheckReturnValue
    public @NotNull Optional<Message> findByClientMessageId(
            @NotNull Conversation conversation,
            @NotNull ConversationMember sender,
            @NotNull String clientMessageId) {
        MessageState state = messages.selectByClientMessageId(conversation.id(), sender.id(), clientMessageId);
        return state == null ? Optional.empty() : Optional.of(message(state, conversation.members()));
    }

    /**
     * 按序号读取一页消息，结果总是按序号升序。
     *
     * @param conversation 会话，用其成员解出发送者和已读成员
     * @param afterSeq 只返回序号大于它的最早 limit 条；与 beforeSeq 互斥
     * @param beforeSeq 只返回序号小于它的最近 limit 条；与 afterSeq 互斥
     * @param limit 本页条数
     * @return 消息页，没有时为空列表
     */
    @CheckReturnValue
    public @NotNull @Unmodifiable List<@NotNull Message> messages(
            @NotNull Conversation conversation,
            @Nullable Long afterSeq,
            @Nullable Long beforeSeq,
            int limit) {
        return messages.selectPage(conversation.id(), afterSeq, beforeSeq, limit)
                .stream()
                .sorted(Comparator.comparingLong(MessageState::seq))
                .map(state -> message(state, conversation.members()))
                .toList();
    }

    /** 读取会话的参与方、成员和最近一条消息，组装成会话快照，顺序与输入一致。 */
    private @NotNull List<@NotNull Conversation> assemble(@NotNull List<@NotNull ConversationState> states) {
        if (states.isEmpty()) {
            return List.of();
        }
        List<Long> conversationIds = states.stream().map(ConversationState::id).toList();
        Map<Long, List<ConversationParty>> partiesById = new HashMap<>();
        for (PartyState state : parties.selectByConversationIds(conversationIds)) {
            partiesById.computeIfAbsent(state.conversationId(), ignored -> new ArrayList<>())
                    .add(
                            new ConversationParty(
                                    new Party(TreeCode.ofSlash(state.partyType()), state.partyId()),
                                    state.lastReadSeq(),
                                    state.joinedAt()));
        }
        Map<Long, List<ConversationMember>> membersById = new HashMap<>();
        for (MemberState state : members.selectByConversationIds(conversationIds)) {
            membersById.computeIfAbsent(state.conversationId(), ignored -> new ArrayList<>()).add(member(state));
        }
        Collection<Long> lastMessageIds = states.stream()
                .map(ConversationState::lastMessageId)
                .filter(Objects::nonNull)
                .toList();
        Map<Long, MessageState> lastMessages = lastMessageIds.isEmpty()
                ? Map.of()
                : messages.selectByIds(lastMessageIds)
                        .stream()
                        .collect(Collectors.toMap(MessageState::id, Function.identity()));
        List<Conversation> assembled = new ArrayList<>(states.size());
        for (ConversationState state : states) {
            List<ConversationMember> conversationMembers = membersById.getOrDefault(state.id(), List.of());
            String subjectType = state.subjectType();
            String subjectId = state.subjectId();
            Long lastMessageId = state.lastMessageId();
            MessageState last = lastMessageId == null ? null : lastMessages.get(lastMessageId);
            assembled.add(
                    new Conversation(
                            state.id(),
                            TreeCode.ofColon(state.kind()),
                            subjectType == null || subjectId == null
                                    ? null
                                    : new Resource.Ref(TreeCode.ofSlash(subjectType), subjectId),
                            state.lastSeq(),
                            last == null ? null : message(last, conversationMembers),
                            partiesById.getOrDefault(state.id(), List.of()),
                            conversationMembers,
                            state.createdAt(),
                            state.archivedUpToSeq()));
        }
        return assembled;
    }

    /** 把成员行还原为会话成员。 */
    private static @NotNull ConversationMember member(@NotNull MemberState state) {
        return new ConversationMember(
                state.id(),
                new Member(Party.parse(state.partyKey()), state.subjectId(), state.accountId(), state.principalId()),
                state.slot(),
                state.lastReadSeq(),
                state.readAt());
    }

    /** 解码消息内容，并按成员槽位把已读位图还原为已读成员。 */
    private @NotNull Message message(
            @NotNull MessageState state,
            @NotNull List<@NotNull ConversationMember> conversationMembers) {
        Map<Long, ConversationMember> byId = new HashMap<>();
        Map<Integer, ConversationMember> bySlot = new HashMap<>();
        for (ConversationMember member : conversationMembers) {
            byId.put(member.id(), member);
            bySlot.put(member.slot(), member);
        }
        ConversationMember sender = byId.get(state.memberId());
        if (sender == null) {
            throw new IllegalStateException("消息发送成员不存在: " + state.memberId());
        }
        List<Member> readers = new ArrayList<>();
        String bits = state.readBits();
        for (int slot = 0; slot < bits.length(); slot++) {
            ConversationMember reader = bits.charAt(slot) == '1' ? bySlot.get(slot) : null;
            if (reader != null) {
                readers.add(reader.member());
            }
        }
        return new Message(
                state.id(),
                state.conversationId(),
                state.seq(),
                sender.member(),
                decode(state.contents()),
                readers,
                state.clientMessageId(),
                state.sentAt());
    }

    /** 把消息内容编码为 JSON 数组文本。 */
    private @NotNull String encode(@NotNull List<@NotNull MessageContent> body) {
        ArrayNode array = json.createArrayNode();
        body.forEach(item -> array.add(contents.encode(item)));
        try {
            return json.writeValueAsString(array);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("消息内容无法编码", exception);
        }
    }

    /** 把 JSON 数组文本解码为消息内容。 */
    private @NotNull List<@NotNull MessageContent> decode(@NotNull String text) {
        try {
            JsonNode array = json.readTree(text);
            if (!array.isArray()) {
                throw new IllegalStateException("消息内容必须是 JSON 数组");
            }
            List<MessageContent> decoded = new ArrayList<>(array.size());
            array.forEach(item -> decoded.add(contents.decode(item)));
            return decoded;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("消息内容不是有效 JSON", exception);
        }
    }
}
