package com.sca4d.core.spring.error;

import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 读取 classpath 上全部 {@value #RESOURCE} 文件，得到各模块和应用登记的错误码枚举。
 *
 * <p>每个文件每行写一个枚举的完整类名，空行和以 {@code #} 开头的行被忽略。不同 jar 中的同名文件都会被读取，
 * 同一个类名重复登记只保留一次。
 */
public final class ErrorCodeRegistrations {

    private static final Logger LOG = LoggerFactory.getLogger(ErrorCodeRegistrations.class);

    /** 各模块和应用登记错误码枚举的资源路径。 */
    public static final String RESOURCE = "META-INF/sca4dj/error-codes";

    private ErrorCodeRegistrations() {
    }

    /**
     * 加载 classpath 上全部已登记的错误码枚举。
     *
     * @param classLoader 查找资源和加载枚举类使用的类加载器
     * @return 按资源出现顺序排列、已去重的枚举类型
     * @throws IllegalStateException 登记的类不存在或不是枚举时抛出，应用启动失败
     * @throws UncheckedIOException 读取资源失败时抛出
     */
    @SuppressWarnings("unchecked")
    public static @NotNull List<Class<? extends Enum<?>>> load(@NotNull ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "类加载器不能为空");
        Set<String> names = new LinkedHashSet<>();
        try {
            Enumeration<URL> resources = classLoader.getResources(RESOURCE);
            while (resources.hasMoreElements()) {
                URL resource = resources.nextElement();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(resource.openStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while (true) {
                        line = reader.readLine();
                        if (line == null) {
                            break;
                        }

                        String name = line.strip();
                        if (!name.isEmpty() && !name.startsWith("#")) {
                            names.add(name);
                        }
                    }
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("读取错误码登记文件失败: " + RESOURCE, exception);
        }
        List<Class<? extends Enum<?>>> types = new ArrayList<>();
        for (String name : names) {
            try {
                Class<?> type = Class.forName(name, false, classLoader);
                if (!type.isEnum()) {
                    throw new IllegalStateException("登记的错误码类型必须是枚举: " + name);
                }
                types.add((Class<? extends Enum<?>>) type);
            } catch (ClassNotFoundException exception) {
                throw new IllegalStateException("登记的错误码枚举不存在: " + name, exception);
            }
        }
        LOG.debug("已读取登记的错误码枚举 | typeCount={}", types.size());
        return List.copyOf(types);
    }
}
