package com.seeyou.see_you.concurrent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Redis 功能总开关。
 *
 * <p>默认关闭，保证本地开发、CI 和答辩离线演示都不依赖外部服务。
 * 线上在 Railway / docker-compose 配 REDIS_ENABLED=true 即切换到集中式实现。
 */
@Component
public class RedisSwitch {

    @Value("${app.redis.enabled:false}")
    private boolean enabled;

    public boolean isEnabled() {
        return enabled;
    }
}
