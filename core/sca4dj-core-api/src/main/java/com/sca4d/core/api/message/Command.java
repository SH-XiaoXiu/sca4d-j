package com.sca4d.core.api.message;

/** 请求一个逻辑处理者执行的动作，同一处理者的多个实例竞争消费。 */
public interface Command extends Message {
}
