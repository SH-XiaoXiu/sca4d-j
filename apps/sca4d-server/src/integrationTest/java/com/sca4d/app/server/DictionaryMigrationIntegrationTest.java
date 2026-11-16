package com.sca4d.app.server;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

/** 验证字典层级迁移保留已有字典和选项，并为它们补齐主键、路径和默认层级。 */
@Testcontainers
class DictionaryMigrationIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withCreateContainerCmdModifier(
                    command -> command.getHostConfig()
                            .withMemory(256L * 1024 * 1024)
                            .withNanoCPUs(500_000_000L));

    @Test
    void backfillsIdentifiersAndPathsForExistingDictionaries() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").target("6").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.update("INSERT INTO sys_dictionary (dictionary_key, label) VALUES ('b.status', 'B'), ('a.status', 'A')");
        jdbc.update(
                "INSERT INTO sys_dictionary_option (dictionary_key, option_value, label) "
                        + "VALUES ('a.status', 'ON', 'On'), ('a.status', 'OFF', 'Off'), ('b.status', 'ON', 'On')");

        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();

        assertThat(jdbc.queryForList("SELECT dictionary_key FROM sys_dictionary ORDER BY id", String.class))
                .containsExactly("a.status", "b.status");
        assertThat(
                jdbc.queryForList(
                        "SELECT dictionary_key || ':' || option_value || ':' || path || ':' || level "
                                + "FROM sys_dictionary_option ORDER BY id",
                        String.class))
                .containsExactly("a.status:OFF:/1/:1", "a.status:ON:/2/:1", "b.status:ON:/3/:1");
        assertThat(
                jdbc.queryForObject(
                        "SELECT count(*) FROM sys_dictionary WHERE max_level = 1 AND i18n = '{}'::jsonb",
                        Integer.class))
                .isEqualTo(2);
        assertThat(
                jdbc.queryForList(
                        "SELECT indexname FROM pg_indexes WHERE tablename = 'sys_dictionary' ORDER BY indexname",
                        String.class))
                .isEqualTo(List.of("sys_dictionary_pkey", "uk_sys_dictionary_key"));
    }
}
