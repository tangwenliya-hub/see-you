package com.seeyou.see_you.concurrent;

/** 统计结果的缓存存储抽象（本地内存 / Redis 两种实现） */
public interface StatCacheStore {

    /** 命中且未过期才返回，否则返回 null */
    CacheValue get(String key);

    /** ttlMs 同时用于 Redis 过期时间和本地兜底的过期判断 */
    void put(String key, CacheValue value, long ttlMs);

    /** 后台增删改后主动失效全部统计缓存 */
    void clear();
}
