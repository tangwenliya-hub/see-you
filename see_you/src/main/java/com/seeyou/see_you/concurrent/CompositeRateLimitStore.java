package com.seeyou.see_you.concurrent;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 按开关选择限流实现：Redis 可用走集中式，否则回退到进程内。
 *
 * <p>回退是有意的可用性设计：Redis 挂掉时宁可让限流退化成单机版，
 * 也不能让登录、注册、AI 这些主链路直接 500。日志只告警一次，避免刷屏。
 */
@Slf4j
@Component
public class CompositeRateLimitStore implements RateLimitStore {

    @Autowired
    @Qualifier("localRateLimitStore")
    private RateLimitStore local;

    @Autowired
    @Qualifier("redisRateLimitStore")
    private RateLimitStore redis;

    @Autowired
    private RedisSwitch redisSwitch;

    private final AtomicBoolean warned = new AtomicBoolean(false);

    @Override
    public boolean allow(String key, long limit, long windowMs) {
        if (redisSwitch.isEnabled()) {
            try {
                return redis.allow(key, limit, windowMs);
            } catch (Exception e) {
                if (warned.compareAndSet(false, true)) {
                    log.warn("[限流] Redis 不可用，已回退到进程内滑动窗口（后续告警抑制）", e);
                }
            }
        }
        return local.allow(key, limit, windowMs);
    }
}
