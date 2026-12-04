package com.seeyou.see_you.concurrent;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 基于 Redis 的分布式锁（SET NX EX + Lua 安全释放）。
 *
 * <p>用途：多实例部署时防止定时任务重复执行。见 SenseScheduler 里的 5 个 cron。
 *
 * <p><b>失败策略</b>：Redis 不可用时 fail-open，回退到单机行为（不加锁直接执行）。
 * 这是刻意选择——定时任务漏跑比重复跑更糟（预警扫描、隐私清理不能因为 Redis 抖动而跳过）。
 * 代价是 Redis 故障期间多实例仍可能重复执行，日志会告警。
 */
@Slf4j
@Component
public class RedisLockService {

    private static final String KEY_PREFIX = "seeyou:lock:";

    /** 先比对 value 再删除，防止 A 实例的锁过期后被 B 实例持有时误删 */
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private RedisSwitch redisSwitch;

    private final AtomicBoolean warned = new AtomicBoolean(false);

    /** 尝试加锁；返回 false 表示已有其他实例持有，调用方应直接跳过本次任务 */
    public boolean tryLock(String name, String token, long expireSeconds) {
        if (!redisSwitch.isEnabled()) return true;
        try {
            Boolean ok = redisTemplate.opsForValue()
                    .setIfAbsent(KEY_PREFIX + name, token, Duration.ofSeconds(expireSeconds));
            return Boolean.TRUE.equals(ok);
        } catch (Exception e) {
            warn("获取分布式锁失败，已回退为本地执行", e);
            return true;
        }
    }

    /** 释放锁；无论加锁是否成功都可安全调用（脚本内部会校验 token） */
    public void unlock(String name, String token) {
        if (!redisSwitch.isEnabled()) return;
        try {
            redisTemplate.execute(UNLOCK_SCRIPT, Collections.singletonList(KEY_PREFIX + name), token);
        } catch (Exception e) {
            warn("释放分布式锁失败", e);
        }
    }

    private void warn(String message, Exception e) {
        if (warned.compareAndSet(false, true)) {
            log.warn("[Redis锁] {}（后续同类告警抑制）", message, e);
        }
    }
}
