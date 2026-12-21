package com.sca4d.im;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.event.Event;
import com.sca4d.core.api.id.Id;
import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.message.MessageContent;
import com.sca4d.core.api.message.TextContent;
import com.sca4d.core.api.messaging.DispatchPolicy;
import com.sca4d.core.api.messaging.DispatchReceipt;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.resource.Resource;
import com.sca4d.core.api.storage.StorageTransferSigner;
import com.sca4d.core.api.webrealtime.WebRealtimePublisher;
import com.sca4d.core.api.webrealtime.WebRealtimeTarget;
import com.sca4d.core.spring.json.Sca4djMapper;
import com.sca4d.im.config.ImProperties;
import com.sca4d.im.mapper.ArchiveMapper;
import com.sca4d.im.mapper.ConversationMapper;
import com.sca4d.storage.local.LocalFileStorage;
import com.sca4d.storage.local.LocalStorageProperties;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** 使用 PostgreSQL 验证会话去重、消息序号与幂等、按成员槽位的已读位图、未读数和会话列表。 */
@Testcontainers
class ConversationIntegrationTest {

    private static final TreeCode DIRECT = TreeCode.ofSegment("DIRECT");

    private static final TreeCode ENTERPRISE = TreeCode.ofSegment("ENTERPRISE");

    private static final Party BUYER = Party.principal(101);

    private static final Party SELLER = new Party(ENTERPRISE, "45");

    private static final Member BUYER_SELF = new Member(BUYER, 11, 21L, 101L);

    private static final Member SELLER_ALICE = new Member(SELLER, 12, 22L, 201L);

    private static final Member SELLER_BOB = new Member(SELLER, 13, 23L, 202L);

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    private static final List<Published> PUBLISHED = new CopyOnWriteArrayList<>();

    private static AnnotationConfigApplicationContext context;

    private static JdbcTemplate jdbc;

    private static ConversationService conversations;

    private static MessageService messages;

    private static MessageArchive archive;

    private static LocalFileStorage storage;

    private static final ImProperties properties = new ImProperties();

    @TempDir
    static Path archiveRoot;

    /** 记录一次提交后推送的目标和事件。 */
    @SuppressWarnings("ClassCanBeRecord") // 项目统一使用普通 class，不使用 Java record。
    private static final class Published {

        private final Event<?> event;

        private final WebRealtimeTarget target;

        private Published(WebRealtimeTarget target, Event<?> event) {
            this.target = target;
            this.event = event;
        }
    }

    /** 装配 Mapper 和注解事务。 */
    @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @MapperScan(basePackageClasses = ConversationMapper.class)
    static class PersistenceConfiguration {
    }

    /** 在隔离数据库加载正式 schema 和 Mapper，并用记录推送的 Publisher 装配服务。 */
    @BeforeAll
    static void initialize() throws Exception {
        DriverManagerDataSource source = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword());
        ResourceDatabasePopulator schema = new ResourceDatabasePopulator(
                new ClassPathResource("META-INF/sca4dj/schema/dictionary-settings.sql"),
                new ClassPathResource("META-INF/sca4dj/schema/im.sql"));
        schema.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
        schema.execute(source);
        jdbc = new JdbcTemplate(source);

        Configuration mybatis = new Configuration();
        mybatis.setMapUnderscoreToCamelCase(true);
        mybatis.setArgNameBasedConstructorAutoMapping(true);
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(mybatis);
        factory.setMapperLocations(
                new PathMatchingResourcePatternResolver().getResources("classpath*:mapper/im/*.xml"));
        SqlSessionFactory sessions = factory.getObject();

        AtomicLong sequence = new AtomicLong(1000);
        IdGenerator ids = () -> Id.of(sequence.incrementAndGet());
        WebRealtimePublisher realtime = new WebRealtimePublisher() {
            @Override
            public @NotNull DispatchReceipt publish(
                    @NotNull WebRealtimeTarget target,
                    @NotNull Event<?> event,
                    @NotNull DispatchPolicy policy) {
                PUBLISHED.add(new Published(target, event));
                return new DispatchReceipt(Id.of(PUBLISHED.size()), DispatchReceipt.Status.AFTER_COMMIT_REGISTERED);
            }

            @Override
            public void revoke(@NotNull WebRealtimeTarget target) {
            }
        };
        LocalStorageProperties local = new LocalStorageProperties();
        local.setRoot(archiveRoot);
        storage = new LocalFileStorage(local, new StorageTransferSigner() {
            @Override
            public @NotNull URI uploadUrl(long id, @NotNull Instant expiresAt) {
                throw new AssertionError();
            }

            @Override
            public @NotNull URI accessUrl(long id, @NotNull Instant expiresAt) {
                throw new AssertionError();
            }
        });
        properties.getArchive().setEnabled(true);
        properties.getArchive().setContainer(storage.defaultContainer());
        properties.getArchive().setRetention(Duration.ofDays(7));
        properties.getArchive().setKeepRecentMessages(1);
        properties.getArchive().setBatchMessages(2);

