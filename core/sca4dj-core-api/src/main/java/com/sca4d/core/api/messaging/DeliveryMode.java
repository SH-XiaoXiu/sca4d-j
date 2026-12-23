package com.sca4d.core.api.messaging;

/** 指定同一消息的独立处理者数量。 */
public enum DeliveryMode {
    /** 必须注册一个逻辑处理者。 */
    SINGLE,
    /** 每个独立订阅者分别处理，允许没有订阅者。 */
    BROADCAST
}
