package com.seeyou.see_you.concurrent;

/**
 * 滑动窗口限流的存储抽象。
 *
 * <p>限流规则（哪些接口、阈值多少）仍由 RateLimitInterceptor 管理，
 * 这里只负责回答「这个 key 在 windowMs 内还能不能放一个请求进来」。
 */
public interface RateLimitStore {

    /**
     * @param key      调用方拼好的维度键（真实 IP + 接口组）
     * @param limit    窗口内允许的最大次数
     * @param windowMs 窗口长度，毫秒
     * @return true=放行并计数，false=超限
     */
    boolean allow(String key, long limit, long windowMs);
}