        context = new AnnotationConfigApplicationContext();
        context.register(PersistenceConfiguration.class);
        context.registerBean(SqlSessionFactory.class, () -> sessions);
        context.registerBean(PlatformTransactionManager.class, () -> new DataSourceTransactionManager(source));
        context.registerBean(
                MessageArchive.class,
                () -> new MessageArchive(
                        context.getBean(ArchiveMapper.class),
                        storage,
                        Clock.systemUTC(),
                        new Sca4djMapper(),
                        properties,
                        context.getBean(PlatformTransactionManager.class)));
        context.registerBean(
                ConversationRepository.class,
                () -> new ConversationRepository(
                        context.getBean(com.sca4d.im.mapper.ConversationMapper.class),
                        context.getBean(com.sca4d.im.mapper.ConversationPartyMapper.class),
                        context.getBean(com.sca4d.im.mapper.ConversationMemberMapper.class),
                        context.getBean(com.sca4d.im.mapper.MessageMapper.class),
                        ids,
                        new Sca4djMapper()));
        context.registerBean(
                MessageService.class,
                () -> new MessageService(
                        context.getBean(ConversationRepository.class),
                        realtime,
                        ids,
                        Clock.systemUTC(),
                        properties,
                        context.getBean(MessageArchive.class)));
        context.registerBean(
                ConversationService.class,
                () -> new ConversationService(
                        context.getBean(ConversationRepository.class),
                        context.getBean(MessageService.class),
                        ids,
                        Clock.systemUTC(),
                        properties));
        context.refresh();
        archive = context.getBean(MessageArchive.class);
        conversations = context.getBean(ConversationService.class);
        messages = context.getBean(MessageService.class);
    }

    @AfterAll
    static void close() {
        if (context != null) {
            context.close();
        }
    }

    @BeforeEach
    void reset() {
        jdbc.execute(
                "TRUNCATE im_archive_dedup, im_archive_watermark, im_archive_segment, im_conversation, im_conversation_party, im_conversation_member, im_message");
        PUBLISHED.clear();
    }

    @Test
    @DisplayName("按连续水位分段归档并保留最近消息，重复客户端消息号进入归档去重表")
    void archivesMessages() throws Exception {
        long id = conversations.open(DIRECT, List.of(BUYER, SELLER), null, BUYER_SELF, null).id();
        for (int i = 1; i <= 6; i++) {
            messages.send(id, BUYER_SELF, body("消息" + i), "client-" + i);
        }
        archive.runOnce();
        assertThat(conversations.getForParty(id, SELLER).archivedUpToSeq()).isZero();

        jdbc.update("UPDATE im_message SET sent_at=now()-interval '8 days'");
        archive.runOnce();

        Conversation after = conversations.getForParty(id, SELLER);
        assertThat(after.archivedUpToSeq()).isEqualTo(5);
        assertThat(after.lastSeq()).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM im_message", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM im_archive_segment", Long.class)).isEqualTo(3);
        assertThatThrownBy(() -> messages.send(id, BUYER_SELF, body("重发"), "client-1"))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        failure -> assertThat(failure.errorCode()).isEqualTo(ImErrorCode.MESSAGE_ARCHIVED));
        assertThat(messages.send(id, SELLER_ALICE, body("回复"), "client-1").seq()).isEqualTo(7);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        messages.exportArchive(id, output);
        assertThat(new Sca4djMapper().readTree(output.toByteArray()).path("messages")).hasSize(5);
    }

    @Test
    @DisplayName("两个归档执行实例通过数据库跳过锁并串行推进同一会话水位")
    void concurrentArchive() throws Exception {
        long id = conversations.open(DIRECT, List.of(BUYER, SELLER), null, BUYER_SELF, null).id();
        messages.send(id, BUYER_SELF, body("长消息".repeat(1000)), "original");
        jdbc.update("""
                INSERT INTO im_message (id,conversation_id,seq,member_id,contents,read_bits,client_message_id,sent_at)
                SELECT 9000000+n,conversation_id,n,member_id,contents,read_bits,'m-'||n,now()-interval '9 days'
                FROM im_message CROSS JOIN generate_series(2,2001) n WHERE seq=1
                """);
        jdbc.update("UPDATE im_message SET sent_at=now()-interval '9 days' WHERE seq=1");
        jdbc.update("UPDATE im_conversation SET last_seq=2001,last_message_id=9002001");
        properties.getArchive().setBatchMessages(250);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            MessageArchive second = new MessageArchive(
                    context.getBean(ArchiveMapper.class),
                    storage,
                    Clock.systemUTC(),
                    new Sca4djMapper(),
                    properties,
                    context.getBean(PlatformTransactionManager.class));
            Future<?> first = pool.submit(archive::runOnce);
            Future<?> other = pool.submit(second::runOnce);
            first.get(60, TimeUnit.SECONDS);
            other.get(60, TimeUnit.SECONDS);
        } finally {
            properties.getArchive().setBatchMessages(2);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM im_archive_segment", Long.class)).isEqualTo(8);
        assertThat(conversations.getForParty(id, BUYER).archivedUpToSeq()).isEqualTo(2000);
        AtomicLong bytes = new AtomicLong();
        messages.exportArchive(id, new OutputStream() {
            @Override
            public void write(int value) {
                bytes.incrementAndGet();
            }

            @Override
            public void write(byte[] data, int offset, int length) {
                bytes.addAndGet(length);
            }
        });
        assertThat(bytes.get()).isGreaterThan(18_000_000L);
    }

    @Test
    @DisplayName("归档上传或最终删除失败时保留可恢复状态，清理后可以重试")
    void retriesArchive() throws Exception {
        long id = conversations.open(DIRECT, List.of(BUYER, SELLER), null, BUYER_SELF, null).id();
        messages.send(id, BUYER_SELF, body("第一条"), "m1");
        messages.send(id, BUYER_SELF, body("第二条"), "m2");
        jdbc.update("UPDATE im_message SET sent_at=now()-interval '9 days'");

        Path collision = archiveRoot.resolve("im/archive/" + id);
        Files.createDirectories(collision.getParent());
        Files.writeString(collision, "阻止建立目录");
        assertThatThrownBy(archive::runOnce).isInstanceOf(RuntimeException.class);
        Files.delete(collision);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM im_message", Long.class)).isEqualTo(2);

        jdbc.update("UPDATE im_archive_segment SET archived_at=now()-interval '2 hours'");
        jdbc.execute("CREATE RULE prevent_remove AS ON DELETE TO im_message DO INSTEAD NOTHING");
        try {
            assertThatThrownBy(archive::runOnce).isInstanceOf(BusinessException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM im_archive_dedup", Long.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM im_message", Long.class)).isEqualTo(2);
            assertThat(conversations.getForParty(id, BUYER).archivedUpToSeq()).isZero();
        } finally {
            jdbc.execute("DROP RULE prevent_remove ON im_message");
        }

        Path abandoned = archiveRoot.resolve(
                Objects.requireNonNull(jdbc.queryForObject("SELECT object_key FROM im_archive_segment", String.class)));
        assertThat(abandoned).exists();
        jdbc.update("UPDATE im_archive_segment SET archived_at=now()-interval '2 hours'");
        archive.runOnce();
        assertThat(abandoned).doesNotExist();
        assertThat(conversations.getForParty(id, BUYER).archivedUpToSeq()).isEqualTo(1);
        jdbc.update("UPDATE im_archive_dedup SET archived_at=now()-interval '31 days'");
        archive.runOnce();
        assertThat(messages.send(id, BUYER_SELF, body("重新发送"), "m1").seq()).isEqualTo(3);
    }

    @Test
    @DisplayName("同一种类和参与方只有一个会话，关联对象变化时写入一条关联对象消息")
    void opensOneConversationPerPartiesAndAnnouncesSubjectChanges() {
        Conversation first = conversations.open(
                DIRECT,
                List.of(BUYER, SELLER),
                info("100"),
                BUYER_SELF,
                card("100"));
        Conversation again = conversations.open(
                DIRECT,
                List.of(SELLER, BUYER),
                info("100"),
                BUYER_SELF,
                card("100"));
        Conversation switched = conversations.open(
                DIRECT,
                List.of(BUYER, SELLER),
                info("200"),
                BUYER_SELF,
                card("200"));

        assertThat(again.id()).isEqualTo(first.id());
        assertThat(switched.id()).isEqualTo(first.id());
        assertThat(first.lastSeq()).isEqualTo(1);
        assertThat(again.lastSeq()).isEqualTo(1);
        assertThat(switched.lastSeq()).isEqualTo(2);
        assertThat(Objects.requireNonNull(switched.subject()).id()).isEqualTo("200");
        assertThat(text(Objects.requireNonNull(switched.lastMessage()))).isEqualTo("card:200");
        assertThat(switched.unreadFor(BUYER)).isZero();
        assertThat(switched.unreadFor(SELLER)).isEqualTo(2);
    }

    @Test
    @DisplayName("消息序号连续递增，同一客户端消息号重复提交只保存并推送一次")
    void assignsSequentialSeqAndDeduplicatesClientMessageIds() {
        long id = conversations.open(DIRECT, List.of(BUYER, SELLER), null, BUYER_SELF, null).id();

        Message hello = messages.send(id, BUYER_SELF, body("你好"), "c-1");
        Message retried = messages.send(id, BUYER_SELF, body("你好"), "c-1");
        Message reply = messages.send(id, SELLER_ALICE, body("在的"), "c-1");

        assertThat(hello.seq()).isEqualTo(1);
        assertThat(retried.id()).isEqualTo(hello.id());
        assertThat(reply.seq()).isEqualTo(2);
        assertThat(PUBLISHED)
                .filteredOn(item -> item.event.type().equals(ImEvents.MESSAGE_SENT))
                .extracting(item -> item.target)
                .containsExactlyInAnyOrder(
                        WebRealtimeTarget.resource(BUYER),
                        WebRealtimeTarget.resource(SELLER),
                        WebRealtimeTarget.resource(BUYER),
                        WebRealtimeTarget.resource(SELLER));
    }

    @Test
    @DisplayName("已读位图按成员槽位记录每条消息的已读成员，参与方水位决定未读数")
    void recordsReadersPerMemberSlot() {
        long id = conversations.open(DIRECT, List.of(BUYER, SELLER), null, BUYER_SELF, null).id();
        messages.send(id, BUYER_SELF, body("一"), "c-1");
        messages.send(id, BUYER_SELF, body("二"), "c-2");
        messages.send(id, BUYER_SELF, body("三"), "c-3");

        messages.markRead(id, SELLER_ALICE, 2);
        messages.markRead(id, SELLER_BOB, 99);
        messages.markRead(id, SELLER_ALICE, 1);

        List<Message> page = messages.listForConversation(id, SELLER, null, null, 50);
        assertThat(page).extracting(Message::seq).containsExactly(1L, 2L, 3L);
        assertThat(page.get(0).readers()).extracting(Member::principalId).containsExactly(101L, 201L, 202L);
        assertThat(page.get(1).readers()).extracting(Member::principalId).containsExactly(101L, 201L, 202L);
        assertThat(page.get(2).readers()).extracting(Member::principalId).containsExactly(101L, 202L);
        Conversation conversation = conversations.getForParty(id, SELLER);
        assertThat(conversation.unreadFor(SELLER)).isZero();
        assertThat(conversation.members()).extracting(ConversationMember::slot).containsExactly(0, 1, 2);
        assertThat(PUBLISHED)
                .filteredOn(item -> item.event.type().equals(ImEvents.CONVERSATION_READ))
                .hasSize(4);
    }

    @Test
    @DisplayName("会话列表按最近活动倒序，隐藏后有新消息重新出现，非参与方读不到会话")
    void listsHidesAndProtectsConversations() {
        Party other = Party.principal(102);
        long older = conversations.open(DIRECT, List.of(BUYER, SELLER), null, BUYER_SELF, null).id();
        long newer = conversations.open(
                DIRECT,
                List.of(BUYER, other),
                null,
                BUYER_SELF,
                null).id();
        messages.send(older, BUYER_SELF, body("最新"), "c-1");

        assertThat(conversations.listVisibleFor(BUYER, null, 10)).extracting(Conversation::id)
                .containsExactly(older, newer);
        Conversation first = conversations.listVisibleFor(BUYER, null, 1).getFirst();
        assertThat(conversations.listVisibleFor(BUYER, first.activityId(), 10)).extracting(Conversation::id)
                .containsExactly(newer);

        conversations.hideForParty(older, BUYER);
        assertThat(conversations.listVisibleFor(BUYER, null, 10)).extracting(Conversation::id).containsExactly(newer);
        messages.send(older, SELLER_ALICE, body("回复"), "c-2");
        assertThat(conversations.listVisibleFor(BUYER, null, 10)).extracting(Conversation::id)
                .containsExactly(older, newer);

        assertThatThrownBy(() -> conversations.getForParty(older, other))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        error -> assertThat(error.errorCode()).isEqualTo(ImErrorCode.CONVERSATION_NOT_FOUND));
        assertThatThrownBy(() -> messages.send(older, new Member(other, 14, null, 102L), body("插话"), "c-3"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("未读汇总覆盖全部会话，隔离参与方并排除隐藏和退出，重复已读不回退")
    void sumsUnreadAcrossAllVisibleConversations() {
        assertThat(conversations.unreadCountFor(BUYER)).isZero();
        long first = conversations.open(DIRECT, List.of(BUYER, SELLER), null, BUYER_SELF, null).id();
        messages.send(first, SELLER_ALICE, body("一"), "sum-1");
        messages.send(first, SELLER_ALICE, body("二"), "sum-2");
        Party other = Party.principal(102);
        Member otherMember = new Member(other, 14, null, 102L);
        long second = conversations.open(DIRECT, List.of(BUYER, other), null, BUYER_SELF, null).id();
        messages.send(second, otherMember, body("三"), "sum-3");

        assertThat(conversations.listVisibleFor(BUYER, null, 1)).hasSize(1);
        assertThat(conversations.unreadCountFor(BUYER)).isEqualTo(3);
        assertThat(conversations.unreadCountFor(SELLER)).isZero();
        assertThat(conversations.unreadCountFor(Party.principal(999))).isZero();
        assertThat(conversations.unreadCountFor(BUYER)).isEqualTo(
                conversations.listVisibleFor(BUYER, null, 10)
                        .stream()
                        .mapToLong(item -> item.unreadFor(BUYER))
                        .sum());

        messages.markRead(first, BUYER_SELF, 1);
        messages.markRead(first, BUYER_SELF, 1);
        assertThat(conversations.unreadCountFor(BUYER)).isEqualTo(2);
        conversations.hideForParty(first, BUYER);
        assertThat(conversations.unreadCountFor(BUYER)).isEqualTo(1);
        messages.send(first, SELLER_BOB, body("四"), "sum-4");
        assertThat(conversations.unreadCountFor(BUYER)).isEqualTo(3);
        messages.markRead(first, BUYER_SELF, Long.MAX_VALUE);
        messages.markRead(first, BUYER_SELF, 1);
        assertThat(conversations.unreadCountFor(BUYER)).isEqualTo(1);

        // 退出目前由应用管理；按正式参与方状态验证汇总与列表都排除该行。
        jdbc.update(
                "UPDATE im_conversation_party SET left_at = CURRENT_TIMESTAMP WHERE conversation_id = ? AND party_key = ?",
                second,
                BUYER.key());
        assertThat(conversations.unreadCountFor(BUYER)).isZero();
        assertThat(conversations.listVisibleFor(BUYER, null, 10)).extracting(Conversation::id).containsExactly(first);
        jdbc.update(
                "UPDATE im_conversation_party SET last_read_seq = 100 WHERE conversation_id = ? AND party_key = ?",
                first,
                BUYER.key());
        assertThat(conversations.unreadCountFor(BUYER)).isZero();
    }

    @Test
    @DisplayName("并发消息写入未提交时汇总仍读已提交水位，提交后完整出现")
    void countsCommittedSnapshotDuringConcurrentSend() throws Exception {
        long id = conversations.open(DIRECT, List.of(BUYER, SELLER), null, BUYER_SELF, null).id();
        messages.send(id, SELLER_ALICE, body("已提交"), "committed");
        CountDownLatch written = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<?> writer = executor.submit(() -> transaction.executeWithoutResult(status -> {
                messages.send(id, SELLER_ALICE, body("待提交"), "pending");
                written.countDown();
                try {
                    if (!commit.await(10, TimeUnit.SECONDS)) {
                        throw new AssertionError("未收到提交信号");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(interrupted);
                }
            }));
            try {
                assertThat(written.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(conversations.unreadCountFor(BUYER)).isEqualTo(1);
            } finally {
                commit.countDown();
            }
            writer.get(10, TimeUnit.SECONDS);
        }
        assertThat(conversations.unreadCountFor(BUYER)).isEqualTo(2);
        messages.markRead(id, BUYER_SELF, 2);
        assertThat(conversations.unreadCountFor(BUYER)).isZero();
    }

    private static Resource info(String id) {
        return new Resource.Ref("INFO", id);
    }

    private static List<MessageContent> body(String text) {
        return List.of(MessageContent.text("text/plain", text));
    }

    private static List<MessageContent> card(String id) {
        return body("card:" + id);
    }

    private static String text(Message message) {
        return ((TextContent) message.contents().getFirst().body()).value();
    }
}
