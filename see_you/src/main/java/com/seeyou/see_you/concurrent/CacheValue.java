package com.seeyou.see_you.concurrent;

/**
 * 统计缓存的包装值：数据 + 绝对过期时间戳。
 *
 * <p>用一个具名 DTO 而不是 Object[]，是为了让 Redis 的 JSON 序列化能稳定还原类型；
 * Object[] 反序列化后会变成 List，取值时还要做兼容判断。
 */
public class CacheValue {

    private Object data;
    private long expireAt;

    public CacheValue() {
    }

    public CacheValue(Object data, long expireAt) {
        this.data = data;
        this.expireAt = expireAt;
    }

    public Object getData() {
        return data;
    }

    public void setData(Object data) {
        this.data = data;
    }

    public long getExpireAt() {
        return expireAt;
    }

    public void setExpireAt(long expireAt) {
        this.expireAt = expireAt;
    }
}
