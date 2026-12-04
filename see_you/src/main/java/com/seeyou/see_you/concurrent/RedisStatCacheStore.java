package com.seeyou.see_you.concurrent;

import jakarta.annotation.Resource;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Redis 统计缓存：多实例共享同一份结果，避免每个实例各自查一遍库。
 *
 * <p>失效时用 SCAN 而不是 KEYS：KEY 数量虽小（7 个统计接口），
 * 但 KEYS 会阻塞 Redis 主线程，属于明确要避开的写法。
 */
@Component("redisStatCacheStore")
public class RedisStatCacheStore implements StatCacheStore {

    private static final String KEY_PREFIX = "seeyou:stat:";

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Override
    public CacheValue get(String key) {
        Object value = redisTemplate.opsForValue().get(KEY_PREFIX + key);
        return value instanceof CacheValue ? (CacheValue) value : null;
    }

    @Override
    public void put(String key, CacheValue value, long ttlMs) {
        redisTemplate.opsForValue().set(KEY_PREFIX + key, value, Duration.ofMillis(ttlMs));
    }

    @Override
    public void clear() {
        List<String> keys = new ArrayList<>();
        try (Cursor<String> cursor = redisTemplate.scan(
                ScanOptions.scanOptions().match(KEY_PREFIX + "*").count(100).build())) {
            cursor.forEachRemaining(keys::add);
        }
        if (!keys.isEmpty()) redisTemplate.delete(keys);
    }
}
