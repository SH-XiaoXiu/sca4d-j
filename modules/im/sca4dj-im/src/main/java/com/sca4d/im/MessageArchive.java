package com.sca4d.im;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.storage.FileStorage;
import com.sca4d.core.api.storage.StorageObject;
import com.sca4d.im.config.ImProperties;
import com.sca4d.im.mapper.ArchiveMapper;
import com.sca4d.im.mapper.ArchiveSegment;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 将连续消息段写入私有存储，并按已提交水位导出历史消息。
 *
 * <p>归档先在短事务中用 {@code FOR UPDATE SKIP LOCKED} 领取一个会话的连续消息段，再在事务外完成文件生成、上传和读回校验，
 * 最后用另一笔短事务同时提交对象状态、归档水位、客户端消息号去重记录和在线消息删除。任一校验失败都会回滚最后一笔事务，
 * 保留待处理段供下一轮清理或重试。多个实例可以同时处理不同会话，同一会话由待处理段和连续水位保证串行推进。
 */
@ApiStatus.Internal
public class MessageArchive {
    private static final Logger LOG = LoggerFactory.getLogger(MessageArchive.class);

    private final ArchiveMapper mapper;

    private final ObjectMapper json;

    private final ImProperties.Archive settings;

    private final Clock clock;

    private final FileStorage storage;

    private final TransactionTemplate snapshot;

    private final TransactionTemplate transactions;

