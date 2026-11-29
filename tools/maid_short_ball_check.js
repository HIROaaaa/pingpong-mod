'use strict';
/*
 * 女仆「近台球打出台」诊断脚本
 * =====================================================================
 * 复刻 MaidPingPongBehavior 里的两段关键代码：
 *   1) solveBallisticShot / simulate3DLanding —— 女仆的出球求解器
 *   2) 服务端真实积分（tickServer 自由飞行段）—— 球真正会怎么飞
 * 在「球离网近 / 球位低」的区段上扫一遍，看求解器给的解在真实物理里落在哪。
 *
 * 只复刻与落点相关的部分（重力 + 马格努斯 + 空气阻力 + 自旋衰减）；
 * 弹跳之后的表现不影响「第一跳是否出台」，所以不模拟弹跳。
 *
 * 用法:
 *   node tools/maid_short_ball_check.js           # 现状 vs 修复后对比
 *   node tools/maid_short_ball_check.js --detail  # 打近台区逐条明细
 */

const GRAVITY = 0.025;
const DRAG_LINEAR = 0.010;
const DRAG_QUADRATIC = 0.022;
const MAGNUS = 0.0075;
const SPIN_DECAY = 0.988;
const MAX_SPIN = 5.2;
const BALL_HALF = 0.10;          // 实体碰撞箱 0.20 → 半高
const NUDGE = 0.15;              // PADDLE_HIT_NUDGE
const LIFT = 0.05;               // PADDLE_HIT_LIFT
const TOP_Y = 0.75;              // 台面高度（局部坐标基准）
const NET_HEIGHT = 0.15;
const HALF_ALONG = 2.5;
const HALF_ACROSS = 1.5;
const TABLE_TOP = 0.0;           // 台面 y 归一化
const NET_TOP = NET_HEIGHT;

// ---------------- vec ----------------
const V = (x, y, z) => ({ x, y, z });
const add = (a, b) => V(a.x + b.x, a.y + b.y, a.z + b.z);
const mul = (a, s) => V(a.x * s, a.y * s, a.z * s);
const dot = (a, b) => a.x * b.x + a.y * b.y + a.z * b.z;
const cross = (a, b) => V(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x);
const len = a => Math.sqrt(dot(a, a));
const norm = a => { const l = len(a); return l < 1e-9 ? V(0, 0, 0) : mul(a, 1 / l); };
const lerp = (t, a, b) => a + t * (b - a);
const clamp = (v, a, b) => v < a ? a : (v > b ? b : v);
const UP = V(0, 1, 0);

// ---------------- physics ----------------
function applyAirDrag(v) {
  const speed = len(v);
  return mul(v, clamp(1 - (DRAG_LINEAR + DRAG_QUADRATIC * speed), 0.75, 1.0));
}
function magnusAcc(v, spin) { return mul(cross(spin, v), MAGNUS); }
function clampSpin(s) { const l = len(s); return l > MAX_SPIN ? mul(s, MAX_SPIN / l) : s; }
function decaySpin(s) { return clampSpin(mul(s, SPIN_DECAY)); }

// ---------------- 真实服务端积分 ----------------
/** kind: table(落在对方台内) | long(飞过对方端线) | net(下网) | short(落己方) */
function realFlight(startPos, startVel, startSpin) {
  let p = startPos, v = startVel, s = startSpin;
  for (let t = 0; t < 200; t++) {
    const prev = p;
    s = decaySpin(s);                                    // tickServer：先衰减自旋
    v = applyAirDrag(add(v, add(V(0, -GRAVITY, 0), magnusAcc(v, s))));
    p = add(p, v);

    const prevU = prev.x, curU = p.x;
    if (Math.abs(curU) < 0.22 && Math.abs(curU) < Math.abs(prevU)) {
      const denom = curU - prevU;
      const frac = Math.abs(denom) > 1e-6 ? clamp(-prevU / denom, 0, 1) : 1;
      const yAtNet = lerp(frac, prev.y, p.y);
      if (yAtNet <= NET_TOP + BALL_HALF) return { kind: 'net', u: curU, w: p.z, t };
    }
    if (v.y < 0 && p.y <= TABLE_TOP + BALL_HALF) {
      const denomY = prev.y - p.y;
      const frac = Math.abs(denomY) > 1e-6 ? clamp((prev.y - (TABLE_TOP + BALL_HALF)) / denomY, 0, 1) : 1;
      const hx = lerp(frac, prev.x, p.x), hz = lerp(frac, prev.z, p.z);
      const inside = Math.abs(hx) <= HALF_ALONG && Math.abs(hz) <= HALF_ACROSS;
      if (!inside) return { kind: hx < 0 ? 'short' : 'long', u: hx, w: hz, t };
      return { kind: hx < 0 ? 'short' : 'table', u: hx, w: hz, t };
    }
    if (p.y < TABLE_TOP - 2.0) return { kind: p.x > 0 ? 'long' : 'short', u: p.x, w: p.z, t };
  }
  return { kind: 'long', u: p.x, w: p.z, t: 199 };
}

