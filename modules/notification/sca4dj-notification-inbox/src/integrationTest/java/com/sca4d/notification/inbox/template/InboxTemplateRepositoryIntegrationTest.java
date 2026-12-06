package com.sca4d.notification.inbox.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sca4d.core.api.concurrent.Version;
import com.sca4d.core.api.concurrent.VersionCondition;
import com.sca4d.core.api.concurrent.VersionConditions;
import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.query.ListRequest;
import com.sca4d.core.api.query.Page;
import com.sca4d.core.api.query.PageRequest;
import com.sca4d.core.api.query.Sort;
import com.sca4d.core.spring.persistence.mybatis.AffectedRowsAspect;
import com.sca4d.core.spring.persistence.mybatis.AffectedRowsInterceptor;
import com.sca4d.core.spring.persistence.mybatis.LongValueTypeHandler;
import com.sca4d.core.spring.persistence.mybatis.StringValueTypeHandler;
import com.sca4d.notification.inbox.InboxReceipt;
import com.sca4d.notification.inbox.InboxRepository;
import com.sca4d.notification.inbox.InboxService;
import com.sca4d.notification.inbox.mapper.InboxMessageMapper;
import com.sca4d.notification.inbox.template.mapper.InboxTemplateMapper;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.type.JdbcType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 使用 PostgreSQL 验证站内信模板分页、条件查询、Patch 更新和乐观锁版本。
 */
@Testcontainers
class InboxTemplateRepositoryIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    private static AnnotationConfigApplicationContext context;

    private static JdbcTemplate jdbc;

    private static InboxTemplateRepository templates;

    private static InboxService inbox;

    /**
     * 装配 Mapper 和实际影响行数检查。
     */
    @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
    @EnableAspectJAutoProxy
    @MapperScan(basePackageClasses = {InboxTemplateMapper.class, InboxMessageMapper.class})
    static class PersistenceConfiguration {
    }

    /**
     * 在隔离数据库加载正式 schema、Mapper 和值类型处理器。
     */
    @BeforeAll
    static void initialize() throws Exception {
        DriverManagerDataSource source = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword());
        ResourceDatabasePopulator schema = new ResourceDatabasePopulator(
                new ClassPathResource("META-INF/sca4dj/schema/dictionary-settings.sql"),
                new ClassPathResource("META-INF/sca4dj/schema/notification-inbox.sql"));
        schema.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
        schema.execute(source);
        jdbc = new JdbcTemplate(source);

        Configuration mybatis = new Configuration();
        mybatis.setMapUnderscoreToCamelCase(true);
        mybatis.getTypeHandlerRegistry()
                .register(Version.class, JdbcType.BIGINT, new LongValueTypeHandler<>(Version::new, Version::value));
        mybatis.getTypeHandlerRegistry()
                .register(
                        TreeCode.class,
                        JdbcType.VARCHAR,
                        new StringValueTypeHandler<>(TreeCode::of, value -> value.format(NameFormat.SLASH)));
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(mybatis);
        factory.setPlugins(new AffectedRowsInterceptor());
        factory.setMapperLocations(
                new ClassPathResource("mapper/notification/inbox/InboxTemplateMapper.xml"),
                new ClassPathResource("mapper/notification/inbox/InboxMessageMapper.xml"));
        SqlSessionFactory sessions = factory.getObject();

        context = new AnnotationConfigApplicationContext();
        context.register(PersistenceConfiguration.class);
        context.registerBean(SqlSessionFactory.class, () -> sessions);
        context.registerBean(AffectedRowsAspect.class);
        context.registerBean(VersionConditions.class, () -> VersionCondition::optimistic);
        context.registerBean(ObjectMapper.class);
        context.registerBean(InboxTemplateRepository.class);
        context.refresh();
        templates = context.getBean(InboxTemplateRepository.class);
        inbox = new InboxService(
                new InboxRepository(context.getBean(InboxMessageMapper.class)),
                null,
                Clock.systemUTC());
    }

    @AfterAll
    static void close() {
        if (context != null) {
            context.close();
        }
    }

    @BeforeEach
    void reset() {
        jdbc.execute("TRUNCATE notification_inbox_template, notification_inbox_message");
    }

    @Test
    @DisplayName("按通知消息批量查询不同账号的送达时间与阅读时间")
    void queriesReceiptsForEachAccount() {
        jdbc.update(
                """
                        INSERT INTO notification_inbox_message
                            (id, message_id, account_id, notification_code, language_tag, title, text_content, html_content, created_at, read_at)
                        VALUES
                            (1, 101, 201, 'NOTICE', 'zh-CN', '通知', '内容', '<p>内容</p>', '2026-01-01T01:00Z', '2026-01-01T01:01Z'),
                            (2, 101, 202, 'NOTICE', 'zh-CN', '通知', '内容', '<p>内容</p>', '2026-01-01T02:00Z', NULL),
                            (3, 102, 201, 'NOTICE', 'zh-CN', '通知', '内容', '<p>内容</p>', '2026-01-01T03:00Z', NULL)
                        """);

        assertThat(inbox.receipts(List.of())).isEmpty();
        assertThat(inbox.receipts(List.of(101L, 999L)))
                .extracting(
                        InboxReceipt::messageId,
                        InboxReceipt::accountId,
                        InboxReceipt::deliveredAt,
                        InboxReceipt::readAt)
                .containsExactlyInAnyOrder(
                        tuple(
                                101L,
                                201L,
                                Instant.parse("2026-01-01T01:00:00Z"),
                                Instant.parse("2026-01-01T01:01:00Z")),
                        tuple(101L, 202L, Instant.parse("2026-01-01T02:00:00Z"), null));
    }

    @Test
    @DisplayName("分页排序、点查询和 Patch 更新使用同一模板持久化语义")
    void pagesFindsAndUpdatesTemplates() throws Exception {
        ObjectMapper json = new ObjectMapper();
        templates.add(1, TreeCode.of("ALPHA/NOTICE"), json.readTree("{\"zh-CN\":{}}"));
        templates.add(2, TreeCode.of("BETA/NOTICE"), json.readTree("{\"zh-CN\":{}}"));
        templates.add(3, TreeCode.of("GAMMA/NOTICE"), json.readTree("{\"zh-CN\":{}}"));

        Page<InboxTemplate> page = templates.page(
                new ListRequest(
                        new PageRequest(1, 2),
                        List.of(Sort.of("NOTIFICATION_CODE").desc())));

        assertThat(page.getTotal()).isEqualTo(3);
        assertThat(page.getItems()).extracting(value -> value.code().format(NameFormat.SLASH))
                .containsExactly("GAMMA/NOTICE", "BETA/NOTICE");
        assertThat(templates.find(1).orElseThrow().code().format(NameFormat.SLASH)).isEqualTo("ALPHA/NOTICE");

        templates.replace(1, TreeCode.of("ALPHA/CHANGED"), json.readTree("{\"en-US\":{}}"));
        templates.setEnabled(1, true);

        InboxTemplate enabled = templates.findEnabled(TreeCode.of("ALPHA/CHANGED")).orElseThrow();
        assertThat(enabled.enabled()).isTrue();
        assertThat(enabled.version().value()).isEqualTo(2);
        assertThat(enabled.content().has("en-US")).isTrue();
    }
}
