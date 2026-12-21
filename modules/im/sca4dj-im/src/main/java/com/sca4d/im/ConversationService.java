package com.sca4d.im;

import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.message.MessageContent;
import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.resource.Resource;
import com.sca4d.im.config.ImProperties;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 打开、读取、列出和隐藏会话。同一种类、同一组参与方只有一个会话：再次打开得到原会话，
 * 关联对象变化时更新关联对象并写入一条说明新关联对象的消息。
 */
public class ConversationService {

    private static final Logger LOG = LoggerFactory.getLogger(ConversationService.class);

    private final @NotNull MessageService messages;

    private final @NotNull ConversationRepository repository;

    private final @NotNull ImProperties properties;

    private final @NotNull Clock clock;

    private final @NotNull IdGenerator ids;

    /**
     * @param repository 会话聚合仓储
     * @param messages 写入关联对象消息
     * @param ids 生成会话标识
     * @param clock 提供创建和隐藏时间
     * @param properties 分页上限
     */
    public ConversationService(
            @NotNull ConversationRepository repository,
            @NotNull MessageService messages,
            @NotNull IdGenerator ids,
            @NotNull Clock clock,
            @NotNull ImProperties properties) {
        this.repository = Objects.requireNonNull(repository, "ConversationRepository 不能为空");
        this.messages = Objects.requireNonNull(messages, "MessageService 不能为空");
        this.ids = Objects.requireNonNull(ids, "IdGenerator 不能为空");
        this.clock = Objects.requireNonNull(clock, "Clock 不能为空");
        this.properties = Objects.requireNonNull(properties, "ImProperties 不能为空");
    }

    /**
     * 打开指定种类和参与方的会话：不存在时新建，存在时返回原会话，并让发起方重新在列表中看到它。
     * 新建会话、或传入的关联对象与当前不同时，把会话关联到传入对象，并以发起成员名义写入 subjectMessage。
     * 关联对象为空时保持会话原有关联对象。
     *
     * @param kind 会话种类，由具体应用声明
     * @param parties 至少两个、互不相同的参与方，顺序不影响结果
     * @param subject 本次打开时谈论的业务对象，如一条信息；可为空
     * @param opener 发起成员，必须代表 parties 中的一方
     * @param subjectMessage 关联对象变化时写入的消息内容，如一张卡片；为空则只更新关联对象
     * @return 打开后的会话
     * @throws BusinessException 参与方不合法时为 {@link ImErrorCode#PARTIES_INVALID}；
     *     subjectMessage 不合法时为 {@link ImErrorCode#MESSAGE_INVALID}
     */
    @Transactional
    public @NotNull Conversation open(
            @NotNull TreeCode kind,
            @NotNull List<@NotNull Party> parties,
            @Nullable Resource subject,
            @NotNull Member opener,
            @Nullable List<@NotNull MessageContent> subjectMessage) {
        // 校验参与方和关联对象消息；参与方键由种类和排序后的参与方组成，与传入顺序无关。
        List<Party> members = List.copyOf(parties);
        if (members.size() < 2
                || new HashSet<>(members).size() != members.size()
                || !members.contains(opener.party())) {
            throw new BusinessException(ImErrorCode.PARTIES_INVALID);
        }
        List<MessageContent> message = subjectMessage == null ? null : messages.checkedBody(subjectMessage);
        String partyKey = kind.format(NameFormat.COLON) + "|"
                + members.stream().map(Party::key).sorted().collect(Collectors.joining("|"));

        // 找到或新建会话。并发新建时唯一索引只让一个成功，另一个随后读到已提交的会话。
        Optional<Long> existing = repository.findIdByPartyKey(partyKey);
        boolean created = false;
        long id;
        if (existing.isPresent()) {
            id = existing.get();
        } else {
            long newId = ids.nextId().longValue();
            created = repository.create(newId, kind, partyKey, subject, members, clock.instant());
            id = created ? newId : repository.findIdByPartyKey(partyKey).orElseThrow();
        }
        Conversation conversation = repository.lock(id).orElseThrow();

        // 发起方主动打开时总能在列表中看到会话。
        repository.show(id, opener.party());

        // 关联对象变化时更新关联对象，并用一条消息告诉各方现在谈的是什么。
        boolean subjectChanged = subject != null && !sameResource(subject, conversation.subject());
        if (created || subjectChanged) {
            if (subjectChanged) {
                repository.changeSubject(id, subject);
            }
            if (message != null) {
                messages.append(conversation, opener, message, UUID.randomUUID().toString());
            }
        }
        if (created) {
            LOG.info(
                    "新建会话 | conversationId={} kind={} parties={} subject={}",
                    id,
                    kind.format(NameFormat.COLON),
                    members.size(),
                    subject == null ? null : key(subject));
        } else if (subjectChanged) {
            LOG.info("会话关联对象变化 | conversationId={} subject={}", id, key(subject));
        }
        return repository.find(id).orElseThrow();
    }