// ---------------- 女仆求解器（逐行复刻 + 可配参数） ----------------
function simulate3DLanding(startPos, startVel, startSpin, minNetClearance) {
  let p = startPos, v = startVel, s = startSpin;
  const maxApexY = Math.max(startPos.y + 0.28, TABLE_TOP + 1.05);
  let crossedNet = p.x > 0.22;
  for (let t = 0; t < 160; t++) {
    const prev = p;
    v = applyAirDrag(add(v, add(V(0, -GRAVITY, 0), magnusAcc(v, s))));
    s = decaySpin(s);
    p = add(p, v);
    if (p.y > maxApexY) return null;
    const prevU = prev.x, curU = p.x;
    if (!crossedNet && curU >= -0.22) {
      const denom = curU - prevU;
      const frac = Math.abs(denom) > 1e-6 ? clamp(-prevU / denom, 0, 1) : 1;
      const yAtNet = lerp(frac, prev.y, p.y);
      if (yAtNet <= NET_TOP + minNetClearance) return null;
      if (curU >= 0.22) crossedNet = true;
    }
    if (crossedNet && p.y <= TABLE_TOP && v.y < 0) {
      const denomY = prev.y - p.y;
      const frac = Math.abs(denomY) > 1e-6 ? clamp((prev.y - TABLE_TOP) / denomY, 0, 1) : 1;
      return { u: lerp(frac, prev.x, p.x), w: lerp(frac, prev.z, p.z) };
    }
    if (p.y < TABLE_TOP - 1.5 || curU > HALF_ALONG + 1.0) return null;
  }
  return null;
}

const SCALES_OLD = [1.00, 1.12, 1.24, 1.38, 0.92, 0.84, 0.76, 0.68, 0.58];
const SCALES_NEW = [1.00, 1.12, 1.24, 1.38, 0.92, 0.84, 0.76, 0.68, 0.58,
                    0.48, 0.40, 0.33, 0.27, 0.22, 0.17, 0.14];

// 与 Java 侧常量保持一致：SEARCH_MIN_SPEED / SEARCH_MAX_DEG_CLOSE / SEARCH_MAX_DEG / CLOSE_BALL_U
const SEARCH_MIN_SPEED = 0.13;
const SEARCH_MAX_DEG_CLOSE = 72.0;
const SEARCH_MAX_DEG = 46.0;
const CLOSE_BALL_U = 1.35;

const CONFIG_OLD = { scales: SCALES_OLD, floor: 'legacy', closeAware: false, fallback: 'blind' };
const CONFIG_NEW = { scales: SCALES_NEW, floor: SEARCH_MIN_SPEED, closeAware: true, fallback: 'guaranteed' };

function beam(forward, rad, speed) {
  return V(forward.x * Math.cos(rad) * speed, Math.sin(rad) * speed, forward.z * Math.cos(rad) * speed);
}

