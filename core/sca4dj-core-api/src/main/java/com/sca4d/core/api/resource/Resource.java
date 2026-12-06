package com.sca4d.core.api.resource;

import com.sca4d.core.api.exception.CoreApiException;
import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.permission.Operation;
import com.sca4d.core.api.permission.Permission;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

/**
 * 表示权限判断所保护的业务资源（Resource）。
 *
 * <p>资源由类型和标识共同确定。接口、任务等固定入口也属于资源，参见
 * {@link Operation}。
 *
 * @see Permission
 */
public interface Resource {

    /**
     * 返回资源类型。
     *
     * @return 非空白资源类型
     */
    @NotNull
    TreeCode type();

    /**
     * 返回资源标识。
     *
     * @return 非空白业务标识
     */
    @NotNull
    String id();

    /** 保存 Resource 的稳定类型和标识；它是 Resource 的最小实现。 */
    final class Ref implements Resource {
        private final @NotNull String id;

        private final @NotNull TreeCode type;

        /**
         * 使用文本形式的资源类型创建引用。
         *
         * @param type 资源类型编码，按 {@link TreeCode#of(String)} 的规则校验
         * @param id 非空白业务标识
         * @throws NullPointerException 类型或标识为空时抛出
         * @throws IllegalArgumentException 类型编码不合法或标识为空白时抛出
         */
        public Ref(@NotNull String type, @NotNull String id) {
            this(TreeCode.of(type), id);
        }

        /**
         * 使用已校验的资源类型创建引用。
         *
         * @param type 资源类型
         * @param id 非空白业务标识
         * @throws NullPointerException 类型或标识为空时抛出
         * @throws IllegalArgumentException 标识为空白时抛出
         */
        public Ref(@NotNull TreeCode type, @NotNull String id) {
            this.type = Objects.requireNonNull(type, "资源类型不能为空");
            this.id = Objects.requireNonNull(id, "资源标识不能为空");
            if (id.isBlank()) {
                throw new IllegalArgumentException("资源标识不能为空白");
            }
        }

        /**
         * 复制任意 Resource 的类型和标识，返回不依赖原对象的引用。
         *
         * @param resource 需要复制的资源
         * @return 与资源类型和标识相同的引用
         * @throws NullPointerException 资源为空时抛出
         */
        public static @NotNull Ref of(@NotNull Resource resource) {
            Resource checked = Objects.requireNonNull(resource, "资源不能为空");
            return new Ref(checked.type(), checked.id());
        }

        /**
         * 把注解声明的资源类型和调用中取得的资源值转换为 Resource，供 {@code @RequirePermission}、{@code @Audit}
         * 这类按参数或表达式定位资源的声明使用。
         *
         * <p>资源值本身是 {@link Resource} 时原样返回；声明了资源类型时要求两者类型一致。资源值是正整数或非空文本时只作为标识，
         * 与声明的资源类型和标识前缀组成 {@link Ref}，文本标识去掉首尾空白。
         *
         * @param value 参数、表达式或解析器返回的单个资源值；为 {@code null} 时按非法值处理
         * @param resourceType 注解声明的资源类型文本，可以为空白；资源值只是标识时必须非空白
         * @param idPrefix 拼在标识值前面的前缀，不需要时传空字符串；资源值是 {@link Resource} 时不使用
         * @return 资源值本身或新建的引用
         * @throws IllegalStateException 资源值为空、资源类型不一致、标识不是正整数或非空文本，或标识值缺少资源类型时抛出
         * @throws CoreApiException 数字标识无法精确转换为整数时抛出
         */
        @Contract(pure = true)
        public static @NotNull Resource declared(
                @Nullable Object value,
                @NotNull String resourceType,
                @NotNull String idPrefix) {
            Objects.requireNonNull(idPrefix, "资源标识前缀不能为空");
            if (value instanceof Resource resource) {
                if (!resourceType.isBlank() && !TreeCode.of(resourceType).equals(resource.type())) {
                    throw new IllegalStateException("资源值与声明的 resourceType 不一致");
                }
                return resource;
            }
            if (resourceType.isBlank()) {
                throw new IllegalStateException("资源标识必须声明 resourceType");
            }
            String id;
            if (value instanceof Number number) {
                try {
                    BigInteger integer = new BigDecimal(number.toString()).toBigIntegerExact();
                    if (integer.signum() <= 0) {
                        throw new IllegalStateException("资源标识必须是正整数");
                    }
                    id = integer.toString();
                } catch (ArithmeticException | NumberFormatException exception) {
                    throw new CoreApiException("资源标识必须是正整数", exception);
                }
            } else if (value instanceof String text && !text.isBlank()) {
                id = text.trim();
            } else {
                throw new IllegalStateException("资源必须是 Resource、正整数或非空文本标识");
            }
            return new Ref(resourceType, idPrefix + id);
        }

        /**
         * 还原 {@link #key()} 生成的资源键。
         *
         * <p>类型节点只含字母、数字和下划线，所以第一个冒号一定是类型与标识的分隔符，标识本身可以包含冒号。
         *
         * @param key 斜杠格式的资源类型、冒号和资源标识，如 {@code IAM/PRINCIPAL:123}
         * @return 与资源键相同类型和标识的引用
         * @throws NullPointerException 资源键为空时抛出
         * @throws IllegalArgumentException 资源键不含冒号、类型不合法或标识为空白时抛出
         */
        @Contract(value = "_ -> new", pure = true)
        public static @NotNull Ref parse(@NotNull String key) {
            String checked = Objects.requireNonNull(key, "资源键不能为空");
            int separator = checked.indexOf(':');
            if (separator <= 0) {
                throw new IllegalArgumentException("资源键必须是 类型:标识");
            }
            return new Ref(TreeCode.ofSlash(checked.substring(0, separator)), checked.substring(separator + 1));
        }

        /**
         * 返回存储、传输和比较使用的资源键，由 {@link #parse(String)} 还原。
         *
         * @return 斜杠格式的资源类型、冒号和资源标识，如 {@code IAM/PRINCIPAL:123}、{@code STORAGE/FILE:9}
         */
        @Contract(pure = true)
        public @NotNull String key() {
            return type.format(NameFormat.SLASH) + ":" + id;
        }

        @Override
        public @NotNull TreeCode type() {
            return type;
        }

        @Override
        public @NotNull String id() {
            return id;
        }

        @Override
        public boolean equals(Object other) {
            return this == other
                    || (other instanceof Ref reference
                            && type.equals(reference.type)
                            && id.equals(reference.id));
        }

        @Override
        public int hashCode() {
            return Objects.hash(type, id);
        }

        @Override
        public @NotNull String toString() {
            return key();
        }
    }
}
