package com.sca4d.messaging.config;

import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.job.DirectJob;
import com.sca4d.core.api.job.JobKey;
import com.sca4d.core.api.messaging.EventHandler;
import com.sca4d.core.api.messaging.MessageBus;
import com.sca4d.core.api.messaging.MessageCodec;
import com.sca4d.core.api.messaging.MessageHandler;
import com.sca4d.core.api.name.code.TreeCode;
import com.sca4d.core.api.scheduling.IntervalSchedule;
import com.sca4d.core.api.scheduling.JobSchedule;
import com.sca4d.core.api.scheduling.MisfirePolicy;
import com.sca4d.core.api.scheduling.OverlapPolicy;
import com.sca4d.core.api.scheduling.ScheduleKey;
import com.sca4d.core.spring.json.Sca4djJson;
import com.sca4d.core.spring.json.Sca4djMapper;
import com.sca4d.messaging.DefaultMessageBus;
import com.sca4d.messaging.HandlerBinding;
import com.sca4d.messaging.MessageEnvelopeCodec;
import com.sca4d.messaging.MessagePublisher;
import com.sca4d.messaging.outbox.MessageOutboxDispatcher;
import com.sca4d.messaging.outbox.MessageOutboxRepository;
import com.sca4d.messaging.outbox.OutboxCleanupTask;
import com.sca4d.messaging.outbox.mapper.OutboxMapper;
import org.jetbrains.annotations.NotNull;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;

/** 自动装配业务消息 Broker 拓扑、Consumer 容器、发布器和 Outbox 派发。 */
@AutoConfiguration
@MapperScan(basePackageClasses = OutboxMapper.class)
@EnableConfigurationProperties(MessagingProperties.class)
@EnableTransactionManagement
public class MessagingAutoConfiguration {

    /** 所有模块装配完成后校验消息声明，避免在构造总线时提前实例化业务服务。 */
    @Bean
    SmartInitializingSingleton messagingContracts(
            ObjectProvider<EventHandler<?>> events,
            ObjectProvider<MessageHandler<?>> handlers,
            List<MessageCodec<?>> codecs) {
        return () -> HandlerBinding.validate(
                events.orderedStream().toList(),
                handlers.orderedStream().toList(),
                codecs);
    }

    /** 创建 Messaging 模块自动配置。 */
    public MessagingAutoConfiguration() {
    }

    /** @return 与应用 JSON 配置隔离的业务消息信封编解码器 */
    @Bean
    MessageEnvelopeCodec messagingEnvelopeCodec(
            @Sca4djJson @NotNull Sca4djMapper objectMapper,
            @NotNull List<@NotNull MessageCodec<?>> messageCodecs) {
        return new MessageEnvelopeCodec(objectMapper, messageCodecs);
    }

    /** @return 读写 outbox 表的 MessageOutboxRepository */
    @Bean
    MessageOutboxRepository outboxRepository(@NotNull OutboxMapper mapper) {
        return new MessageOutboxRepository(mapper);
    }

    /** @return 支持立即发布、事务提交后发布和写入 Outbox 三种方式的 MessageBus */
    @Bean
    MessageBus messageBus(
            @NotNull IdGenerator ids,
            @NotNull MessageEnvelopeCodec codec,
            @NotNull MessagePublisher sender,
            @NotNull MessageOutboxRepository outbox,
            @NotNull Clock clock) {
        return new DefaultMessageBus(ids, codec, sender, outbox, clock);
    }

    /** @return 负责租约领取、发布结果写回和 SENT 清理的 Outbox 任务 */
    @Bean
    MessageOutboxDispatcher outboxDispatcher(
            @NotNull MessageOutboxRepository repository,
            @NotNull MessagePublisher sender,
            @NotNull PlatformTransactionManager transactionManager,
            @NotNull MessagingProperties properties,
            @NotNull Clock clock) {
        return new MessageOutboxDispatcher(
                repository,
                sender,
                new TransactionTemplate(transactionManager),
                properties,
                clock);
    }

    /**
     * 创建执行一次过期 SENT 记录清理的后台任务。
     *
     * @param dispatcher 按保留期分批删除 SENT 记录的 Outbox 派发器
     * @return 使用 MessageOutboxDispatcher 分批删除过期 SENT 记录的集群任务
     */
    @Bean
    OutboxCleanupTask outboxCleanupTask(@NotNull MessageOutboxDispatcher dispatcher) {
        return new OutboxCleanupTask(dispatcher);
    }

    /**
     * 创建定时触发 Outbox 清理 Job 的代码计划。
     *
     * @param job 每次触发时执行的 Outbox 清理 Job
     * @param properties 清理间隔配置
     * @return 按保留期清理间隔执行且不创建 Job Run 的计划
     */
    @Bean
    JobSchedule<Void, Void> outboxCleanupSchedule(
            @Qualifier("outboxCleanupJob") @NotNull DirectJob<Void, Void> job,
            @NotNull MessagingProperties properties) {
        return new JobSchedule<>(
                new ScheduleKey("MESSAGING/OUTBOX/CLEANUP"),
                1,
                job,
                null,
                new IntervalSchedule(properties.getCleanupInterval(), properties.getCleanupInterval()),
                MisfirePolicy.FIRE_ONCE_NOW,
                OverlapPolicy.SKIP_IF_RUNNING);
    }

    @Bean
    DirectJob<Void, Void> outboxCleanupJob(@NotNull OutboxCleanupTask task) {
        return DirectJob.unrecorded(
                new JobKey("MESSAGING/OUTBOX/CLEANUP"),
                1,
                TreeCode.ofColon("SCHEDULING:WORKER"),
                task::execute);
    }
}
