package com.seeyou.see_you.cluster;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 当前 JVM 实例的唯一标识。
 *
 * <p>Redis Pub/Sub 的消息会广播给所有实例（包括发布者自己），
 * 带上 instanceId 后订阅端可以跳过自己发的消息，避免重复推送。
 */
@Component
public class InstanceId {

    private final String id = UUID.randomUUID().toString();

    public String getId() {
        return id;
    }
}
