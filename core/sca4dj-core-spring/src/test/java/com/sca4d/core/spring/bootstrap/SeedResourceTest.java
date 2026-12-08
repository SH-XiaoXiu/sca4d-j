package com.sca4d.core.spring.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.Properties;

/** 验证种子资源只能从 seed/ 目录读取，缺失和损坏的资源使启动失败而不是返回空数据。 */
class SeedResourceTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void readsJsonListAndUtf8Properties() {
        List<Item> items = SeedResource.classpath("bootstrap-test/items.json").readJsonList(json, Item.class);
        Properties messages = SeedResource.classpath("bootstrap-test/messages.properties").readProperties();

        assertThat(items).extracting(item -> item.code).containsExactly("A", "B");
        assertThat(messages.getProperty("subject")).isEqualTo("验证码");
    }

    @Test
    void readsOneJsonObject() {
        Item item = SeedResource.classpath("bootstrap-test/item.json").readJson(json, Item.class);

        assertThat(item.code).isEqualTo("A");
    }

    @Test
    void rejectsJsonThatIsNotExactlyOneObject() {
        for (String filename : List.of("items.json", "null.json", "multiple-objects.json", "messages.properties")) {
            assertThatThrownBy(() -> SeedResource.classpath("bootstrap-test/" + filename).readJson(json, Item.class))
                    .isInstanceOf(UncheckedIOException.class)
                    .hasMessageContaining("seed/bootstrap-test/" + filename);
        }
    }

    @Test
    void describesFileContentForUpload() {
        SeedResource resource = SeedResource.classpath("bootstrap-test/items.json");

        assertThat(resource.filename()).isEqualTo("items.json");
        assertThat(resource.contentType()).isEqualTo("application/json");
        assertThat(resource.sizeBytes()).isPositive();
    }

    @Test
    void rejectsPathsOutsideSeedDirectory() {
        assertThatThrownBy(() -> SeedResource.classpath("../application.yml"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SeedResource.classpath("/bootstrap-test/items.json"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void failsOnMissingOrMalformedResources() {
        assertThatThrownBy(() -> SeedResource.classpath("bootstrap-test/absent.json"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("seed/bootstrap-test/absent.json");
        SeedResource notAList = SeedResource.classpath("bootstrap-test/messages.properties");
        assertThatThrownBy(() -> notAList.readJsonList(json, Item.class)).isInstanceOf(UncheckedIOException.class);
    }

    /** JSON 条目。 */
    public static class Item {
        public String code;
    }
}
