package com.sca4d.im;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.message.BinaryContent;
import com.sca4d.core.api.message.MessageContent;
import com.sca4d.core.api.message.MessageContentCodec;
import com.sca4d.core.api.message.TextContent;
import com.sca4d.core.api.messaging.DispatchPolicy;
import com.sca4d.core.api.webrealtime.WebRealtimePublisher;
import com.sca4d.core.api.webrealtime.WebRealtimeTarget;
import com.sca4d.im.config.ImProperties;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 在会话中发送消息、按序号读取消息和推进成员已读水位，并在事务提交后把新消息和已读变化推送给各参与方。
 *
 * <p>消息服务要求装配 {@link WebRealtimePublisher}，新消息和已读变化都在事务提交后推送；客户端仍可按消息序号补拉历史变化。
 *
 * <p>调用前，具体应用已经确认调用者可以代表传入成员的参与方行动，例如企业接待成员可以代表企业回复。
 * 这里只确认该参与方在会话中。
 */
public class MessageService {

    private static final Logger LOG = LoggerFactory.getLogger(MessageService.class);

    private static final int MAX_CLIENT_MESSAGE_ID_LENGTH = 64;

    private final @NotNull ConversationRepository repository;

    private final @NotNull WebRealtimePublisher realtime;

    private final @NotNull ImProperties properties;

    private final @NotNull Clock clock;

    private final @NotNull IdGenerator ids;

    private final @NotNull MessageContentCodec contents = new MessageContentCodec();

    private final @Nullable MessageArchive archive;

