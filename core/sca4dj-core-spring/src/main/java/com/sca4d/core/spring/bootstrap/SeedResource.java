package com.sca4d.core.spring.bootstrap;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jetbrains.annotations.NotNull;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaTypeFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Properties;

/**
 * 随应用发布、位于 classpath 的 {@code seed/} 目录下的种子资源，例如默认数据的 JSON 和随数据发布的图片。
 *
 * <p>不同模块共用同一个 classpath，模块应把资源放在自己的子目录，例如 {@code seed/notification/}。
 * 资源缺失或读取失败说明发布包不完整，抛出异常使启动失败，不用空数据代替。
 */
public final class SeedResource {

    /** 种子资源在 classpath 中的根目录。 */
    private static final String ROOT = "seed/";

    private final @NotNull ClassPathResource resource;

    private final @NotNull String path;

    private SeedResource(@NotNull String path, @NotNull ClassPathResource resource) {
        this.path = path;
        this.resource = resource;
    }

    /**
     * 打开 {@code seed/} 目录下的资源。
     *
     * @param path 相对 {@code seed/} 的路径，使用 {@code /} 分隔，例如 {@code notification/templates.json}
     * @throws IllegalArgumentException 路径为空、以 {@code /} 开头或含 {@code ..} 时抛出
     * @throws IllegalStateException 资源不存在时抛出
     */
    public static @NotNull SeedResource classpath(@NotNull String path) {
        Objects.requireNonNull(path, "种子资源路径不能为空");
        if (path.isBlank() || path.startsWith("/") || path.contains("..")) {
            throw new IllegalArgumentException("种子资源路径必须是相对 seed/ 的路径，且不能含 '..': " + path);
        }
        ClassPathResource resource = new ClassPathResource(ROOT + path);
        if (!resource.exists()) {
            throw new IllegalStateException("种子资源缺失，发布包不完整 | path=" + ROOT + path);
        }
        return new SeedResource(ROOT + path, resource);
    }

    /**
     * 打开资源内容。
     *
     * @return 调用方负责关闭的输入流
     * @throws UncheckedIOException 资源无法读取时抛出
     */
    @NotNull
    public InputStream open() {
        try {
            return resource.getInputStream();
        } catch (IOException exception) {
            throw new UncheckedIOException("种子资源读取失败 | path=" + path, exception);
        }
    }

    /**
     * 把资源解析为单个 JSON 对象。
     *
     * @param json 解析使用的共享 {@link ObjectMapper}
     * @param type 对象的类型
     * @throws UncheckedIOException 资源无法读取或内容不能解析为指定类型的单个对象时抛出
     */
    public <T> @NotNull T readJson(@NotNull ObjectMapper json, @NotNull Class<T> type) {
        try (InputStream content = open(); JsonParser parser = json.createParser(content)) {
            // 在反序列化前确认根节点形状，避免共享映射器的强制转换接受数组或标量。
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw JsonMappingException.from(parser, "种子资源必须包含一个 JSON 对象");
            }
            T value = json.readerFor(type).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(parser);
            if (value == null) {
                throw JsonMappingException.from(parser, "种子资源解析结果不能为空");
            }
            return value;
        } catch (IOException exception) {
            throw new UncheckedIOException("种子资源解析失败 | path=" + path, exception);
        }
    }

    /**
     * 把资源解析为 JSON 数组。
     *
     * @param json 解析使用的共享 {@link ObjectMapper}
     * @param type 数组元素的类型
     * @return 按数组顺序排列的元素
     * @throws UncheckedIOException 资源无法读取或不是元素类型的 JSON 数组时抛出
     */
    public <T> @NotNull List<T> readJsonList(@NotNull ObjectMapper json, @NotNull Class<T> type) {
        try (InputStream content = open()) {
            return json.readerForListOf(type).readValue(content);
        } catch (IOException exception) {
            throw new UncheckedIOException("种子资源解析失败 | path=" + path, exception);
        }
    }

    /**
     * 把资源按 UTF-8 解析为 properties。
     *
     * @throws UncheckedIOException 资源无法读取时抛出
     */
    public @NotNull Properties readProperties() {
        Properties values = new Properties();
        try (Reader reader = new InputStreamReader(open(), StandardCharsets.UTF_8)) {
            values.load(reader);
        } catch (IOException exception) {
            throw new UncheckedIOException("种子资源读取失败 | path=" + path, exception);
        }
        return values;
    }

    /** @return 路径最后一段，例如 {@code logo.png} */
    public @NotNull String filename() {
        String name = resource.getFilename();
        if (name == null) {
            throw new IllegalStateException("种子资源缺少文件名 | path=" + path);
        }
        return name;
    }

    /**
     * @return 资源的字节数
     * @throws UncheckedIOException 资源无法读取时抛出
     */
    public long sizeBytes() {
        try {
            return resource.contentLength();
        } catch (IOException exception) {
            throw new UncheckedIOException("种子资源读取失败 | path=" + path, exception);
        }
    }

    /**
     * @return 按文件扩展名确定的媒体类型，例如 {@code image/png}
     * @throws IllegalStateException 扩展名没有对应的媒体类型时抛出，不猜测内容类型
     */
    public @NotNull String contentType() {
        return MediaTypeFactory.getMediaType(filename())
                .map(Object::toString)
                .orElseThrow(() -> new IllegalStateException("种子资源无法确定媒体类型 | path=" + path));
    }
}
