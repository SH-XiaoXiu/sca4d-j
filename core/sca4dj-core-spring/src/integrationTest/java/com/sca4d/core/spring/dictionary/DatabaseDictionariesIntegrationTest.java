package com.sca4d.core.spring.dictionary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sca4d.core.api.dictionary.Dictionary;
import com.sca4d.core.api.dictionary.DictionaryOption;
import com.sca4d.core.api.i18n.LocalizedFields;
import com.sca4d.core.spring.id.SnowflakeIdGenerator;
import com.sca4d.core.spring.persistence.mybatis.LocalizedFieldsTypeHandler;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.type.JdbcType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 在隔离 PostgreSQL 中验证层级字典的写入规则和 `DatabaseDictionaries` 的查询。 */
@Testcontainers
class DatabaseDictionariesIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    private static final LocalizedFields NO_TRANSLATIONS = LocalizedFields.of(Map.of());

    private static AnnotationConfigApplicationContext context;

    private static DictionaryRepository repository;

    private static DatabaseDictionaries dictionaries;

    private static JdbcTemplate jdbc;

    /** 允许数据库扩展的代码字典。 */
    enum OpenCode implements Dictionary {
        /** 代码声明的选项。 */
        BUILT_IN;

        @Override
        public @NotNull String value() {
            return name();
        }

        @Override
        public @NotNull String description() {
            return name();
        }

        @Override
        public @NotNull String dictionaryKey() {
            return "fixture.open";
        }

        @Override
        public boolean allowsDatabaseOptions() {
            return true;
        }
    }

    /** 不允许数据库扩展的代码字典。 */
    enum ClosedCode implements Dictionary {
        /** 代码声明的选项。 */
        FIXED;

        @Override
        public @NotNull String value() {
            return name();
        }

        @Override
        public @NotNull String description() {
            return name();
        }

        @Override
        public @NotNull String dictionaryKey() {
            return "fixture.closed";
        }
    }

    /** 启用真实事务代理，使字典行锁和层级写入在同一事务内执行。 */
    // DatabaseDictionaries 实现了 Dictionaries 接口，默认会被代理成只带接口的 JDK 代理；强制 CGLIB 才能按实现类读取 Bean。
    @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class Transactions {
    }

    /** 用 `dictionary-settings.sql` 建表，注册 `DictionaryMapper.xml` 并装配 Repository 与聚合查询入口。 */
    @BeforeAll
    static void initialize() throws Exception {
        DriverManagerDataSource source = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword());
        ResourceDatabasePopulator schema = new ResourceDatabasePopulator(
                new ClassPathResource("META-INF/sca4dj/schema/dictionary-settings.sql"));
        schema.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
        schema.execute(source);
        jdbc = new JdbcTemplate(source);
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(source);
        Configuration configuration = new Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.getTypeHandlerRegistry()
                .register(LocalizedFields.class, JdbcType.OTHER, new LocalizedFieldsTypeHandler(new ObjectMapper()));
        factory.setConfiguration(configuration);
        factory.setMapperLocations(new ClassPathResource("mapper/core/DictionaryMapper.xml"));
        SqlSessionTemplate template = new SqlSessionTemplate(factory.getObject());
        DictionaryMapper mapper = template.getMapper(DictionaryMapper.class);
        context = new AnnotationConfigApplicationContext();
        context.register(Transactions.class);
        context.registerBean(DataSourceTransactionManager.class, () -> new DataSourceTransactionManager(source));
        context.registerBean(
                DictionaryRepository.class,
                () -> new DictionaryRepository(mapper, new SnowflakeIdGenerator(1)));
        context.registerBean(
                DictionaryRegistry.class,
                () -> new DictionaryRegistry(List.of(OpenCode.class, ClosedCode.class)));
        context.registerBean(
                DatabaseDictionaries.class,
                () -> new DatabaseDictionaries(
                        context.getBean(DictionaryRegistry.class),
                        context.getBean(DictionaryRepository.class)));
        context.refresh();
        repository = context.getBean(DictionaryRepository.class);
        dictionaries = context.getBean(DatabaseDictionaries.class);
    }

    /** 关闭隔离测试上下文。 */
    @AfterAll
    static void close() {
        if (context != null) {
            context.close();
        }
    }

    /** 每例开始前清空字典表，避免测试之间共享数据。 */
    @BeforeEach
    void reset() {
        jdbc.execute("TRUNCATE sys_dictionary_option, sys_dictionary");
    }

    private static void dictionary(String key, int maxLevel) {
        assertThat(repository.createDictionary(key, key, NO_TRANSLATIONS, maxLevel, true, 0)).isTrue();
    }

    private static long option(String key, String value, Long parentId) {
        return repository.createOption(key, value, value, NO_TRANSLATIONS, parentId, false, true, 0).orElseThrow();
    }

    private static List<String> values(List<DictionaryOption> options) {
        return options.stream().map(DictionaryOption::value).toList();
    }

    @Test
    @DisplayName("创建子选项时按父选项算出层级和路径，超过 maxLevel、父选项不存在或属于其他字典时拒绝")
    void createsHierarchyWithinMaxLevelAndDictionary() {
        dictionary("test.region", 3);
        dictionary("test.other", 3);
        long province = option("test.region", "R2", null);
        long district = option("test.region", "R2-1", province);
        long commune = option("test.region", "R2-1-1", district);

        DictionaryOption stored = dictionaries.option("test.region", "r2-1-1").orElseThrow();
        assertThat(stored.id()).isEqualTo(commune);
        assertThat(stored.parentId()).isEqualTo(district);
        assertThat(stored.level()).isEqualTo(3);
        assertThat(repository.findOption("test.region", commune).orElseThrow().path())
                .isEqualTo("/" + province + "/" + district + "/" + commune + "/");
        assertThatThrownBy(() -> option("test.region", "R2-1-1-1", commune))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> option("test.other", "X", province)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> option("test.region", "Y", 1L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("选项值在字典内忽略大小写唯一，重复写入返回空且不改变原选项")
    void optionValueRemainsCaseInsensitivelyUnique() {
        dictionary("test.unique", 1);
        long id = option("test.unique", "R0", null);

        assertThat(repository.createOption("test.unique", "r0", "dup", NO_TRANSLATIONS, null, false, true, 0))
                .isEmpty();
        assertThat(dictionaries.options("test.unique")).extracting(DictionaryOption::id).containsExactly(id);
    }

    @Test
    @DisplayName("移动选项会重算整棵子树的层级和路径，拒绝移到自身后代之下、超过 maxLevel 和过期版本")
    void movesSubtreeAndRejectsCyclesAndOverflow() {
        dictionary("test.move", 3);
        long a = option("test.move", "A", null);
        long b = option("test.move", "B", null);
        long a1 = option("test.move", "A1", a);
        long a11 = option("test.move", "A11", a1);

        assertThatThrownBy(() -> repository.moveOption("test.move", a, a11, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> repository.moveOption("test.move", a, a, 0))
                .isInstanceOf(IllegalArgumentException.class);

        // A 子树深 3 层，放到 B 下后第 4 层，超过 maxLevel。
        assertThatThrownBy(() -> repository.moveOption("test.move", a, b, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(repository.moveOption("test.move", a1, b, 99)).isFalse();

        assertThat(repository.moveOption("test.move", a1, b, 0)).isTrue();
        DatabaseDictionaryOption moved = repository.findOption("test.move", a11).orElseThrow();
        assertThat(moved.level()).isEqualTo(3);
        assertThat(moved.path()).isEqualTo("/" + b + "/" + a1 + "/" + a11 + "/");
        assertThat(repository.findOption("test.move", a1).orElseThrow().version()).isEqualTo(1);
        assertThat(moved.version()).isZero();
        assertThat(values(dictionaries.path("test.move", "A11"))).containsExactly("B", "A1", "A11");

        assertThat(repository.moveOption("test.move", a1, null, 1)).isTrue();
        assertThat(repository.findOption("test.move", a11).orElseThrow().level()).isEqualTo(2);
    }

    @Test
    @DisplayName("有子选项的选项不能删除，删除叶子后父选项可以删除，过期版本返回缺失或过期")
    void refusesToDeleteOptionsWithChildren() {
        dictionary("test.delete", 2);
        long parent = option("test.delete", "P", null);
        long child = option("test.delete", "C", parent);

        assertThat(repository.deleteOption("test.delete", parent, 0)).isEqualTo(DictionaryOptionDeletion.HAS_CHILDREN);
        assertThat(repository.deleteOption("test.delete", child, 5))
                .isEqualTo(DictionaryOptionDeletion.MISSING_OR_STALE);
        assertThat(repository.deleteOption("test.delete", child, 0)).isEqualTo(DictionaryOptionDeletion.DELETED);
        assertThat(repository.deleteOption("test.delete", parent, 0)).isEqualTo(DictionaryOptionDeletion.DELETED);
    }

    @Test
    @DisplayName("降低 maxLevel 不能低于现有选项的最深层级")
    void maxLevelCannotDropBelowExistingDepth() {
        dictionary("test.depth", 3);
        option("test.depth", "B", option("test.depth", "A", null));

        assertThatThrownBy(() -> repository.updateDictionary("test.depth", "t", NO_TRANSLATIONS, 1, true, 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(repository.updateDictionary("test.depth", "t", NO_TRANSLATIONS, 2, true, 0, 0)).isTrue();
    }

    @Test
    @DisplayName("contains 只认启用选项、忽略大小写，并且不读取整个字典；其他字典和未知字典按规则处理")
    void containsChecksEnabledOptionsWithoutReadingWholeDictionary() {
        dictionary("test.contains", 1);
        option("test.contains", "USD", null);
        DictionaryOption off = dictionaries.option("test.contains", "USD").orElseThrow();
        long disabled = repository.createOption(
                "test.contains",
                "OLD",
                "old",
                NO_TRANSLATIONS,
                null,
                false,
                false,
                0).orElseThrow();

        assertThat(dictionaries.contains("test.contains", "usd")).isTrue();
        assertThat(dictionaries.contains("test.contains", "OLD")).isFalse();
        assertThat(dictionaries.option("test.contains", "old").orElseThrow().id()).isEqualTo(disabled);
        assertThat(dictionaries.contains("test.contains", "EUR")).isFalse();
        assertThat(off.enabled()).isTrue();
        assertThatThrownBy(() -> dictionaries.contains("test.missing", "USD"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("children 按父节点分页，search 匹配值前缀、默认名称和各语言名称且把启用项排前，path 返回根到自身")
    void queriesChildrenSearchAndPath() {
        dictionary("test.query", 2);
        LocalizedFields chinese = LocalizedFields.of(Map.of(Locale.SIMPLIFIED_CHINESE, Map.of("label", "东港")));
        long harbor = repository.createOption(
                "test.query",
                "R2",
                "East Harbor",
                chinese,
                null,
                true,
                true,
                20).orElseThrow();
        long hills = repository.createOption(
                "test.query",
                "R1",
                "West Hills",
                NO_TRANSLATIONS,
                null,
                false,
                true,
                10).orElseThrow();
        repository.createOption("test.query", "R2-1", "North Gate", NO_TRANSLATIONS, harbor, false, true, 0);
        repository.createOption("test.query", "R2-2", "South Harbor", NO_TRANSLATIONS, harbor, false, false, 0);
        repository.createOption("test.query", "R2-3", "100%", NO_TRANSLATIONS, harbor, false, true, 5);

        assertThat(values(dictionaries.children("test.query", null, false, 0, 10))).containsExactly("R1", "R2");
        assertThat(values(dictionaries.children("test.query", null, false, 1, 1))).containsExactly("R2");
        assertThat(values(dictionaries.children("test.query", harbor, false, 0, 10)))
                .containsExactly("R2-1", "R2-2", "R2-3");
        assertThat(dictionaries.children("test.query", hills, false, 0, 10)).isEmpty();
        assertThat(dictionaries.children("test.query", null, false, 0, 10).get(1).featured()).isTrue();

        assertThat(values(dictionaries.search("test.query", "r2", false, 10)))
                .containsExactly("R2-1", "R2-3", "R2", "R2-2");
        assertThat(values(dictionaries.search("test.query", "HARBOR", false, 10))).containsExactly("R2", "R2-2");
        assertThat(values(dictionaries.search("test.query", "东港", false, 10))).containsExactly("R2");
        assertThat(values(dictionaries.search("test.query", "%", false, 10))).containsExactly("R2-3");
        assertThat(dictionaries.search("test.query", "r2", false, 2)).hasSize(2);
        assertThat(values(dictionaries.path("test.query", "r2-1"))).containsExactly("R2", "R2-1");
        assertThat(values(dictionaries.children("test.query", harbor, true, 0, 10))).containsExactly("R2-1", "R2-3");
        assertThat(values(dictionaries.children("test.query", harbor, true, 1, 1))).containsExactly("R2-3");
        assertThat(values(dictionaries.search("test.query", "HARBOR", true, 10))).containsExactly("R2");
        assertThat(dictionaries.path("test.query", "NOPE")).isEmpty();
        assertThatThrownBy(() -> dictionaries.children("test.query", null, false, -1, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dictionaries.search("test.query", "  ", false, 10))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("代码字典的数据库选项不能有父选项，查询合并代码项与数据库项，封闭代码字典只认代码项")
    void codeDictionariesAreFlat() {
        long extra = option("fixture.open", "EXTRA", null);

        assertThatThrownBy(() -> option("fixture.open", "CHILD", extra)).isInstanceOf(IllegalArgumentException.class);
        assertThat(dictionaries.contains("fixture.open", "built_in")).isTrue();
        assertThat(dictionaries.contains("fixture.open", "extra")).isTrue();
        assertThat(dictionaries.contains("fixture.open", "other")).isFalse();
        assertThat(dictionaries.option("fixture.open", "BUILT_IN").orElseThrow().codeDefined()).isTrue();
        assertThat(dictionaries.option("fixture.open", "EXTRA").orElseThrow().id()).isEqualTo(extra);

        // 代码项排序值为 10，数据库项 EXTRA 的排序值为 0，按排序值在前。
        assertThat(values(dictionaries.children("fixture.open", null, false, 0, 10)))
                .containsExactly("EXTRA", "BUILT_IN");
        assertThat(dictionaries.children("fixture.open", extra, false, 0, 10)).isEmpty();
        assertThat(values(dictionaries.search("fixture.open", "ext", false, 10))).containsExactly("EXTRA");
        assertThat(values(dictionaries.path("fixture.open", "extra"))).containsExactly("EXTRA");
        assertThat(dictionaries.contains("fixture.closed", "fixed")).isTrue();
        assertThat(dictionaries.contains("fixture.closed", "other")).isFalse();
    }
}
