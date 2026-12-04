package com.seeyou.see_you.concurrent;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

/** 统计缓存的门面：Redis 优先，失败时回退本地缓存，业务无感 */
@Slf4j
@Component
public class CompositeStatCacheStore implements StatCacheStore {

    @Autowired
    @Qualifier("localStatCacheStore")
    private StatCacheStore local;

    @Autowired
    @Qualifier("redisStatCacheStore")
    private StatCacheStore redis;

    @Autowired
    private RedisSwitch redisSwitch;

    private final AtomicBoolean warned = new AtomicBoolean(false);

    @Override
    public CacheValue get(String key) {
        if (redisSwitch.isEnabled()) {
            try {
                return redis.get(key);
            } catch (Exception e) {
                warn("读取 Redis 统计缓存失败", e);
            }
        }
        return local.get(key);
    }

    @Override
    public void put(String key, CacheValue value, long ttlMs) {
        if (redisSwitch.isEnabled()) {
            try {
                redis.put(key, value, ttlMs);
                return;
            } catch (Exception e) {
                warn("写入 Redis 统计缓存失败", e);
            }
        }
        local.put(key, value, ttlMs);
    }

    @Override
    public void clear() {
        // 两处都要清：Redis 故障时写进本地缓存的旧值不能留着。
        local.clear();
        if (redisSwitch.isEnabled()) {
            try {
                redis.clear();
            } catch (Exception e) {
                warn("清理 Redis 统计缓存失败", e);
            }
        }
    }

    private void warn(String message, Exception e) {
        if (warned.compareAndSet(false, true)) {
            log.warn("[统计缓存] {}，已回退到进程内缓存（后续告警抑制）", message, e);
        }
    }
}
