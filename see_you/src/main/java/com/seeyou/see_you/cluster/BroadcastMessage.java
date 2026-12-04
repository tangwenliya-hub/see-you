package com.seeyou.see_you.cluster;

/**
 * 跨实例实时消息信封。
 *
 * <p>type 取值：sse / ws-admin / ws-user。
 * data 用 Object 承载，依赖 RedisTemplate 的 JSON 类型信息反序列化还原原类型。
 */
public class BroadcastMessage {

    private String senderId;
    private String type;
    private String userId;
    private String event;
    private Object data;

    public BroadcastMessage() {
    }

    public BroadcastMessage(String senderId, String type, String userId, String event, Object data) {
        this.senderId = senderId;
        this.type = type;
        this.userId = userId;
        this.event = event;
        this.data = data;
    }

    public String getSenderId() {
        return senderId;
    }

    public void setSenderId(String senderId) {
        this.senderId = senderId;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getEvent() {
        return event;
    }

    public void setEvent(String event) {
        this.event = event;
    }

    public Object getData() {
        return data;
    }

    public void setData(Object data) {
        this.data = data;
    }
}
