package com.seeyou.see_you.concurrent;

import jakarta.annotation.Resource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.UUID;

/**
 * Redis 集中式滑动窗口限流。
 *
 * <p>为什么用 Lua：限流是「清理旧记录 → 数数 → 判断 → 写入」四步，
 * 拆成多条 Redis 命令在并发下会出现竞态（同时放行 N 个请求）。
 * Lua 脚本在 Redis 里原子执行，多实例共用同一份计数，阈值不会被放大。
 *
 * <p>数据结构：ZSET，member 是 UUID（保证同一毫秒内多条记录不冲突），score 是时间戳；
 * 每次写入后设置 PEXPIRE，窗口内没有请求时 key 自动消失。
 */
@Component("redisRateLimitStore")
public class RedisRateLimitStore implements RateLimitStore {

    private static final String KEY_PREFIX = "seeyou:rate:";

    private static final DefaultRedisScript<Long> SCRIPT = new DefaultRedisScript<>(
            "local key = KEYS[1]\n" +
            "local limit = tonumber(ARGV[1])\n" +
            "local now = tonumber(ARGV[2])\n" +
            "local window = tonumber(ARGV[3])\n" +
            "redis.call('ZREMRANGEBYSCORE', key, 0, now - window)\n" +
            "if redis.call('ZCARD', key) >= limit then return 0 end\n" +
            "redis.call('ZADD', key, now, ARGV[4])\n" +
            "redis.call('PEXPIRE', key, window)\n" +
            "return 1",
            Long.class);

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Override
    public boolean allow(String key, long limit, long windowMs) {
        long now = System.currentTimeMillis();
        Object result = redisTemplate.execute(SCRIPT,
                Collections.singletonList(KEY_PREFIX + key),
                limit, now, windowMs, UUID.randomUUID().toString());
        return !Long.valueOf(0L).equals(result);
    }
}
