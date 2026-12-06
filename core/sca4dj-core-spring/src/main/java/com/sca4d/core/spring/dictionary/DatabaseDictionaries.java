package com.sca4d.core.spring.dictionary;

import com.sca4d.core.api.dictionary.Dictionaries;
import com.sca4d.core.api.dictionary.DictionaryOption;
import com.sca4d.core.api.i18n.LocalizedFields;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/** 聚合 Java 枚举和数据库动态项，并拒绝数据库扩展封闭代码字典。 */
public class DatabaseDictionaries implements Dictionaries {

    private final DictionaryRepository repository;

    private final DictionaryRegistry registry;

    /** 创建聚合字典查询入口。 */
    public DatabaseDictionaries(
            @NotNull DictionaryRegistry registry,
            @NotNull DictionaryRepository repository) {
        this.registry = Objects.requireNonNull(registry, "Dictionary Registry 不能为空");
        this.repository = Objects.requireNonNull(repository, "Dictionary Repository 不能为空");
    }

    @Override
    @Transactional(readOnly = true)
    public @NotNull Set<@NotNull String> keys() {
        Set<String> keys = new TreeSet<>(registry.keys());
        repository.findDictionaries()
                .stream()
                .filter(DynamicDictionary::enabled)
                .map(DynamicDictionary::key)
                .forEach(keys::add);
        return Collections.unmodifiableSet(keys);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean allowsDatabaseOptions(@NotNull String key) {
        String checked = Objects.requireNonNull(key, "Dictionary 键不能为空");
        if (registry.contains(checked)) {
            return registry.allowsDatabaseOptions(checked);
        }
        if (repository.findDictionary(checked).filter(DynamicDictionary::enabled).isPresent()) {
            return false;
        }
        throw new IllegalArgumentException("Dictionary 不存在: " + checked);
    }

    @Override
    @Transactional(readOnly = true)
    public @NotNull List<@NotNull DictionaryOption> options(@NotNull String key) {
        String checked = Objects.requireNonNull(key, "Dictionary 键不能为空");
        boolean codeDictionary = registry.contains(checked);
        if (!codeDictionary && repository.findDictionary(checked).filter(DynamicDictionary::enabled).isEmpty()) {
            throw new IllegalArgumentException("Dictionary 不存在: " + checked);
        }

        List<DatabaseDictionaryOption> stored = repository.findOptions(checked);
        if (codeDictionary && !registry.allowsDatabaseOptions(checked) && !stored.isEmpty()) {
            throw new IllegalStateException("封闭代码 Dictionary 存在数据库扩展项: " + checked);
        }

        Map<String, DictionaryOption> options = new LinkedHashMap<>();
        if (codeDictionary) {
            for (DictionaryOption option : registry.options(checked)) {
                options.put(option.value().toUpperCase(Locale.ROOT), option);
            }
        }
        for (DatabaseDictionaryOption optionValue : stored) {
            DictionaryOption option = optionValue.toOption();
            if (options.putIfAbsent(optionValue.value().toUpperCase(Locale.ROOT), option) != null) {
                throw new IllegalStateException("代码项与数据库项使用了重复 Dictionary 值: " + checked + "." + optionValue.value());
            }
        }
        List<DictionaryOption> result = new ArrayList<>(options.values());
        result.sort(Comparator.comparingInt(DictionaryOption::sortOrder).thenComparing(DictionaryOption::value));
        return List.copyOf(result);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean contains(@NotNull String key, @NotNull String value) {
        String checked = Objects.requireNonNull(key, "Dictionary 键不能为空");
        String checkedValue = Objects.requireNonNull(value, "Dictionary 值不能为空");
        boolean codeDictionary = requireDictionary(checked);
        if (codeDictionary) {
            if (registry.options(checked).stream().anyMatch(option -> option.value().equalsIgnoreCase(checkedValue))) {
                return true;
            }

            // 封闭代码字典没有数据库选项，不需要访问数据库。
            if (!registry.allowsDatabaseOptions(checked)) {
                return false;
            }
        }
        return repository.hasEnabledOption(checked, checkedValue);
    }

    @Override
    @Transactional(readOnly = true)
    public @NotNull Optional<DictionaryOption> option(@NotNull String key, @NotNull String value) {
        String checked = Objects.requireNonNull(key, "Dictionary 键不能为空");
        String checkedValue = Objects.requireNonNull(value, "Dictionary 值不能为空");
        boolean codeDictionary = requireDictionary(checked);
        if (codeDictionary) {
            Optional<DictionaryOption> declared = registry.options(checked)
                    .stream()
                    .filter(option -> option.value().equalsIgnoreCase(checkedValue))
                    .findFirst();
            if (declared.isPresent() || !registry.allowsDatabaseOptions(checked)) {
                return declared;
            }
        }
        return repository.findOptionByValue(checked, checkedValue).map(DatabaseDictionaryOption::toOption);
    }

    @Override
    @Transactional(readOnly = true)
    public @NotNull List<@NotNull DictionaryOption> children(
            @NotNull String key,
            @Nullable Long parentId,
            boolean enabledOnly,
            int offset,
            int limit) {
        String checked = Objects.requireNonNull(key, "Dictionary 键不能为空");
        if (offset < 0 || limit <= 0) {
            throw new IllegalArgumentException("offset 不能为负数，limit 必须为正数");
        }
        if (requireDictionary(checked)) {
            // 代码字典没有层级，选项数量由枚举限定，直接在内存中分页。
            if (parentId != null) {
                return List.of();
            }

            // 代码选项都是启用的，enabledOnly 不改变结果。
            List<DictionaryOption> all = options(checked);
            int from = (int) Math.min(offset, all.size());
            int to = (int) Math.min((long) offset + limit, all.size());
            return all.subList(from, to);
        }
        return repository.findChildren(checked, parentId, enabledOnly, offset, limit)
                .stream()
                .map(DatabaseDictionaryOption::toOption)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public @NotNull List<@NotNull DictionaryOption> search(
            @NotNull String key,
            @NotNull String query,
            boolean enabledOnly,
            int limit) {
        String checked = Objects.requireNonNull(key, "Dictionary 键不能为空");
        String text = Objects.requireNonNull(query, "Dictionary 搜索文本不能为空").strip();
        if (text.isEmpty() || limit <= 0) {
            throw new IllegalArgumentException("搜索文本不能为空白，limit 必须为正数");
        }
        if (!requireDictionary(checked)) {
            return repository.searchOptions(checked, text, enabledOnly, limit)
                    .stream()
                    .map(DatabaseDictionaryOption::toOption)
                    .toList();
        }

        // 代码字典选项数量由枚举限定，直接在内存中匹配；代码选项只有消息键，没有可匹配的名称。
        String lower = text.toLowerCase(Locale.ROOT);
        return options(checked)
                .stream()
                .filter(option -> (!enabledOnly || option.enabled()) && matches(option, lower))
                .sorted(
                        Comparator.comparing((DictionaryOption option) -> !option.enabled())
                                .thenComparingInt(DictionaryOption::sortOrder)
                                .thenComparing(DictionaryOption::value))
                .limit(limit)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public @NotNull List<@NotNull DictionaryOption> path(@NotNull String key, @NotNull String value) {
        String checked = Objects.requireNonNull(key, "Dictionary 键不能为空");
        String checkedValue = Objects.requireNonNull(value, "Dictionary 值不能为空");
        if (requireDictionary(checked)) {
            return option(checked, checkedValue).map(List::of).orElse(List.of());
        }
        return repository.findPath(checked, checkedValue)
                .stream()
                .map(DatabaseDictionaryOption::toOption)
                .toList();
    }

    /**
     * 确认字典存在，并区分代码字典和数据库动态字典。
     *
     * @return 由 Java 枚举声明时为 {@code true}；启用的数据库动态字典为 {@code false}
     * @throws IllegalArgumentException 既不是代码字典，也不是启用的动态字典时抛出
     */
    private boolean requireDictionary(@NotNull String key) {
        if (registry.contains(key)) {
            return true;
        }
        if (repository.findDictionary(key).filter(DynamicDictionary::enabled).isEmpty()) {
            throw new IllegalArgumentException("Dictionary 不存在: " + key);
        }
        return false;
    }

    /** 选项值以搜索文本开头，或数据库选项的默认 label、任一语言 label 包含搜索文本时返回 {@code true}。 */
    private static boolean matches(@NotNull DictionaryOption option, @NotNull String lowerQuery) {
        if (option.value().toLowerCase(Locale.ROOT).startsWith(lowerQuery)) {
            return true;
        }
        if (option.codeDefined()) {
            return false;
        }
        if (Objects.requireNonNull(option.label()).toLowerCase(Locale.ROOT).contains(lowerQuery)) {
            return true;
        }
        LocalizedFields fields = Objects.requireNonNull(option.i18n());
        return fields.locales()
                .stream()
                .flatMap(locale -> fields.find(locale, "label").stream())
                .anyMatch(label -> label.toLowerCase(Locale.ROOT).contains(lowerQuery));
    }
}
