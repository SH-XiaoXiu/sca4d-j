package com.sca4d.core.spring.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sca4d.core.api.bootstrap.BootstrapFailurePolicy;
import com.sca4d.core.api.bootstrap.BootstrapPhase;
import com.sca4d.core.api.bootstrap.BootstrapStepCode;
import com.sca4d.core.api.error.CoreErrorCode;
import com.sca4d.core.api.error.exception.BusinessException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 验证 Seed 只创建缺失的条目，并按失败策略处理被业务规则拒绝的条目。 */
class SeedTest {

    private static final BootstrapStepCode CODE = new BootstrapStepCode("DATA:ITEMS");

    private final List<String> created = new ArrayList<>();

    @Test
    void createsOnlyMissingItemsAndNeverTouchesExistingOnes() throws Exception {
        NameSeed seed = new NameSeed(
                List.of("a", "b", "c"),
                Set.of("b"),
                Set.of(),
                BootstrapFailurePolicy.ABORT_STARTUP);

        seed.run();

        assertThat(created).containsExactly("a", "c");
        assertThat(seed.code()).isEqualTo(CODE);
        assertThat(seed.phase()).isEqualTo(BootstrapPhase.SEED);
    }

    @Test
    void abortsOnBusinessRejectionByDefault() {
        NameSeed seed = new NameSeed(
                List.of("a", "bad", "c"),
                Set.of(),
                Set.of("bad"),
                BootstrapFailurePolicy.ABORT_STARTUP);

        assertThatThrownBy(seed::run).isInstanceOf(BusinessException.class);
        assertThat(created).containsExactly("a");
    }

    @Test
    void skipsRejectedItemsWhenContinuingIsAllowed() throws Exception {
        NameSeed seed = new NameSeed(
                List.of("a", "bad", "c"),
                Set.of(),
                Set.of("bad"),
                BootstrapFailurePolicy.WARN_AND_CONTINUE);

        seed.run();

        assertThat(created).containsExactly("a", "c");
    }

    @Test
    void resumesAnIncompleteAggregateWithoutOverwritingExistingValues() throws Exception {
        Map<String, String> saved = new LinkedHashMap<>();
        saved.put("A", "管理员修改的值");
        Map<String, String> defaults = Map.of("A", "初始值", "B", "默认值");
        Seed<Map<String, String>> seed = new Seed<>(CODE) {
            @Override
            protected @NotNull List<@NotNull Map<String, String>> items() {
                return List.of(defaults);
            }

            @Override
            protected @NotNull String label(@NotNull Map<String, String> item) {
                return "OPTIONS";
            }

            @Override
            protected boolean exists(@NotNull Map<String, String> item) {
                return saved.keySet().containsAll(item.keySet());
            }

            @Override
            protected void create(@NotNull Map<String, String> item) {
                created.add(label(item));
                item.forEach(saved::putIfAbsent);
            }
        };

        seed.run();
        seed.run();

        assertThat(saved).containsExactlyInAnyOrderEntriesOf(Map.of("A", "管理员修改的值", "B", "默认值"));
        assertThat(created).containsExactly("OPTIONS");
    }

    @Test
    void rejectsDuplicateLabelsBeforeWritingAnyItem() {
        NameSeed seed = new NameSeed(
                List.of("first", "duplicate", "duplicate"),
                Set.of(),
                Set.of(),
                BootstrapFailurePolicy.WARN_AND_CONTINUE);

        assertThatThrownBy(seed::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DATA:ITEMS")
                .hasMessageContaining("duplicate");
        assertThat(created).isEmpty();
    }

    /** 条目是名称；已存在的名称不创建，被拒绝的名称抛出业务异常。 */
    private final class NameSeed extends Seed<String> {

        private final BootstrapFailurePolicy policy;

        private final List<String> items;

        private final Set<String> existing;

        private final Set<String> rejected;

        NameSeed(
                @NotNull List<String> items,
                @NotNull Set<String> existing,
                @NotNull Set<String> rejected,
                @NotNull BootstrapFailurePolicy policy) {
            super(CODE);
            this.items = items;
            this.existing = existing;
            this.rejected = rejected;
            this.policy = policy;
        }

        @Override
        public @NotNull BootstrapFailurePolicy failurePolicy() {
            return policy;
        }

        @Override
        protected @NotNull List<@NotNull String> items() {
            return items;
        }

        @Override
        protected @NotNull String label(@NotNull String item) {
            return item;
        }

        @Override
        protected boolean exists(@NotNull String item) {
            return existing.contains(item);
        }

        @Override
        protected void create(@NotNull String item) {
            if (rejected.contains(item)) {
                throw new BusinessException(CoreErrorCode.VALIDATION_FAILED);
            }
            created.add(item);
        }
    }
}
