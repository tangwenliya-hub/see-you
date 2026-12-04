#!/usr/bin/env node
/**
 * 绪见 · 轻量 HTTP 压测脚本（只依赖 Node 内置模块，无需 npm install）
 *
 * 用法示例：
 *   node scripts/bench.mjs --url http://127.0.0.1:8099 --path /statistics/emotion --duration 10 --concurrency 20
 *   node scripts/bench.mjs --url http://127.0.0.1:8099 --path /user/login --method POST \
 *        --body '{"username":"test","password":"123456","captchaKey":"x","captchaCode":"x"}' \
 *        --concurrency 10 --duration 10 --allow-status 429
 *
 * 注意：
 *  1. 压业务性能前请临时关闭限流（app.rate-limit.enabled=false）或调高阈值，
 *     否则 429 会污染 P95 / QPS 数据；限流是否生效要单独用 --allow-status 429 验证。
 *  2. 本脚本造的只是 HTTP 压力，不造数据；造数请用 scripts/seed_demo.mjs，压完记得清理。
 *  3. 结果含 P50/P95/P99、QPS、错误数和状态码分布，可直接贴进论文的压测章节。
 *  4. 在 Git Bash / MSYS 下 --path 以 / 开头会被自动改写成 Windows 路径，
 *     命令前请加 MSYS_NO_PATHCONV=1，否则会把 /statistics/emotion 变成 C:/.../statistics/emotion。
 */
import http from 'node:http';
import https from 'node:https';
import { hrtime } from 'node:process';

const DEFAULTS = {
  url: 'http://127.0.0.1:8081',
  path: '/statistics/emotion',
  method: 'GET',
  concurrency: 20,
  duration: 10,
  warmup: 0,
  timeout: 10000,
  token: '',
  body: '',
  headers: [],
  allowStatus: [],
  json: false
};

function usage() {
  console.log(`用法: node scripts/bench.mjs [选项]
  --url URL          服务根地址，默认 ${DEFAULTS.url}
  --path PATH        请求路径，默认 ${DEFAULTS.path}
  --method METHOD    HTTP 方法，默认 GET
  --concurrency N    并发数，默认 ${DEFAULTS.concurrency}
  --duration SEC     压测秒数，默认 ${DEFAULTS.duration}
  --warmup SEC       预热秒数（不计入统计），默认 0
  --timeout MS       单请求超时，默认 ${DEFAULTS.timeout}
  --token TOKEN      自动加 Authorization: Bearer TOKEN
  --header 'K: V'     追加请求头，可重复
  --body JSON        POST/PUT 请求体
  --allow-status N   把该状态码视为成功，可重复（如 429）
  --json             以 JSON 输出结果
  --help             显示帮助`);
}

function parseArgs(argv) {
  const out = { ...DEFAULTS, headers: [], allowStatus: [] };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--help' || a === '-h') { usage(); process.exit(0); }
    if (!a.startsWith('--')) continue;
    const key = a.slice(2).replace(/-([a-z])/g, (_, c) => c.toUpperCase());
    const value = argv[++i];
    if (value === undefined) throw new Error(`选项 --${key} 缺少值`);
    if (key === 'header') out.headers.push(value);
    else if (key === 'allowStatus') out.allowStatus.push(Number(value));
    else if (['concurrency', 'duration', 'warmup', 'timeout'].includes(key)) out[key] = Number(value);
    else if (key in out) out[key] = value;
    else throw new Error(`未知选项 --${key}`);
  }
  if (!Number.isInteger(out.concurrency) || out.concurrency < 1) throw new Error('concurrency 必须是正整数');
  if (!(out.duration > 0) || !(out.warmup >= 0)) throw new Error('duration 必须大于 0，warmup 不能为负数');
  return out;
}

function percentile(sorted, ratio) {
  if (!sorted.length) return 0;
  const index = Math.max(0, Math.ceil(sorted.length * ratio) - 1);
  return Number(sorted[index].toFixed(2));
}

