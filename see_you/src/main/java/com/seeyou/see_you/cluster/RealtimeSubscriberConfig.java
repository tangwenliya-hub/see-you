package com.seeyou.see_you.cluster;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;

/**
 * Redis 开启时订阅实时消息频道，把消息投递到本实例的 SSE / WebSocket 连接。
 * Redis 关闭时整个容器不会创建，启动时不需要连接 Redis。
 */
@Slf4j
@Configuration
@ConditionalOnProperty(name = "app.redis.enabled", havingValue = "true")
public class RealtimeSubscriberConfig {

    @Bean
    public RedisMessageListenerContainer realtimeListenerContainer(
            RedisConnectionFactory connectionFactory,
            RealtimeBroadcaster broadcaster) {

        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);

        // 与 RedisConfig 中的 value serializer 保持一致，才能正确还原带类型信息的 JSON
        GenericJackson2JsonRedisSerializer serializer = new GenericJackson2JsonRedisSerializer();
        MessageListener listener = new MessageListener() {
            @Override
            public void onMessage(Message message, byte[] pattern) {
                try {
                    BroadcastMessage msg = (BroadcastMessage) serializer.deserialize(message.getBody());
                    broadcaster.receive(msg);
                } catch (Exception e) {
                    log.warn("[实时广播] 消息反序列化失败，已忽略", e);
                }
            }
        };
        container.addMessageListener(listener, new ChannelTopic(RealtimeBroadcaster.CHANNEL));
        return container;
    }
}
