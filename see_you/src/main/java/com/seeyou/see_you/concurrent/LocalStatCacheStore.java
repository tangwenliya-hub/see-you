package com.seeyou.see_you.concurrent;

import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

/** 原 StatisticsController 的静态 Map 缓存，抽出来作为无 Redis 时的实现 */
@Component("localStatCacheStore")
public class LocalStatCacheStore implements StatCacheStore {

    private final ConcurrentHashMap<String, CacheValue> cache = new ConcurrentHashMap<>();

    @Override
    public CacheValue get(String key) {
        CacheValue value = cache.get(key);
        if (value == null) return null;
        if (value.getExpireAt() <= System.currentTimeMillis()) {
            cache.remove(key, value);
            return null;
        }
        return value;
    }

    @Override
    public void put(String key, CacheValue value, long ttlMs) {
        cache.put(key, value);
    }

    @Override
    public void clear() {
        cache.clear();
    }
}