async function main() {
  const cfg = parseArgs(process.argv.slice(2));
  const target = new URL(cfg.path, cfg.url.endsWith('/') ? cfg.url : cfg.url + '/');
  const transport = target.protocol === 'https:' ? https : http;
  const agent = new transport.Agent({ keepAlive: true, maxSockets: cfg.concurrency, maxFreeSockets: cfg.concurrency });

  const headers = { 'user-agent': 'xujian-bench/1.0', ...Object.fromEntries(cfg.headers.map(h => {
    const at = h.indexOf(':');
    if (at <= 0) throw new Error(`请求头格式错误: ${h}`);
    return [h.slice(0, at).trim(), h.slice(at + 1).trim()];
  })) };
  if (cfg.token) headers.authorization = `Bearer ${cfg.token}`;
  if (cfg.body && !Object.keys(headers).some(k => k.toLowerCase() === 'content-type')) {
    headers['content-type'] = 'application/json';
  }

  const requestOnce = () => new Promise((resolve, reject) => {
    const req = transport.request(target, { method: cfg.method, headers, agent }, res => {
      res.resume();
      res.on('end', () => resolve(res.statusCode));
    });
    req.setTimeout(cfg.timeout, () => req.destroy(new Error('请求超时')));
    req.on('error', reject);
    if (cfg.body) req.write(cfg.body);
    req.end();
  });

  async function phase(seconds, record) {
    const deadline = Date.now() + seconds * 1000;
    const latencies = [];
    const statuses = new Map();
    let errors = 0;
    let firstError = '';

    async function worker() {
      while (Date.now() < deadline) {
        const start = hrtime.bigint();
        try {
          const status = await requestOnce();
          if (!record) continue;
          latencies.push(Number(hrtime.bigint() - start) / 1e6);
          statuses.set(status, (statuses.get(status) || 0) + 1);
        } catch (e) {
          if (!record) continue;
          errors++;
          if (!firstError) firstError = e.message;
        }
      }
    }
    await Promise.all(Array.from({ length: cfg.concurrency }, () => worker()));
    return { latencies, statuses, errors, firstError };
  }

  if (cfg.warmup > 0) await phase(cfg.warmup, false);
  const started = Date.now();
  const r = await phase(cfg.duration, true);
  const elapsed = (Date.now() - started) / 1000;
  const sorted = r.latencies.sort((a, b) => a - b);
  const total = sorted.length + r.errors;
  const allowed = new Set(cfg.allowStatus);
  const failedStatuses = [...r.statuses].filter(([s]) => s < 200 || s >= 300 ? !allowed.has(s) : false);
  const failed = r.errors + failedStatuses.reduce((n, [, c]) => n + c, 0);
  const summary = {
    target: `${cfg.method} ${target}`,
    concurrency: cfg.concurrency,
    durationSec: Number(elapsed.toFixed(2)),
    totalRequests: total,
    qps: Number((total / elapsed).toFixed(2)),
    success: total - failed,
    failed,
    networkErrors: r.errors,
    firstError: r.firstError,
    latencyMs: {
      p50: percentile(sorted, 0.5),
      p95: percentile(sorted, 0.95),
      p99: percentile(sorted, 0.99),
      max: percentile(sorted, 1)
    },
    statusCodes: Object.fromEntries([...r.statuses].sort((a, b) => a[0] - b[0]))
  };

  if (cfg.json) {
    console.log(JSON.stringify(summary, null, 2));
  } else {
    console.log(`目标: ${summary.target}`);
    console.log(`并发: ${summary.concurrency}  时长: ${summary.durationSec}s  总请求: ${summary.totalRequests}`);
    console.log(`QPS: ${summary.qps}  成功: ${summary.success}  失败: ${summary.failed}`);
    console.log(`延迟 ms: P50 ${summary.latencyMs.p50}  P95 ${summary.latencyMs.p95}  P99 ${summary.latencyMs.p99}  Max ${summary.latencyMs.max}`);
    console.log(`状态码: ${Object.entries(summary.statusCodes).map(([s, c]) => `${s}=${c}`).join('  ') || '无'}`);
    if (summary.firstError) console.log(`首个网络错误: ${summary.firstError}`);
  }
  agent.destroy();
}

main().catch(e => { console.error(`压测失败: ${e.message}`); process.exitCode = 1; });