    /**
     * 创建消息归档服务。
     *
     * @param mapper 读取消息段、写入归档目录和提交水位的 Mapper
     * @param storage 归档对象使用的私有文件存储
     * @param clock 生成归档时间和统一截止时间的时钟
     * @param json 生成和校验归档 JSON 的映射器
     * @param properties IM 归档配置；启用时必须包含正保留期和私有容器
     * @param manager 主数据库事务管理器
     * @throws IllegalArgumentException 归档配置无效，或配置容器不是存储默认容器时抛出
     */
    public MessageArchive(
            @NotNull ArchiveMapper mapper,
            @NotNull FileStorage storage,
            @NotNull Clock clock,
            @NotNull ObjectMapper json,
            @NotNull ImProperties properties,
            @NotNull PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.storage = storage;
        this.clock = clock;
        this.json = json;
        this.settings = properties.getArchive();
        settings.validate();
        if (settings.isEnabled() && !storage.defaultContainer().equals(settings.getContainer())) {
            throw new IllegalArgumentException("sca4dj.im.archive.container 须与私有存储容器一致");
        }
        this.transactions = new TransactionTemplate(manager);
        this.snapshot = new TransactionTemplate(manager);
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    /**
     * 执行一次归档扫描。
     *
     * <p>一次扫描使用同一个消息截止时间，重复调用只会从已提交水位继续领取，不会重复删除或重复上传已提交段。
     * 上传、读回和校验失败时抛出异常，在线消息和归档水位保持在失败前状态，待处理对象由后续扫描清理。
     */
    public void runOnce() {
        if (!settings.isEnabled()) {
            return;
        }
        Instant now = clock.instant();
        for (ArchiveSegment pending : pending(now.minus(Duration.ofHours(1)))) {
            discard(pending);
        }
        transactions.executeWithoutResult(status -> mapper.deleteDedupBefore(now.minus(settings.getDedupRetention())));
        Instant cutoff = now.minus(Objects.requireNonNull(settings.getRetention()));
        while (true) {
            List<ArchiveSegment> claimed = claimSegments(cutoff);
            if (claimed.isEmpty()) {
                return;
            }
            for (ArchiveSegment segment : claimed) {
                archive(segment);
            }
        }
    }

    /**
     * 在一笔短事务中锁定可归档会话并登记待写入段。
     *
     * <p>数据库只返回当前没有待处理段且满足保留规则的会话。行锁使用 {@code SKIP LOCKED}，已被其他实例领取的会话会被跳过，
     * 当前事务提交后才允许外部存储操作。返回的段已经持久化为 {@code WRITING} 状态，调用方必须完成上传或留下可清理状态。
     *
     * @param cutoff 本轮允许归档的发送时间上界
     * @return 已领取的归档段，当前没有可领取段时为空列表
     */
    private @NotNull List<ArchiveSegment> claimSegments(@NotNull Instant cutoff) {
        return Objects.requireNonNull(
                transactions.execute(
                        status -> {
                            List<ArchiveSegment> claimed = new java.util.ArrayList<>();
                            for (long id : mapper.selectCandidates(settings.getKeepRecentMessages(), cutoff)) {
                                long latest = mapper.selectLastSeqForUpdate(id);
                                long first = mapper.selectWatermark(id) + 1;
                                long limit = Math.min(
                                        latest - settings.getKeepRecentMessages(),
                                        first + settings.getBatchMessages() - 1);
                                if (limit < first) {
                                    continue;
                                }
                                Long last = mapper.selectEnd(id, first, limit, cutoff);
                                if (last == null || last < first) {
                                    continue;
                                }
                                ArchiveSegment pending = new ArchiveSegment(
                                        id,
                                        first,
                                        last,
                                        Math.toIntExact(last - first + 1),
                                        0,
                                        "",
                                        1,
                                        clock.instant(),
                                        cutoff,
                                        storage.backendId(),
                                        Objects.requireNonNull(settings.getContainer()),
                                        "im/archive/" + id + "/" + UUID.randomUUID() + ".json");
                                if (mapper.insertSegment(pending) == 1) {
                                    claimed.add(pending);
                                }
                            }
                            return claimed;
                        }));
    }

    /**
     * 在事务外生成、上传并校验归档对象，成功后再提交归档水位。
     *
     * <p>对象存储失败不会回滚领取事务，因为领取事务已经提交。最终提交失败时保留对象和 {@code WRITING} 目录，
     * 由超时清理删除对象后重新领取。成功时在线消息删除和归档水位更新在同一笔短事务中完成。
     */
    private void archive(@NotNull ArchiveSegment segment) {
        // 存储要求先给出长度，临时文件只保存一段。上传和读回校验在事务之外。
        try {
            Path file = Files.createTempFile("im-segment-", ".json");
            try {
                // 参与方、成员与各页已读位图来自同一快照，结束快照后才访问对象存储。
                String digest = Objects.requireNonNull(snapshot.execute(status -> {
                    try {
                        return write(segment, file);
                    } catch (IOException failure) {
                        throw new UncheckedIOException(failure);
                    }
                }));
                long size = Files.size(file);
                try (InputStream input = Files.newInputStream(file)) {
                    storage.write(object(segment), "application/json", size, input);
                }
                read(segment, digest, size, null);
                commit(segment, size, digest);
            } finally {
                Files.deleteIfExists(file);
            }
            LOG.info(
                    "IM 消息归档完成 | conversationId={} firstSeq={} lastSeq={} messageCount={}",
                    segment.conversationId(),
                    segment.firstSeq(),
                    segment.lastSeq(),
                    segment.messageCount());
        } catch (IOException failure) {
            throw new UncheckedIOException("写入消息归档失败", failure);
        }
    }

    private @NotNull List<ArchiveSegment> pending(@NotNull Instant before) {
        return Objects.requireNonNull(transactions.execute(status -> mapper.selectPendingBefore(before)));
    }

    /**
     * 校验归档段仍紧接当前水位，并在同一事务中提交对象、目录、水位、去重记录和在线消息删除。
     * 任一影响行数或水位条件不符合预期时整体回滚并抛出不可读取错误。
     */
    private void commit(@NotNull ArchiveSegment segment, long size, @NotNull String digest) {
        transactions.executeWithoutResult(status -> {
            long id = segment.conversationId();
            long latest = mapper.selectLastSeqForUpdate(id);

            // 段归属、水位、去重和删除行数中任意一项变化，整个事务回滚。
            if (latest - settings.getKeepRecentMessages() < segment.lastSeq()
                    || mapper.selectWatermark(id) != segment.firstSeq() - 1
                    || mapper.updateSegment(segment, size, digest) != 1
                    || mapper.upsertWatermark(segment) != 1
                    || mapper.insertDedup(segment) != segment.messageCount()
                    || mapper.deleteMessages(segment) != segment.messageCount()) {
                throw new BusinessException(ImErrorCode.ARCHIVE_UNREADABLE);
            }
        });
    }

    /** 领取超时未完成段的清理权，在事务外幂等删除对象，再删除目录记录。 */
    private void discard(@NotNull ArchiveSegment pending) {
        Integer claimed = transactions.execute(status -> mapper.claimPending(pending));
        if (!Integer.valueOf(1).equals(claimed)) {
            return;
        }
        storage.delete(object(pending));
        transactions.executeWithoutResult(status -> mapper.deletePending(pending));
        LOG.info(
                "IM 未完成归档对象已清理 | conversationId={} firstSeq={} lastSeq={}",
                pending.conversationId(),
                pending.firstSeq(),
                pending.lastSeq());
    }

    /** 校验段记录的存储后端仍是当前归档服务使用的后端，并构造对象位置。 */
    private @NotNull StorageObject object(@NotNull ArchiveSegment segment) {
        if (!storage.backendId().equals(segment.backendId())) {
            throw new BusinessException(ImErrorCode.ARCHIVE_UNREADABLE);
        }
        return new StorageObject(segment.container(), segment.objectKey());
    }

    /** 在重复读快照中生成归档 JSON 临时文件并返回原始字节的 SHA-256 摘要。 */
    private @NotNull String write(@NotNull ArchiveSegment segment, @NotNull Path file) throws IOException {
        MessageDigest hash = sha256();
        try (OutputStream output = new DigestOutputStream(Files.newOutputStream(file), hash);
                JsonGenerator writer = json.getFactory().createGenerator(output)) {
            writer.writeStartObject();
            writer.writeNumberField("formatVersion", 1);
            writer.writeNumberField("conversationId", segment.conversationId());
            writer.writeNumberField("firstSeq", segment.firstSeq());
            writer.writeNumberField("lastSeq", segment.lastSeq());
            writer.writeStringField("archivedAt", segment.archivedAt().toString());
            writer.writeFieldName("participants");
            writer.writeRawValue(mapper.selectParticipants(segment.conversationId()));
            writer.writeArrayFieldStart("messages");
            for (long start = segment.firstSeq(); start <= segment.lastSeq(); start += 32) {
                for (String message : mapper
                        .selectMessages(segment.conversationId(), start, Math.min(start + 31, segment.lastSeq()))) {
                    writer.writeRawValue(message);
                }
            }
            writer.writeEndArray();
            writer.writeEndObject();
        }
        return HexFormat.of().formatHex(hash.digest());
    }

    /**
     * 固定当前归档水位并按连续段导出消息。
     *
     * <p>方法不关闭调用方输出流。目录不连续、对象缺失、对象大小或摘要不匹配时抛出
     * {@link BusinessException}，调用方必须丢弃已经写出的部分结果。
     */
    void export(long id, @NotNull OutputStream output) {
        long end = mapper.selectWatermark(id);
        try (JsonGenerator writer = json.getFactory().createGenerator(output)) {
            writer.disable(JsonGenerator.Feature.AUTO_CLOSE_TARGET);
            writer.disable(JsonGenerator.Feature.AUTO_CLOSE_JSON_CONTENT);
            writer.writeStartObject();
            writer.writeNumberField("formatVersion", 1);
            writer.writeNumberField("conversationId", id);
            writer.writeArrayFieldStart("messages");
            long count = 0;
            for (long first = 1; first <= end;) {
                first = segment(id, first, end).lastSeq() + 1;
                count++;
            }
            if (count != mapper.countSegmentsThrough(id, end)) {
                throw new IOException("归档段存在重叠");
            }
            for (long first = 1; first <= end;) {
                ArchiveSegment current = segment(id, first, end);
                read(current, current.sha256(), current.sizeBytes(), writer);
                first = current.lastSeq() + 1;
            }
            writer.writeEndArray();
            writer.writeEndObject();
        } catch (IOException | RuntimeException failure) {
            throw new BusinessException(ImErrorCode.ARCHIVE_UNREADABLE, failure);
        }
    }

    /** 查找并校验覆盖指定首序号的已提交段，发现缺段、重叠或范围错误时失败。 */
    private @NotNull ArchiveSegment segment(long id, long first, long end) throws IOException {
        ArchiveSegment segment = mapper.selectSegment(id, first);
        if (segment == null
                || segment.formatVersion() != 1
                || segment.lastSeq() > end
                || segment.lastSeq() < first
                || segment.messageCount() != segment.lastSeq() - first + 1) {
            throw new IOException("归档目录不连续");
        }
        return segment;
    }

    /** 读取并校验归档对象，传入 JSON writer 时同时把消息数组转写到导出流。 */
    private void read(
            @NotNull ArchiveSegment segment,
            @NotNull String digest,
            long size,
            @Nullable JsonGenerator writer) throws IOException {
        MessageDigest hash = sha256();
        try (DigestInputStream input = new DigestInputStream(storage.open(object(segment)), hash);
                JsonParser parser = json.getFactory().createParser(input)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new IOException("归档头缺失");
            }
            checkNumber(parser, "formatVersion", 1);
            checkNumber(parser, "conversationId", segment.conversationId());
            checkNumber(parser, "firstSeq", segment.firstSeq());
            checkNumber(parser, "lastSeq", segment.lastSeq());
            if (!"archivedAt".equals(parser.nextFieldName())
                    || parser.nextTextValue() == null
                    || !"participants".equals(parser.nextFieldName())
                    || parser.nextToken() != JsonToken.START_OBJECT) {
                throw new IOException("归档成员信息缺失");
            }
            parser.skipChildren();
            if (!"messages".equals(parser.nextFieldName()) || parser.nextToken() != JsonToken.START_ARRAY) {
                throw new IOException("归档消息列表缺失");
            }
            long next = segment.firstSeq();
            while (parser.nextToken() == JsonToken.START_OBJECT) {
                JsonNode message = json.readTree(parser);
                if (message.path("seq").asLong() != next++) {
                    throw new IOException("消息序号不连续");
                }
                if (writer != null) {
                    writer.writeTree(message);
                }
            }
            if (next != segment.lastSeq() + 1
                    || parser.currentToken() != JsonToken.END_ARRAY
                    || parser.nextToken() != JsonToken.END_OBJECT
                    || parser.nextToken() != null
                    || parser.currentLocation().getByteOffset() != size
                    || !HexFormat.of().formatHex(hash.digest()).equals(digest)) {
                throw new IOException("归档段的条数、长度或摘要不匹配");
            }
        }
    }

    private static void checkNumber(@NotNull JsonParser parser, @NotNull String name, long expected)
            throws IOException {
        if (!name.equals(parser.nextFieldName())
                || parser.nextToken() != JsonToken.VALUE_NUMBER_INT
                || parser.getLongValue() != expected) {
            throw new IOException("归档段标识或范围不匹配");
        }
    }

    private static @NotNull MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("运行环境缺少 SHA-256", failure);
        }
    }
}
