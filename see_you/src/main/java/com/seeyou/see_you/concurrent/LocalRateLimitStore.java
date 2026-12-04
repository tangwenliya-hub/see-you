package com.seeyou.see_you.concurrent;

import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 进程内滑动窗口（原 RateLimitInterceptor 的实现，抽出来作为 Redis 不可用时的回退）。
 *
 * <p>相比原实现补了定期清理：原先每个 IP+接口组一旦出现就永久留在 map 里，
 * 长跑进程会遇到内存缓慢增长；现在每分钟顺手清一次空窗口。
 */
@Component("localRateLimitStore")
public class LocalRateLimitStore implements RateLimitStore {

    private final ConcurrentHashMap<String, Deque<Long>> windows = new ConcurrentHashMap<>();
    private final AtomicLong lastCleanup = new AtomicLong(System.currentTimeMillis());

    @Override
    public boolean allow(String key, long limit, long windowMs) {
        long now = System.currentTimeMillis();
        cleanupIfNeeded(now, windowMs);
        Deque<Long> dq = windows.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (dq) {
            while (!dq.isEmpty() && now - dq.peekFirst() > windowMs) dq.pollFirst();
            if (dq.size() >= limit) return false;
            dq.addLast(now);
        }
        return true;
    }

    private void cleanupIfNeeded(long now, long windowMs) {
        long last = lastCleanup.get();
        if (now - last < windowMs) return;
        if (!lastCleanup.compareAndSet(last, now)) return;
        windows.forEach((key, dq) -> {
            synchronized (dq) {
                while (!dq.isEmpty() && now - dq.peekFirst() > windowMs) dq.pollFirst();
            }
            if (dq.isEmpty()) windows.remove(key, dq);
        });
    }
}
