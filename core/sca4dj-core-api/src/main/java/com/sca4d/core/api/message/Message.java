package com.sca4d.core.api.message;

import com.sca4d.core.api.name.code.TreeCode;
import org.jetbrains.annotations.NotNull;

/** 业务消息通过稳定编码和协议版本选择编解码器。 */
public interface Message {

    /** @return 跨部署保持稳定的消息编码 */
    @NotNull
    TreeCode code();

    /** @return 当前消息的正数协议版本 */
    int protocolVersion();
}
