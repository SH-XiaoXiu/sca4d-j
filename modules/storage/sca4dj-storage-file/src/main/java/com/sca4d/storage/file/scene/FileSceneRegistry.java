package com.sca4d.storage.file.scene;

import com.sca4d.core.api.error.exception.BusinessException;
import com.sca4d.core.api.storage.FileErrorCode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 汇总应用提供的全部 {@link FileSceneRule}，是按场景编码查规则的唯一位置。
 * 启动时要求场景编码互不相同，重复时应用启动失败；应用没有提供任何规则时注册表为空。
 */
public class FileSceneRegistry {

    private static final Logger LOG = LoggerFactory.getLogger(FileSceneRegistry.class);

    private final @NotNull Map<String, FileSceneRule> rules = new LinkedHashMap<>();

    /**
     * 收集并核对全部场景规则。
     *
     * @param all 应用提供的全部场景规则，按声明顺序
     * @throws IllegalStateException 场景编码为空、过长或重复时抛出，消息列出涉及的场景
     */
    public FileSceneRegistry(@NotNull List<@NotNull FileSceneRule> all) {
        List<String> duplicated = new ArrayList<>();
        for (FileSceneRule rule : Objects.requireNonNull(all, "文件场景规则不能为空")) {
            String scene = rule.scene();
            if (scene.isBlank() || scene.length() > 64 || !scene.equals(scene.strip())) {
                throw new IllegalStateException("文件场景编码必须是 1 到 64 个字符且不含首尾空白: " + scene);
            }
            if (rule.maxBytes() <= 0 || rule.contentTypes().isEmpty()) {
                throw new IllegalStateException("文件场景必须声明正数的大小上限和至少一种媒体类型: " + scene);
            }
            if (rules.putIfAbsent(scene, rule) != null) {
                duplicated.add(scene);
            }
        }
        if (!duplicated.isEmpty()) {
            throw new IllegalStateException("文件场景规则重复 | 重复=" + duplicated);
        }
        LOG.debug("文件场景规则已登记 | count={}", rules.size());
    }

    /**
     * 取场景的规则。
     *
     * @param scene 场景编码
     * @return 该场景唯一的规则
     * @throws BusinessException 场景没有规则时抛出 {@link FileErrorCode#INVALID}
     */
    public @NotNull FileSceneRule rule(@NotNull String scene) {
        FileSceneRule rule = rules.get(Objects.requireNonNull(scene, "文件场景不能为空"));
        if (rule == null) {
            throw new BusinessException(FileErrorCode.INVALID);
        }
        return rule;
    }

    /**
     * 按文件记录里保存的用途场景取规则。
     *
     * @param scene 文件记录里的用途场景
     * @return 对应场景的规则
     * @throws BusinessException 场景没有规则（例如历史遗留的场景）时抛出 {@link FileErrorCode#NOT_FOUND}，
     *     调用方据此按「文件不存在」处理
     */
    public @NotNull FileSceneRule ruleOf(@NotNull String scene) {
        FileSceneRule rule = rules.get(Objects.requireNonNull(scene, "文件场景不能为空"));
        if (rule == null) {
            throw new BusinessException(FileErrorCode.NOT_FOUND);
        }
        return rule;
    }

    /** @return 按声明顺序排列的全部规则，没有规则时为空 */
    public @NotNull @Unmodifiable List<@NotNull FileSceneRule> rules() {
        return List.copyOf(rules.values());
    }
}