function solveBallisticShot(ballPos, targetU, targetW, forward, spin,
                            desiredSpeed, minSpeedFloor, maxSpeedCap, isLoop, cfg) {
  const safeHalfU = HALF_ALONG - 0.14;
  const safeHalfW = HALF_ACROSS - 0.14;
  const smashMode = minSpeedFloor > 0.75;
  const floor = cfg.floor === 'legacy' ? Math.min(minSpeedFloor, 0.30) : cfg.floor;
  const ballToNet = -ballPos.x;               // 球（已 nudge）离网多远，女仆半台为正
  const closeToNet = ballToNet < CLOSE_BALL_U;
  const maxDeg = cfg.closeAware ? (smashMode ? SEARCH_MAX_DEG : (closeToNet ? SEARCH_MAX_DEG_CLOSE : SEARCH_MAX_DEG))
                                : SEARCH_MAX_DEG;
  let bestVel = null, bestErr = Infinity;
  const startDeg = smashMode ? -18.0 : (isLoop ? 2.0 : 5.5);
  const minNetClear = smashMode ? 0.05 : 0.11;

  for (let pass = 0; pass < 2; pass++) {
    const reqNetClear = pass === 0 ? minNetClear : 0.05;
    for (const scale of cfg.scales) {
      const speed = clamp(desiredSpeed * scale, floor, maxSpeedCap);
      for (let deg = startDeg; deg <= maxDeg; deg += 0.5) {
        const initVel = beam(forward, deg * Math.PI / 180, speed);
        const land = simulate3DLanding(ballPos, initVel, spin, reqNetClear);
        if (land === null) continue;
        if (land.u >= 0.20 && land.u <= safeHalfU && Math.abs(land.w) <= safeHalfW) {
          const du = land.u - targetU, dw = land.w - targetW;
          const err = du * du + dw * dw;
          if (err < bestErr) { bestErr = err; bestVel = initVel; }
        }
      }
      if (bestVel !== null && scale === 1.00) break;
    }
    if (bestVel !== null || minNetClear <= 0.05) break;
  }
  if (bestVel !== null) {
    return { vel: bestVel, solved: true, deg: Math.asin(bestVel.y / len(bestVel)) * 180 / Math.PI };
  }

  // ---- 兜底 ----
  if (cfg.fallback === 'blind') {
    return { vel: beam(forward, 22.0 * Math.PI / 180, 0.41), solved: false, deg: 22.0 };
  }
  // 保证上台（solveGuaranteedRallyShot 的镜像）：从慢到快、从平到陡找第一条真的落在台内的轨迹
  const aimU = clamp(targetU, 0.30, safeHalfU);
  let best = null, bestNear = Infinity;
  for (let speed = SEARCH_MIN_SPEED; speed <= Math.max(1.02, maxSpeedCap); speed += 0.02) {
    for (let deg = startDeg; deg <= maxDeg; deg += 1.0) {
      const v0 = beam(forward, deg * Math.PI / 180, speed);
      const land = simulate3DLanding(ballPos, v0, spin, 0.06);
      if (land === null) continue;
      if (land.u < 0.20 || land.u > safeHalfU || Math.abs(land.w) > safeHalfW) continue;
      const du = land.u - aimU, dw = land.w - targetW * 0.5;
      const err = du * du + dw * dw;
      if (err < bestNear) { bestNear = err; best = v0; }
      if (Math.abs(du) <= 0.30) {
        return { vel: v0, solved: false, guaranteed: true, deg: Math.asin(v0.y / len(v0)) * 180 / Math.PI };
      }
    }
    if (best !== null) break;
  }
  if (best !== null) {
    return { vel: best, solved: false, guaranteed: true, deg: Math.asin(best.y / len(best)) * 180 / Math.PI };
  }
  return { vel: beam(forward, 38.0 * Math.PI / 180, 0.22), solved: false, deg: 38.0 };
}

// ---------------- performHit 的速度窗口 ----------------
const DIFFS = {
  EASY:    { speedMul: 0.65, minPower: 0.14, maxPower: 0.28 },
  NORMAL:  { speedMul: 0.84, minPower: 0.30, maxPower: 0.48 },
  HARD:    { speedMul: 1.02, minPower: 0.48, maxPower: 0.72 },
  LUNATIC: { speedMul: 1.18, minPower: 0.65, maxPower: 0.95 },
  GODLIKE: { speedMul: 1.75, minPower: 0.95, maxPower: 1.00 },
};

function speedWindow(diffName, outsideTable, isPush, uBall) {
  const d = DIFFS[diffName];
  const power = (d.minPower + d.maxPower) / 2;
  const farScale = outsideTable <= 1.5 ? 1.0 : (1.0 + clamp((outsideTable - 1.5) * 0.135, 0, 0.75));
  const baseCap = diffName === 'GODLIKE' ? 0.94 : 0.64;
  const farMaxCap = outsideTable <= 1.5 ? baseCap : (baseCap + clamp((outsideTable - 1.5) * 0.145, 0, 0.65));
  let minSpd = (diffName === 'GODLIKE' ? 0.62 : 0.38) * (outsideTable > 1.5 ? Math.min(1.45, farScale) : 1.0);
  const maxSpd = (diffName === 'EASY' ? 0.43 : diffName === 'NORMAL' ? 0.50 : diffName === 'HARD' ? 0.58
    : diffName === 'LUNATIC' ? 0.64 : 0.94) * farScale;
  let rawSpeed = (0.39 + 0.10 * power) * d.speedMul * farScale;
  if (isPush) {
    rawSpeed *= (uBall < 1.3 ? 0.78 : 0.88);
    minSpd = uBall < 1.3 ? 0.29 : 0.35;
  }
  return { desiredSpeed: clamp(rawSpeed, minSpd, Math.min(farMaxCap, maxSpd)), minSpd, farMaxCap };
}