    /**
     * 导出指定会话已经归档的消息。调用方负责完成授权，并在异常时丢弃已经写出的字节。
     * 未启用归档时只返回空消息数组，已有归档水位但缺少归档服务时返回不可读取错误。
     * 重复调用只读取已经提交的归档段，不会改变在线消息和归档水位。
     *
     * @param conversationId 会话标识
     * @param output 接收归档 JSON 的输出流，方法不会关闭它
     * @throws BusinessException 归档目录或对象校验失败时为 {@link ImErrorCode#ARCHIVE_UNREADABLE}
     * @throws UncheckedIOException 输出流写入失败且归档服务未装配时抛出
     */
    public void exportArchive(long conversationId, @NotNull OutputStream output) {
        Objects.requireNonNull(output, "归档输出流不能为空");
        if (archive != null) {
            archive.export(conversationId, output);
            return;
        }
        if (repository.archivedThrough(conversationId) > 0) {
            throw new BusinessException(ImErrorCode.ARCHIVE_UNREADABLE);
        }
        try {
            output.write(
                    ("{\"formatVersion\":1,\"conversationId\":" + conversationId + ",\"messages\":[]}")
                            .getBytes(StandardCharsets.UTF_8));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * @param repository 会话聚合仓储
     * @param realtime 提交后推送事件；为空时不推送
     * @param ids 生成消息标识
     * @param clock 提供接收和已读时间
     * @param properties 内容和分页上限
     * @param archive 可选的归档服务；未启用归档时为空
     * @throws NullPointerException 必需依赖为空时抛出
     */
    public MessageService(
            @NotNull ConversationRepository repository,
            @NotNull WebRealtimePublisher realtime,
            @NotNull IdGenerator ids,
            @NotNull Clock clock,
            @NotNull ImProperties properties,
            @Nullable MessageArchive archive) {
        this.repository = Objects.requireNonNull(repository, "ConversationRepository 不能为空");
        this.realtime = Objects.requireNonNull(realtime, "WebRealtimePublisher 不能为空");
        this.ids = Objects.requireNonNull(ids, "IdGenerator 不能为空");
        this.clock = Objects.requireNonNull(clock, "Clock 不能为空");
        this.properties = Objects.requireNonNull(properties, "ImProperties 不能为空");
        this.archive = archive;
    }

    /**
     * 以成员身份发送一条消息。同一成员在同一会话内用相同客户端消息号重复提交时，返回第一次保存的消息，
     * 不分配新序号也不再推送。消息已经归档后再次使用相同客户端消息号会返回消息已归档冲突，
     * 不会创建新消息。发送成员读到这条消息为止的全部消息记为已读。
     *
     * @param conversationId 会话标识
     * @param sender 发送成员；其参与方必须在会话中
     * @param body 消息内容：文字使用内联文本，图片和文件使用外部内容引用，不接受内联二进制
     * @param clientMessageId 发送端生成的消息号，1 到 64 个字符
     * @return 保存的消息
     * @throws BusinessException 会话不存在或参与方不在会话中时为 {@link ImErrorCode#CONVERSATION_NOT_FOUND}；
     *     内容或客户端消息号不合法时为 {@link ImErrorCode#MESSAGE_INVALID}
     */
    @Transactional
    public @NotNull Message send(
            long conversationId,
            @NotNull Member sender,
            @NotNull List<@NotNull MessageContent> body,
            @NotNull String clientMessageId) {
        // 校验消息内容和客户端消息号，非法内容不进入会话锁。
        List<MessageContent> checked = checkedBody(body);
        String clientId = checkedClientMessageId(clientMessageId);

        // 锁定会话，确认发送者代表的参与方仍在会话中；锁保证消息序号与成员槽位不重复。
        Conversation conversation = repository.lock(conversationId)
                .filter(found -> found.party(sender.party()).isPresent())
                .orElseThrow(() -> new BusinessException(ImErrorCode.CONVERSATION_NOT_FOUND));
        return append(conversation, sender, checked, clientId);
    }

    /**
     * 读取一页在线消息，结果按序号升序。afterSeq 用于断线后补拉，beforeSeq 用于向前翻历史，都为空时返回最新一页。
     * 重复调用只读取数据，不改变已读水位或消息状态。
     *
     * @param conversationId 会话标识
     * @param reader 读取消息的参与方
     * @param afterSeq 只返回序号大于它的消息；与 beforeSeq 不能同时提供
     * @param beforeSeq 只返回序号小于它的消息
     * @param limit 1 到配置上限的条数
     * @return 消息页，每条带已读成员；没有消息时为空列表
     * @throws BusinessException 会话不存在或参与方不在会话中时为 {@link ImErrorCode#CONVERSATION_NOT_FOUND}
     * @throws IllegalArgumentException 同时提供两个游标或条数越界时抛出
     */
    @Transactional(readOnly = true)
    @CheckReturnValue
    public @NotNull @Unmodifiable List<@NotNull Message> listForConversation(
            long conversationId,
            @NotNull Party reader,
            @Nullable Long afterSeq,
            @Nullable Long beforeSeq,
            int limit) {
        if ((afterSeq != null && beforeSeq != null) || limit < 1 || limit > properties.getMaxPageSize()) {
            throw new IllegalArgumentException("消息分页参数不合法");
        }
        Conversation conversation = repository.find(conversationId)
                .filter(found -> found.party(reader).isPresent())
                .orElseThrow(() -> new BusinessException(ImErrorCode.CONVERSATION_NOT_FOUND));
        List<Message> page = repository.messages(conversation, afterSeq, beforeSeq, limit);
        LOG.debug(
                "读取会话消息 | conversationId={} afterSeq={} beforeSeq={} count={}",
                conversationId,
                afterSeq,
                beforeSeq,
                page.size());
        return page;
    }

    /**
     * 把成员的已读水位推进到 upToSeq。超过会话最大序号的部分按最大序号处理；不高于当前水位时不做任何修改。
     * 成员第一次阅读时在会话中登记并分配已读位图槽位。水位推进后，事务提交时向各参与方推送已读事件。
     *
     * @param conversationId 会话标识
     * @param reader 阅读成员；其参与方必须在会话中
     * @param upToSeq 已读到的消息序号
     * @throws BusinessException 会话不存在或参与方不在会话中时为 {@link ImErrorCode#CONVERSATION_NOT_FOUND}
     */
    @Transactional
    public void markRead(long conversationId, @NotNull Member reader, long upToSeq) {
        // 确认阅读者代表的参与方在会话中，并把水位限制在已有消息内。
        Conversation conversation = repository.find(conversationId)
                .filter(found -> found.party(reader.party()).isPresent())
                .orElseThrow(() -> new BusinessException(ImErrorCode.CONVERSATION_NOT_FOUND));
        long target = Math.min(upToSeq, conversation.lastSeq());
        if (target <= 0) {
            return;
        }

        // 找到阅读成员；第一次阅读时锁定会话登记成员，并发登记由会话行锁串行化。
        ConversationMember member = conversation.members()
                .stream()
                .filter(item -> item.member().sameAs(reader))
                .findFirst()
                .orElseGet(
                        () -> memberOf(
                                repository.lock(conversationId)
                                        .orElseThrow(() -> new BusinessException(ImErrorCode.CONVERSATION_NOT_FOUND)),
                                reader));

        read(conversation, member, target, clock.instant(), true);
    }

    /**
     * 在已加锁的会话中以成员身份追加消息，供发送和打开会话时写入关联对象消息共用。
     * 客户端消息号已用过时返回原消息；否则保存消息、把发送成员的已读水位推进到新消息，并登记提交后推送。
     */
    @NotNull
    Message append(
            @NotNull Conversation conversation,
            @NotNull Member sender,
            @NotNull List<@NotNull MessageContent> body,
            @NotNull String clientMessageId) {
        // 登记发送成员；同一客户端消息号已经保存过时直接返回，不分配新序号。
        ConversationMember member = memberOf(conversation, sender);
        Message existing = repository.findByClientMessageId(conversation, member, clientMessageId).orElse(null);
        if (existing != null) {
            LOG.debug(
                    "会话消息重复提交 | conversationId={} messageId={} seq={}",
                    conversation.id(),
                    existing.id(),
                    existing.seq());
            return existing;
        }

        // 会话锁等待期间首段可能已经提交，查重必须同时检查在线表和归档去重表。
        if (repository.archived(conversation.id(), member.id(), clientMessageId)) {
            throw new BusinessException(ImErrorCode.MESSAGE_ARCHIVED);
        }

        // 保存消息，发送成员读到自己这条消息为止的全部消息；新消息事件已经表达这一点，不再单独推送已读事件。
        Instant now = clock.instant();
        Message message = repository.append(conversation, ids.nextId().longValue(), member, body, clientMessageId, now);
        read(conversation, member, message.seq(), now, false);

        // 事务提交后通知每个参与方的在线客户端。
        ObjectNode payload = JsonNodeFactory.instance.objectNode();
        payload.put("conversationId", conversation.id());
        payload.set("message", encode(message));
        announce(conversation, new Event<>(ImEvents.MESSAGE_SENT, Long.toString(message.id()), now, payload));
        LOG.info(
                "保存会话消息 | conversationId={} messageId={} seq={} sender={} contents={}",
                conversation.id(),
                message.id(),
                message.seq(),
                sender.party().key(),
                body.size());
        return message;
    }

    /** 校验消息内容，供打开会话时写入的关联对象消息使用同一规则。 */
    @NotNull
    @Unmodifiable
    List<@NotNull MessageContent> checkedBody(@NotNull List<? extends @NotNull MessageContent> body) {
        List<MessageContent> checked = List.copyOf(Objects.requireNonNull(body, "消息内容不能为空"));
        if (checked.isEmpty() || checked.size() > properties.getMaxContents()) {
            throw new BusinessException(ImErrorCode.MESSAGE_INVALID);
        }
        for (MessageContent content : checked) {
            // 内联二进制只适合进程内同步处理，消息中的图片和文件必须先上传，再以外部内容引用发送。
            if (content.body() instanceof BinaryContent) {
                throw new BusinessException(ImErrorCode.MESSAGE_INVALID);
            }
            if (content.body() instanceof TextContent text
                    && (text.value().isBlank() || text.value().length() > properties.getMaxTextLength())) {
                throw new BusinessException(ImErrorCode.MESSAGE_INVALID);
            }
        }
        return checked;
    }

    /** 返回已登记的成员；第一次发言或阅读时登记并分配槽位。调用方持有会话行锁。 */
    private @NotNull ConversationMember memberOf(@NotNull Conversation locked, @NotNull Member member) {
        return locked.members()
                .stream()
                .filter(item -> item.member().sameAs(member))
                .findFirst()
                .orElseGet(() -> {
                    ConversationMember added = repository.addMember(locked.id(), member, clock.instant());
                    LOG.debug(
                            "登记会话成员 | conversationId={} party={} subjectId={} slot={}",
                            locked.id(),
                            member.party().key(),
                            member.subjectId(),
                            added.slot());
                    return added;
                });
    }

    /**
     * 锁定成员行后推进已读水位；目标不高于当前水位时什么也不做。
     *
     * @param announce 是否在提交后向各参与方推送已读事件
     */
    private void read(
            @NotNull Conversation conversation,
            @NotNull ConversationMember member,
            long upToSeq,
            @NotNull Instant readAt,
            boolean announce) {
        ConversationMember locked = repository.lockMember(member.id());
        if (upToSeq <= locked.lastReadSeq()) {
            return;
        }
        int marked = repository.advanceRead(conversation.id(), locked, upToSeq, readAt);
        LOG.debug(
                "推进会话已读水位 | conversationId={} memberId={} from={} to={} marked={}",
                conversation.id(),
                locked.id(),
                locked.lastReadSeq(),
                upToSeq,
                marked);
        if (!announce) {
            return;
        }
        ObjectNode payload = JsonNodeFactory.instance.objectNode();
        payload.put("conversationId", conversation.id());
        payload.set("member", encode(locked.member()));
        payload.put("lastReadSeq", upToSeq);
        announce(
                conversation,
                new Event<>(
                        ImEvents.CONVERSATION_READ,
                        conversation.id() + ":" + locked.id() + ":" + upToSeq,
                        readAt,
                        payload));
    }

    /** 在事务提交后把事件推送给会话每个参与方的在线客户端；没有装配 {@link WebRealtimePublisher} 时不推送。 */
    private void announce(@NotNull Conversation conversation, @NotNull Event<ObjectNode> event) {
        if (realtime == null) {
            return;
        }
        for (ConversationParty party : conversation.parties()) {
            realtime.publish(WebRealtimeTarget.resource(party.party()), event, DispatchPolicy.afterCommit());
        }
    }

    /** 校验客户端消息号长度。 */
    private static @NotNull String checkedClientMessageId(@NotNull String value) {
        String checked = Objects.requireNonNull(value, "客户端消息号不能为空").strip();
        if (checked.isEmpty() || checked.length() > MAX_CLIENT_MESSAGE_ID_LENGTH) {
            throw new BusinessException(ImErrorCode.MESSAGE_INVALID);
        }
        return checked;
    }

    /** 编码事件载荷中的消息。 */
    private @NotNull ObjectNode encode(@NotNull Message message) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("id", message.id());
        node.put("seq", message.seq());
        node.set("sender", encode(message.sender()));
        ArrayNode body = node.putArray("contents");
        message.contents().forEach(item -> body.add(contents.encode(item)));
        node.put("clientMessageId", message.clientMessageId());
        node.put("sentAt", message.sentAt().toString());
        return node;
    }

    /** 编码事件载荷中的成员。 */
    private static @NotNull ObjectNode encode(@NotNull Member member) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("party", member.party().key());
        node.put("subjectId", member.subjectId());
        if (member.principalId() == null) {
            node.putNull("principalId");
        } else {
            node.put("principalId", member.principalId());
        }
        return node;
    }
}
