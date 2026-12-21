package com.sca4d.core.spring.setting;

import com.sca4d.core.api.name.NameFormat;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.setting.value.SettingOwner;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/** Redis Pub/Sub 传输的设置来源缓存失效消息。 */
@SuppressWarnings("unused") // Jackson 通过无参构造器和 setter 反序列化 Pub/Sub 消息。
public final class SettingCacheInvalidationMessage {

    private String source;

    private String setting;

    private String ownerType;

    private String ownerId;

    /** Jackson 反序列化使用的空构造器。 */
    public SettingCacheInvalidationMessage() {
    }

    /** 创建包含来源、设置键和 owner 的失效消息。 */
    public SettingCacheInvalidationMessage(
            @NotNull TreeCode source,
            @NotNull TreeCode setting,
            @NotNull SettingOwner owner) {
        this.source = Objects.requireNonNull(source, "缓存来源不能为空").format(NameFormat.COLON);
        this.setting = Objects.requireNonNull(setting, "设置编码不能为空").format(NameFormat.COLON);
        SettingOwner checked = Objects.requireNonNull(owner, "设置 owner 不能为空");
        this.ownerType = checked.type().format(NameFormat.COLON);
        this.ownerId = checked.id();
    }

    /** @return 来源编码 */
    public String getSource() {
        return source;
    }

    /** @param source 来源编码 */
    public void setSource(String source) {
        this.source = source;
    }

    /** @return 设置编码 */
    public String getSetting() {
        return setting;
    }

    /** @param setting 设置编码 */
    public void setSetting(String setting) {
        this.setting = setting;
    }

    /** @return owner 类型编码 */
    public String getOwnerType() {
        return ownerType;
    }

    /** @param ownerType owner 类型编码 */
    public void setOwnerType(String ownerType) {
        this.ownerType = ownerType;
    }

    /** @return owner 标识 */
    public String getOwnerId() {
        return ownerId;
    }

    /** @param ownerId owner 标识 */
    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    /** 将消息恢复为设置来源缓存的逻辑键。 */
    @NotNull
    public TreeCode sourceCode() {
        return TreeCode.ofColon(require(source, "source"));
    }

    /** 将消息恢复为设置编码。 */
    @NotNull
    public TreeCode settingCode() {
        return TreeCode.ofColon(require(setting, "setting"));
    }

    /** 将消息恢复为设置 owner。 */
    @NotNull
    public SettingOwner owner() {
        return new SettingOwner(
                TreeCode.ofColon(require(ownerType, "ownerType")),
                require(ownerId, "ownerId"));
    }

    private static String require(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("缓存失效消息缺少 " + field);
        }
        return value;
    }
}
