package com.sca4d.core.api.bootstrap;

import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.Code;
import com.sca4d.core.api.name.code.TreeCode;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * 标识一个 {@link BootstrapStep} 的固定编码，例如 {@code SETTING:ENVIRONMENT}。
 *
 * <p>首个节点是步骤所属的模块或功能域，后面的节点说明它处理的数据。编码至少有两个节点，
 * 不含通配节点，冒号格式不超过 64 字符。
 */
public final class BootstrapStepCode extends TreeCode {

    /** 编码文本在冒号格式下的最大长度。 */
    private static final int MAX_LENGTH = 64;

    /**
     * 解析冒号分隔的步骤编码文本。
     *
     * @param text 例如 {@code SETTING:ENVIRONMENT}
     * @throws IllegalArgumentException 文本不是冒号编码、少于两个节点、含通配节点或超过 64 字符时抛出
     */
    public BootstrapStepCode(@NotNull String text) {
        this(TreeCode.ofColon(text));
    }

    /**
     * 从已经校验的稳定编码构造步骤编码。
     *
     * @throws IllegalArgumentException 少于两个节点、含通配节点或超过 64 字符时抛出
     */
    public BootstrapStepCode(@NotNull Code code) {
        super(code);
        if (size() < 2 || hasNode(TreeCode.ofSegment("*")) || format(NameFormat.COLON).length() > MAX_LENGTH) {
            throw new IllegalArgumentException("BootstrapStepCode 必须是至少两个节点、最多 64 字符的固定编码: " + this);
        }
    }

    @Override
    protected @NotNull BootstrapStepCode withNodes(@NotNull List<String> nodes) {
        return new BootstrapStepCode(super.withNodes(nodes));
    }

    @Override
    public @NotNull BootstrapStepCode child(@NotNull String node) {
        return (BootstrapStepCode) super.child(node);
    }

    @Override
    public @NotNull BootstrapStepCode child(@NotNull TreeCode node) {
        return (BootstrapStepCode) super.child(node);
    }

    @Override
    public @NotNull BootstrapStepCode append(@NotNull Code code) {
        return (BootstrapStepCode) super.append(code);
    }
}