// ---------------- 单点评估 ----------------
function evaluate(uBall, h, diff, stroke, targetU, cfg, outsideTable = 0.45, sideSpin = 0) {
  const ballOrigin = V(-uBall, TOP_Y + h, 0);            // x = 朝对手方向
  const forward = V(1, 0, 0);
  const spinMag = stroke === 'loop' ? 4.6 : stroke === 'drive' ? 2.2 : -3.0;
  let spin = mul(norm(cross(UP, forward)), spinMag);
  if (sideSpin !== 0) spin = mul(UP, sideSpin);          // 纯侧旋（竖直轴 + 马格努斯横向）

  const w = speedWindow(diff, outsideTable, stroke === 'push', uBall);
  const preOrigin = add(add(ballOrigin, mul(forward, NUDGE)), V(0, LIFT, 0));
  const res = solveBallisticShot(preOrigin, targetU, 0, forward, spin,
    w.desiredSpeed, w.minSpd, w.farMaxCap, stroke === 'loop', cfg);
  const real = realFlight(add(add(ballOrigin, mul(norm(res.vel), NUDGE)), V(0, LIFT, 0)), res.vel, spin);
  return { uBall, h, diff, stroke, solved: res.solved, launchDeg: res.deg, speed: len(res.vel), ...real };
}

function stats(rows) {
  const g = { total: 0, solve: 0, table: 0, long: 0, net: 0, short: 0 };
  for (const r of rows) {
    g.total++;
    if (r.solved) g.solve++;
    g[r.kind] = (g[r.kind] || 0) + 1;
  }
  return g;
}

// ---------------- 主流程 ----------------
const detail = process.argv.indexOf('--detail') >= 0;
const CASES = [];
for (const diff of ['NORMAL', 'HARD', 'LUNATIC', 'GODLIKE']) {
  for (const stroke of ['push', 'drive', 'loop']) {
    for (const uBall of [0.30, 0.45, 0.60, 0.80, 1.10, 1.50, 2.00, 2.60]) {
      for (const h of [0.05, 0.20, 0.40, 0.70, 1.00]) {
        const targetU = stroke === 'push' ? 0.95 : (diff === 'GODLIKE' ? 2.10 : 1.75);
        CASES.push({ diff, stroke, uBall, h, targetU });
      }
    }
  }
}

const oldRows = CASES.map(c => evaluate(c.uBall, c.h, c.diff, c.stroke, c.targetU, CONFIG_OLD));
const newRows = CASES.map(c => evaluate(c.uBall, c.h, c.diff, c.stroke, c.targetU, CONFIG_NEW));

console.log('=== 现状 vs 修复后（每组 = 难度/击球 × uBall 0.30~2.60 × 高度 0.05~1.00）===');
console.log('难度/击球          现状出台率   修复后出台率   现状上台   修复后上台');
const keys = [...new Set(CASES.map(c => `${c.diff}/${c.stroke}`))];
let oldAll = 0, newAll = 0;
for (const k of keys) {
  const [d, s] = k.split('/');
  const o = stats(oldRows.filter(r => r.diff === d && r.stroke === s));
  const n = stats(newRows.filter(r => r.diff === d && r.stroke === s));
  oldAll += o.long; newAll += n.long;
  console.log(`${k.padEnd(16)} ${String(o.long).padStart(4)}/${o.total} ${((o.long / o.total) * 100).toFixed(0).padStart(4)}%   ${String(n.long).padStart(4)}/${n.total} ${((n.long / n.total) * 100).toFixed(0).padStart(4)}%      ${String(o.table).padStart(4)}         ${String(n.table).padStart(4)}`);
}
const so = stats(oldRows), sn = stats(newRows);
console.log(`合计            出台 ${so.long}/${so.total} (${((so.long / so.total) * 100).toFixed(1)}%)  →  ${sn.long}/${sn.total} (${((sn.long / sn.total) * 100).toFixed(1)}%)`);

console.log('');
console.log('=== 按离网距离看出台率（跨全部难度与击球类型）===');
console.log('uBall   现状出台/总  修复后出台/总');
for (const uBall of [0.30, 0.45, 0.60, 0.80, 1.10, 1.50, 2.00, 2.60]) {
  const o = stats(oldRows.filter(r => r.uBall === uBall));
  const n = stats(newRows.filter(r => r.uBall === uBall));
  console.log(`${uBall.toFixed(2).padStart(5)}   ${String(o.long).padStart(3)}/${o.total}       ${String(n.long).padStart(3)}/${n.total}`);
}

