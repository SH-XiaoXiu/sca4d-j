package com.sca4d.core.api.messaging;

import com.sca4d.core.api.message.Command;

/** 对一种命令负责的逻辑处理者，同一处理者的实例竞争消费。 */
public interface CommandHandler<C extends Command> extends MessageHandler<C> {
}