    /**
     * 读取参与方所在的会话。
     *
     * @return 会话，带参与方水位、成员和最近一条消息
     * @throws BusinessException 会话不存在或参与方不在会话中时为 {@link ImErrorCode#CONVERSATION_NOT_FOUND}
     */
    @Transactional(readOnly = true)
    @CheckReturnValue
    public @NotNull Conversation getForParty(long conversationId, @NotNull Party reader) {
        return repository.find(conversationId)
                .filter(found -> found.party(reader).isPresent())
                .orElseThrow(() -> new BusinessException(ImErrorCode.CONVERSATION_NOT_FOUND));
    }

    /**
     * 读取会话，不检查调用者是否是参与方。只供具体应用自己完成授权的入口使用，例如判断调用者能否读取会话里的附件。
     *
     * @return 会话；不存在时为空
     */
    @Transactional(readOnly = true)
    @CheckReturnValue
    public @NotNull Optional<Conversation> find(long conversationId) {
        return repository.find(conversationId);
    }

    /**
     * 列出参与方没有隐藏的会话，按最近活动倒序。重复读取不会改变会话状态。
     *
     * @param party 参与方
     * @param beforeActivityId 上一页最后一个会话的 {@link Conversation#activityId()}；为空从最新开始
     * @param limit 1 到配置上限的条数
     * @return 会话页；没有时为空列表
     * @throws IllegalArgumentException 条数越界时抛出
     */
    @Transactional(readOnly = true)
    @CheckReturnValue
    public @NotNull @Unmodifiable List<@NotNull Conversation> listVisibleFor(
            @NotNull Party party,
            @Nullable Long beforeActivityId,
            int limit) {
        if (limit < 1 || limit > properties.getMaxPageSize()) {
            throw new IllegalArgumentException("会话分页条数不合法");
        }
        List<Conversation> page = repository.pageFor(party, beforeActivityId, limit);
        LOG.debug("读取会话列表 | party={} beforeActivityId={} count={}", party.key(), beforeActivityId, page.size());
        return page;
    }

    /**
     * 汇总参与方全部未隐藏、未退出会话的未读消息数。读取操作不改变已读水位。
     *
     * <p>每个会话按 {@link Conversation#unreadFor(Party)} 的参与方水位计算，结果不受列表分页影响。
     * 调用方负责确认当前身份能够代表传入的参与方。
     *
     * @param party 已由调用方授权的参与方
     * @return 未读消息总数；没有可见会话时为 0
     */
    @Transactional(readOnly = true)
    @CheckReturnValue
    public long unreadCountFor(@NotNull Party party) {
        long count = repository.sumUnreadFor(party);
        LOG.debug("汇总参与方未读消息 | party={} count={}", party.key(), count);
        return count;
    }

    /**
     * 让参与方不再在列表中看到会话。会话和消息都保留；会话有新消息或该参与方再次打开时重新出现。
     * 重复调用仍保持隐藏状态，但会更新隐藏时间。
     *
     * @throws BusinessException 会话不存在或参与方不在会话中时为 {@link ImErrorCode#CONVERSATION_NOT_FOUND}
     */
    @Transactional
    public void hideForParty(long conversationId, @NotNull Party party) {
        if (!repository.hide(conversationId, party, clock.instant())) {
            throw new BusinessException(ImErrorCode.CONVERSATION_NOT_FOUND);
        }
        LOG.info("参与方隐藏会话 | conversationId={} party={}", conversationId, party.key());
    }

    private static boolean sameResource(@NotNull Resource left, @Nullable Resource right) {
        return right != null && left.type().equals(right.type()) && left.id().equals(right.id());
    }

    private static @NotNull String key(@NotNull Resource resource) {
        return resource.type().format(NameFormat.SLASH) + ":" + resource.id();
    }
}
