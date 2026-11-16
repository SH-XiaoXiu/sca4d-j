package com.sca4d.storage.file.scene;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.storage.FileErrorCode;
import com.sca4d.storage.file.scene.FileSceneTestSupport.ConfigurableRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

/** 验证场景注册表按编码取规则，并在启动时拒绝重复和不完整的规则。 */
class FileSceneRegistryTest {

    @Test
    @DisplayName("按场景编码取规则，未知场景申请时为 INVALID，读取已有文件时为 NOT_FOUND")
    void looksUpRulesByScene() {
        FileSceneRegistry registry = new FileSceneRegistry(
                List.of(new ConfigurableRule("avatar", true), new ConfigurableRule("cover", true)));

        assertThat(registry.rule("cover").scene()).isEqualTo("cover");
        assertThat(registry.rules()).extracting(FileSceneRule::scene).containsExactly("avatar", "cover");
        assertThatThrownBy(() -> registry.rule("missing"))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(FileErrorCode.INVALID));
        assertThatThrownBy(() -> registry.ruleOf("missing"))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception -> assertThat(exception.errorCode()).isEqualTo(FileErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("应用没有提供规则时注册表为空")
    void allowsNoRules() {
        assertThat(new FileSceneRegistry(List.of()).rules()).isEmpty();
    }

    @Test
    @DisplayName("场景编码重复或为空白时启动失败")
    void rejectsDuplicateAndBlankScenes() {
        assertThatThrownBy(
                () -> new FileSceneRegistry(
                        List.of(new ConfigurableRule("avatar", true), new ConfigurableRule("avatar", false))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("avatar");
        assertThatThrownBy(() -> new FileSceneRegistry(List.of(new ConfigurableRule(" ", true))))
                .isInstanceOf(IllegalStateException.class);
    }
}
