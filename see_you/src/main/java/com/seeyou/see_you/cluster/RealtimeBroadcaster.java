package com.seeyou.see_you.cluster;

import com.seeyou.see_you.concurrent.RedisSwitch;
import com.seeyou.see_you.service.RiskSseHub;
import com.seeyou.see_you.websocket.FeedbackWebSocketHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 实时消息广播入口。
 *
 * <p>业务代码统一调用这里的 publish* 方法，不再直接操作本地连接表：
 * <ul>
 *   <li>Redis 关闭：等价于原来的本地推送；</li>
 *   <li>Redis 开启：发到 Pub/Sub 频道，所有实例（含自己）都收到，
 *       各自再推给连在自己身上的客户端；senderId 用来跳过自己，避免重复推送。</li>
 * </ul>
 */
@Slf4j
@Component
public class RealtimeBroadcaster {

    public static final String CHANNEL = "seeyou:realtime";

    private static final String TYPE_SSE = "sse";
    private static final String TYPE_WS_ADMIN = "ws-admin";
    private static final String TYPE_WS_USER = "ws-user";

    @Autowired
    private RedisSwitch redisSwitch;
    @Autowired
    private RedisTemplate<String, Object> redisTemplate;
    @Autowired
    private InstanceId instanceId;
    @Autowired
    private RiskSseHub sseHub;
    @Autowired
    private FeedbackWebSocketHandler wsHandler;

    private final AtomicBoolean warned = new AtomicBoolean(false);

    public void publishSse(String event, Object payload) {
        publish(new BroadcastMessage(instanceId.getId(), TYPE_SSE, null, event, payload));
    }

    public void publishWsAdmins(String type, Object data) {
        publish(new BroadcastMessage(instanceId.getId(), TYPE_WS_ADMIN, null, type, data));
    }

    public void publishWsUser(Long userId, String type, Object data) {
        if (userId == null) return;
        publish(new BroadcastMessage(instanceId.getId(), TYPE_WS_USER, String.valueOf(userId), type, data));
    }

    /** 订阅端收到消息后调用；自己发的消息直接丢弃 */
    public void receive(BroadcastMessage message) {
        if (message == null || instanceId.getId().equals(message.getSenderId())) return;
        deliverLocal(message);
    }

    private void publish(BroadcastMessage message) {
        if (!redisSwitch.isEnabled()) {
            deliverLocal(message);
            return;
        }
        try {
            redisTemplate.convertAndSend(CHANNEL, message);
        } catch (Exception e) {
            if (warned.compareAndSet(false, true)) {
                log.warn("[实时广播] Redis 发布失败，已退化为本地推送（后续告警抑制）", e);
            }
            deliverLocal(message);
        }
    }

    private void deliverLocal(BroadcastMessage message) {
        try {
            if (TYPE_SSE.equals(message.getType())) {
                sseHub.pushLocal(message.getEvent(), message.getData());
            } else if (TYPE_WS_ADMIN.equals(message.getType())) {
                wsHandler.sendToAdminsLocal(message.getEvent(), message.getData());
            } else if (TYPE_WS_USER.equals(message.getType())) {
                wsHandler.sendToUserLocal(Long.valueOf(message.getUserId()), message.getEvent(), message.getData());
            }
        } catch (Exception e) {
            log.warn("[实时广播] 本地投递失败, type={}", message.getType(), e);
        }
    }
}
