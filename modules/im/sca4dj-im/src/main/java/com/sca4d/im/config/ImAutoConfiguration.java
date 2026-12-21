package com.sca4d.im.config;

import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.job.DirectJob;
import com.sca4d.core.api.job.JobExecutor;
import com.sca4d.core.api.scheduling.IntervalSchedule;
import com.sca4d.core.api.scheduling.JobSchedule;
import com.sca4d.core.api.scheduling.JobScheduler;
import com.sca4d.core.api.scheduling.MisfirePolicy;
import com.sca4d.core.api.scheduling.OverlapPolicy;
import com.sca4d.core.api.scheduling.ScheduleKey;
import com.sca4d.core.api.storage.FileStorage;
import com.sca4d.core.api.webrealtime.WebRealtimePublisher;
import com.sca4d.core.spring.json.Sca4djJson;
import com.sca4d.core.spring.json.Sca4djMapper;
import com.sca4d.im.ConversationRepository;
import com.sca4d.im.ConversationService;
import com.sca4d.im.MessageArchive;
import com.sca4d.im.MessageArchiveJob;
import com.sca4d.im.MessageService;
import com.sca4d.im.mapper.ArchiveMapper;
import com.sca4d.im.mapper.ConversationMapper;
import com.sca4d.im.mapper.ConversationMemberMapper;
import com.sca4d.im.mapper.ConversationPartyMapper;
import com.sca4d.im.mapper.MessageMapper;
import org.jetbrains.annotations.NotNull;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;

/**
 * 自动装配 IM 的 Mapper、会话聚合仓储、会话服务和消息服务。
 *
 * <p>IM 强制依赖 {@link WebRealtimePublisher}，消息服务在事务提交后推送新消息和已读事件。
 */
@AutoConfiguration
@MapperScan(basePackageClasses = ConversationMapper.class)
@EnableConfigurationProperties(ImProperties.class)
public class ImAutoConfiguration {

    /**
     * 创建按数据库水位分段归档消息的服务。
     *
     * @param mapper 归档段和水位的持久化入口
     * @param storage 写入和读取归档对象的私有文件存储
     * @param clock 归档截止时间和段创建时间使用的时钟
     * @param json 归档 JSON 编解码器
     * @param properties IM 归档配置
     * @param manager 主数据库事务管理器
     * @return 归档服务
     * @throws IllegalArgumentException 归档配置无效或容器与存储默认容器不一致时抛出
     */
    @Bean
    @ConditionalOnProperty(name = "sca4dj.im.archive.enabled", havingValue = "true")
    MessageArchive imArchive(
            @NotNull ArchiveMapper mapper,
            @NotNull FileStorage storage,
            @NotNull Clock clock,
            @Sca4djJson @NotNull Sca4djMapper json,
            @NotNull ImProperties properties,
            @NotNull PlatformTransactionManager manager) {
        return new MessageArchive(mapper, storage, clock, json, properties, manager);
    }

    /**
     * 创建由全部在线 Job worker 各自领取归档分段的无记录 Job。
     *
     * @param archive 归档服务
     * @return 使用 {@code JobTarget.all(...)} 的无记录归档 Job
     */
    @Bean
    @ConditionalOnProperty(name = "sca4dj.im.archive.enabled", havingValue = "true")
    DirectJob<Void, Void> imArchiveJob(@NotNull MessageArchive archive) {
        return new MessageArchiveJob(archive);
    }

    /**
     * 按归档扫描间隔触发 JobTarget.all 任务。
     *
     * @param job 归档 Job
     * @param properties IM 归档扫描间隔配置
     * @return 不保存运行记录、按固定间隔触发的 JobSchedule
     */
    @Bean
    @ConditionalOnProperty(name = "sca4dj.im.archive.enabled", havingValue = "true")
    JobSchedule<Void, Void> imArchiveSchedule(
            @Qualifier("imArchiveJob") @NotNull DirectJob<Void, Void> job,
            @NotNull ImProperties properties) {
        return new JobSchedule<>(
                new ScheduleKey("IM/ARCHIVE"),
                1,
                job,
                null,
                new IntervalSchedule(properties.getArchive().getInterval(), Duration.ZERO),
                MisfirePolicy.FIRE_ONCE_NOW,
                OverlapPolicy.SKIP_IF_RUNNING);
    }

