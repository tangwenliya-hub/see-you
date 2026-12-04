package com.seeyou.see_you.config;

import com.seeyou.see_you.concurrent.RedisLockService;
import com.seeyou.see_you.service.RiskAlertService;
import com.seeyou.see_you.service.impl.SenseServiceImpl;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 无感记录与情绪预警的定时任务。
 *
 * 时间点的选择理由：
 *  · 20:00 生成推测 —— 大多数用户此时已结束一天的主要活动，行为特征相对完整；
 *  · 21:00 扫描预警 —— 晚间是情绪低谷的高发时段，此时提示更有价值；
 *  · 03:00 清理过期 —— 凌晨对线上影响最小。
 *
 * 集群部署：每个任务执行前先抢 Redis 分布式锁（REDIS_ENABLED=true 时生效），
 * 抢不到的实例直接跳过，避免多实例重复生成推测 / 重复清理数据。
 * 未开启 Redis 时退化为原来的单机行为。
 */
@Component
@EnableScheduling
public class SenseScheduler {

    private static final Logger log = LoggerFactory.getLogger(SenseScheduler.class);

    @Resource
    private SenseServiceImpl senseService;
    @Resource
    private RiskAlertService riskAlertService;
    @Resource
    private RedisLockService redisLockService;

    /**
     * 加锁执行定时任务。锁 5 分钟过期，足够覆盖扫描 / 清理耗时；
     * 用 UUID 作为 value，释放时由 Lua 校验，避免误删别的实例的锁。
     */
    private void runLocked(String taskName, Runnable task) {
        String token = UUID.randomUUID().toString();
        String lockName = "scheduler:" + taskName;
        if (!redisLockService.tryLock(lockName, token, 300)) {
            log.info("[定时任务] {} 已由其他实例执行，本次跳过", taskName);
            return;
        }
        try {
            task.run();
        } finally {
            redisLockService.unlock(lockName, token);
        }
    }

    /** 每天 20:00：为开启无感记录且当天还没写日记的用户生成推测 */
    @Scheduled(cron = "0 0 20 * * ?")
    public void generatePredictions() {
        runLocked("generatePredictions", () -> {
            try {
                senseService.generateForAll();
            } catch (Exception e) {
                log.warn("[无感记录] 定时推测生成失败", e);
            }
        });
    }

    /**
     * 每天 23:30：自动代记。
     * 20:00 只生成「候选」，用户不打开 App 就永远不落库，打卡照样断 ——
     * 这一步把当天有痕迹、又确实没写日记的用户的候选直接落成 source=3 的日记，
     * 这才是无感记录「不用每天打卡」的闭环。刻意排在 03:00 过期清理之前。
     */
    @Scheduled(cron = "0 30 23 * * ?")
    public void autoFillDiaries() {
        runLocked("autoFillDiaries", () -> {
            try {
                senseService.autoFillForAll();
            } catch (Exception e) {
                log.warn("[无感记录] 自动代记失败", e);
            }
        });
    }

    /** 每天 21:00：扫描近期有记录的用户，判定情绪风险（非医疗诊断） */
    @Scheduled(cron = "0 0 21 * * ?")
    public void scanRisk() {
        runLocked("scanRisk", () -> {
            try {
                int n = riskAlertService.scanAll();
                log.info("[情绪预警] 定时扫描完成，命中 {} 人", n);
            } catch (Exception e) {
                log.warn("[情绪预警] 定时扫描失败", e);
            }
        });
    }

    /** 每天 03:00：把过期未确认的推测候选置为「已过期」 */
    @Scheduled(cron = "0 0 3 * * ?")
    public void expirePredictions() {
        runLocked("expirePredictions", () -> {
            try {
                int n = senseService.expireOld();
                if (n > 0) log.info("[无感记录] 过期候选 {} 条", n);
            } catch (Exception e) {
                log.warn("[无感记录] 过期清理失败", e);
            }
        });
    }

    /** 每周日 04:00：清理超出保留期的行为数据（隐私合规要求） */
    @Scheduled(cron = "0 0 4 ? * SUN")
    public void cleanRetention() {
        runLocked("cleanRetention", () -> {
            try {
                int n = senseService.cleanRetention();
                if (n > 0) log.info("[无感记录] 保留期清理 {} 行", n);
            } catch (Exception e) {
                log.warn("[无感记录] 保留期清理失败", e);
            }
        });
    }
}