// 回归检查：女仆常规准备位在端线外（uBall ≈ 3.35），这一步不能被改坏
console.log('');
console.log('=== 回归：端线外常规球（uBall=3.35 / 2.60，h=0.35）现状 vs 修复后 ===');
console.log('难度     击球  uBall  现状(速度/仰角/落点)      修复后(速度/仰角/落点)');
for (const diff of ['EASY', 'NORMAL', 'HARD', 'LUNATIC', 'GODLIKE']) {
  for (const stroke of ['push', 'drive', 'loop']) {
    for (const uBall of [2.60, 3.35]) {
      const targetU = stroke === 'push' ? 0.95 : (diff === 'GODLIKE' ? 2.10 : 1.75);
      const o = evaluate(uBall, 0.35, diff, stroke, targetU, CONFIG_OLD);
      const n = evaluate(uBall, 0.35, diff, stroke, targetU, CONFIG_NEW);
      const fmt = r => `${r.speed.toFixed(2)}/${r.launchDeg.toFixed(0)}°/${r.kind === 'table' ? '台' : r.kind === 'long' ? '出' : r.kind}u=${r.u.toFixed(2)}`;
      const flag = Math.abs(o.speed - n.speed) > 0.02 ? '  ←差异' : '';
      console.log(`${diff.padEnd(8)} ${stroke.padEnd(5)} ${uBall.toFixed(2)}  ${fmt(o).padEnd(24)} ${fmt(n)}${flag}`);
    }
  }
}

// 极限近网扫描：uBall 0.25~0.40、球位 0~0.20 格高，含侧旋（侧旋让横向也变化），确认没有死角
console.log('');
console.log('=== 极限近网扫描（uBall 0.25~0.40 × h 0.00~0.20 × 上/下/侧旋）===');
let extremeTotal = 0, extremeLong = 0, extremeNet = 0, extremeTable = 0, extremeShort = 0;
const worst = [];
for (const diff of ['HARD', 'LUNATIC', 'GODLIKE']) {
  for (const stroke of ['push', 'drive', 'loop']) {
    for (let uBall = 0.25; uBall <= 0.4001; uBall += 0.05) {
      for (let h = 0.0; h <= 0.2001; h += 0.05) {
        for (const sideSpin of [0, 1.2, -1.2]) {
          const r = evaluate(uBall, h, diff, stroke, stroke === 'push' ? 0.95 : 1.90, CONFIG_NEW, 0.45, sideSpin);
          extremeTotal++;
          if (r.kind === 'long') { extremeLong++; worst.push(`${diff}/${stroke} u=${uBall.toFixed(2)} h=${h.toFixed(2)} side=${sideSpin} → u=${r.u.toFixed(2)}`); }
          else if (r.kind === 'net') extremeNet++;
          else if (r.kind === 'table') extremeTable++;
          else extremeShort++;
        }
      }
    }
  }
}
console.log(`总样本 ${extremeTotal}：上台 ${extremeTable} / 出台 ${extremeLong} / 下网 ${extremeNet} / 落己方 ${extremeShort}`);
for (const line of worst.slice(0, 12)) console.log('  ' + line);

if (detail) {
  console.log('');
  console.log('=== 近台明细（现状）===');
  for (const r of oldRows) {
    if (r.uBall > 0.80) continue;
    const kind = { table: '上台', long: '出台', net: '下网', short: '己方' }[r.kind];
    if (r.kind === 'table') continue;
    console.log(`${r.diff.padEnd(8)} ${r.stroke.padEnd(5)} u=${r.uBall.toFixed(2)} h=${r.h.toFixed(2)} ${r.solved ? '解 ' : '兜底'} v=${r.speed.toFixed(2)} deg=${r.launchDeg.toFixed(0)}° → ${kind}(u=${r.u.toFixed(2)})`);
  }
  console.log('');
  console.log('=== 近台明细（修复后）===');
  for (const r of newRows) {
    if (r.uBall > 0.80) continue;
    const kind = { table: '上台', long: '出台', net: '下网', short: '己方' }[r.kind];
    console.log(`${r.diff.padEnd(8)} ${r.stroke.padEnd(5)} u=${r.uBall.toFixed(2)} h=${r.h.toFixed(2)} ${r.solved ? '解 ' : '兜底'} v=${r.speed.toFixed(2)} deg=${r.launchDeg.toFixed(0)}° → ${kind}(u=${r.u.toFixed(2)})`);
  }
}
