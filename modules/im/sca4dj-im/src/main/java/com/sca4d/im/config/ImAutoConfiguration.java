package com.sca4d.im.config;

import com.sca4d.core.api.id.IdGenerator;
import com.sca4d.core.api.webrealtime.WebRealtimePublisher;
import com.sca4d.core.spring.json.Sca4djJson;
import com.sca4d.core.spring.json.Sca4djMapper;
import com.sca4d.im.ConversationRepository;
import com.sca4d.im.ConversationService;
import com.sca4d.im.MessageService;
import com.sca4d.im.mapper.ConversationMapper;
import com.sca4d.im.mapper.ConversationMemberMapper;
import com.sca4d.im.mapper.ConversationPartyMapper;
import com.sca4d.im.mapper.MessageMapper;
import org.jetbrains.annotations.NotNull;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

/**
 * 自动装配 IM 的 Mapper、会话聚合仓储、会话服务和消息服务。
 *
 * <p>{@link WebRealtimePublisher} 可选：应用装配了 Web Realtime 时，消息服务在事务提交后推送新消息和已读事件；
 * 没有装配时只保存会话和消息，客户端按消息序号补拉。
 */
@AutoConfiguration
@MapperScan(basePackageClasses = ConversationMapper.class)
@EnableConfigurationProperties(ImProperties.class)
public class ImAutoConfiguration {

    /** 创建 IM 自动配置。 */
    public ImAutoConfiguration() {
    }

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

    @Bean
    MessageService imMessageService(
            @NotNull ConversationRepository repository,
            @NotNull ObjectProvider<WebRealtimePublisher> realtime,
            @NotNull IdGenerator ids,
            @NotNull Clock clock,
            @NotNull ImProperties properties) {
        return new MessageService(repository, realtime.getIfAvailable(), ids, clock, properties);
    }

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