    /**
     * 启用归档时检查 Job 执行器和调度器都已装配，避免只登记计划而永不执行。
     *
     * @param executors 当前容器中的 JobExecutor
     * @param schedulers 当前容器中的 JobScheduler
     * @return 容器初始化完成后执行基础设施校验的回调
     * @throws IllegalStateException 缺少任一执行基础设施时在容器初始化阶段抛出
     */
    @Bean
    @ConditionalOnProperty(name = "sca4dj.im.archive.enabled", havingValue = "true")
    SmartInitializingSingleton imArchiveRequirements(
            @NotNull ObjectProvider<JobExecutor> executors,
            @NotNull ObjectProvider<JobScheduler> schedulers) {
        return () -> {
            if (executors.stream().findAny().isEmpty() || schedulers.stream().findAny().isEmpty()) {
                throw new IllegalStateException("sca4dj.im.archive.enabled 需要 JobExecutor 和 JobScheduler");
            }
        };
    }

    /** 创建 IM 自动配置。 */
    public ImAutoConfiguration() {
    }

    /**
     * 创建 IM 会话聚合仓储。
     *
     * @param conversations 会话行和序号 Mapper
     * @param parties 参与方状态 Mapper
     * @param members 成员槽位和已读状态 Mapper
     * @param messages 消息内容和已读位图 Mapper
     * @param ids 生成参与方和成员标识的 ID 生成器
     * @param json 消息内容 JSON 映射器
     * @return 隐藏 Mapper、消息 JSON 和 ID 生成细节的仓储
     */
    @Bean
    ConversationRepository imConversationRepository(
            @NotNull ConversationMapper conversations,
            @NotNull ConversationPartyMapper parties,
            @NotNull ConversationMemberMapper members,
            @NotNull MessageMapper messages,
            @NotNull IdGenerator ids,
            @Sca4djJson @NotNull Sca4djMapper json) {
        return new ConversationRepository(conversations, parties, members, messages, ids, json);
    }

    /**
     * 创建消息服务。
     *
     * @param repository IM 会话聚合仓储
     * @param realtime 强制的提交后实时发布器
     * @param ids 生成消息标识的 ID 生成器
     * @param clock 提供消息接收和已读时间的时钟
     * @param properties 消息内容和分页配置
     * @param archives 归档服务提供器；归档关闭时为空
     * @return 使用构造注入的消息服务
     */
    @Bean
    MessageService imMessageService(
            @NotNull ConversationRepository repository,
            @NotNull WebRealtimePublisher realtime,
            @NotNull IdGenerator ids,
            @NotNull Clock clock,
            @NotNull ImProperties properties,
            @NotNull ObjectProvider<MessageArchive> archives) {
        return new MessageService(repository, realtime, ids, clock, properties, archives.getIfAvailable());
    }

    /**
     * 创建会话服务。
     *
     * @param repository IM 会话聚合仓储
     * @param messages 消息写入和已读服务
     * @param ids 生成会话标识的 ID 生成器
     * @param clock 提供会话隐藏时间的时钟
     * @param properties 会话分页配置
     * @return 打开、读取、隐藏和未读汇总服务
     */
    @Bean
    ConversationService imConversationService(
            @NotNull ConversationRepository repository,
            @NotNull MessageService messages,
            @NotNull IdGenerator ids,
            @NotNull Clock clock,
            @NotNull ImProperties properties) {
        return new ConversationService(repository, messages, ids, clock, properties);
    }
}
