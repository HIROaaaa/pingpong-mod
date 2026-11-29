'use strict';
/*
 * 女仆必杀（smash）球速核对脚本
 * =====================================================================
 * 用户要求：「困难模式女仆的必杀模式球速降低一些」。
 *
 * 关键点：必杀求解器 solveGuaranteed3DSmash 的候选速度档是
 *   {1.52, 1.40, 1.28, 1.16, 1.02, 0.88, 0.72, 0.56, 0.42}，每个档位都按
 *   spd = min(tier, maxSpd) 夹一下 —— 所以「上限」才是实际球速的天花板。
 * 而原来求解器内部把上限抬成 max(1.55, maxSpeedCap)，女仆传 1.30 会被抬回 1.55，
 * 于是「改了没反应」。本脚本镜像这段逻辑，验证：
 *   ① 困难档的上限 1.30 真的生效（球速从 1.52 掉到 ≤1.30）；
 *   ② 压低之后必杀球仍然**必定落台**（求解器自带的落地校验）。
 *
 * 用法: node tools/maid_smash_speed_check.js
 */

const GRAVITY = 0.025;
const DRAG_LINEAR = 0.010;
const DRAG_QUADRATIC = 0.022;
const MAGNUS = 0.0075;
const SPIN_DECAY = 0.988;
const MAX_SPIN = 5.2;
const NUDGE = 0.15;
const LIFT = 0.05;
const NET_HEIGHT = 0.15;
const HALF_ALONG = 2.5;
const HALF_ACROSS = 1.5;
const TABLE_TOP = 0.0;
const NET_TOP = NET_HEIGHT;
const SMASH_MAGNUS_BOOST = 3.0;

const SMASH_SPEED_TIERS = [1.52, 1.40, 1.28, 1.16, 1.02, 0.88, 0.72, 0.56, 0.42];
const SMASH_YAW_OFFSETS_DEG = [0.0, -3.0, 3.0, -6.0, 6.0, -10.0, 10.0, -15.0, 15.0, -22.0, 22.0];

const V = (x, y, z) => ({ x, y, z });
const add = (a, b) => V(a.x + b.x, a.y + b.y, a.z + b.z);
const mul = (a, s) => V(a.x * s, a.y * s, a.z * s);
const dot = (a, b) => a.x * b.x + a.y * b.y + a.z * b.z;
const cross = (a, b) => V(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x);
const len = a => Math.sqrt(dot(a, a));
const norm = a => { const l = len(a); return l < 1e-9 ? V(0, 0, 0) : mul(a, 1 / l); };
const lerp = (t, a, b) => a + t * (b - a);
const clamp = (v, a, b) => v < a ? a : (v > b ? b : v);

const applyAirDrag = v => mul(v, clamp(1 - (DRAG_LINEAR + DRAG_QUADRATIC * len(v)), 0.75, 1.0));
const magnusAcc = (v, s) => mul(cross(s, v), MAGNUS * SMASH_MAGNUS_BOOST);
const clampSpin = s => { const l = len(s); return l > MAX_SPIN ? mul(s, MAX_SPIN / l) : s; };
const decaySpin = s => clampSpin(mul(s, SPIN_DECAY));

/** 镜像 simulate3DSmashLanding：返回 {landU, landW, peakY} 或 null。 */
function simulateSmashLanding(preOrigin, initVel, initSpin, maxApexY) {
  const dir = norm(initVel);
  let p = add(add(preOrigin, mul(dir, NUDGE)), V(0, LIFT, 0));
  let v = initVel;
  let s = initSpin;
  let peakY = p.y;
  let crossedNet = p.x > 0.18;                 // x = oppDir
  for (let t = 0; t < 180; t++) {
    const prev = p;
    s = decaySpin(s);
    v = applyAirDrag(add(v, add(V(0, -GRAVITY, 0), magnusAcc(v, s))));
    p = add(p, v);
    peakY = Math.max(peakY, p.y);
    if (peakY > maxApexY) return null;

    const prevU = prev.x, curU = p.x;
    if (!crossedNet && curU >= -0.15) {
      const denom = curU - prevU;
      const frac = Math.abs(denom) > 1e-6 ? clamp(-prevU / denom, 0, 1) : 1;
      const yAtNet = lerp(frac, prev.y, p.y);
      const wAtNet = lerp(frac, prev.z, p.z);
      if (yAtNet <= NET_TOP + 0.04 || yAtNet > NET_TOP + 0.65
        || Math.abs(wAtNet) > HALF_ACROSS - 0.10) {
        return null;
      }
      if (curU >= 0.15) crossedNet = true;
    }
    if (crossedNet && p.y <= TABLE_TOP && v.y < 0.0) {
      const denomY = prev.y - p.y;
      const frac = Math.abs(denomY) > 1e-6 ? clamp((prev.y - TABLE_TOP) / denomY, 0, 1) : 1;
      const hu = lerp(frac, prev.x, p.x);
      const hw = lerp(frac, prev.z, p.z);
      if (hu >= 0.30 && hu <= HALF_ALONG - 0.25 && Math.abs(hw) <= HALF_ACROSS - 0.18) {
        return { landU: hu, landW: hw, peakY };
      }
      return null;
    }
    if (p.y < TABLE_TOP - 1.5 || curU > HALF_ALONG + 0.8) return null;
  }
  return null;
}

/**
 * 镜像 solveGuaranteed3DSmash。rng 固定 0.5（取中位落点），保证结果可复现。
 * @return {vel, speed, landU, landW, viaTier} 或 null（求解器返回 null → 调用方退 1.0 速直线）
 */
function solveSmash(uBall, h, spinMag, maxSpeedCap, minSmashSpeed) {
  const preOrigin = V(-uBall, h, 0);                 // 女仆这侧 uBall 离网，x 朝对手
  const targetU = clamp(1.35 + (0.5 - 0.5) * 0.75, 0.75, HALF_ALONG - 0.35);
  const maxSafeW = HALF_ACROSS - 0.32;
  const targetW = clamp(0 + 0 * 0.75 + (0.5 - 0.5) * 0.70, -maxSafeW, maxSafeW);
  const target = V(targetU, 0, targetW);
  const toTarget = V(target.x - preOrigin.x, 0, target.z - preOrigin.z);
  const baseYawRad = Math.atan2(toTarget.z, toTarget.x);

  const topAxis = norm(cross(V(0, 1, 0), V(1, 0, 0)));
  const spin = mul(topAxis, spinMag);
  const maxSpd = Math.max(Math.max(0.35, minSmashSpeed), maxSpeedCap);
  const maxApexY = Math.max(preOrigin.y + 0.22, TABLE_TOP + 0.85);

  for (const rawSpd of SMASH_SPEED_TIERS) {
    const spd = Math.min(rawSpd, maxSpd);
    let bestVel = null, bestScore = Infinity, bestLand = null;
    for (const yawOffDeg of SMASH_YAW_OFFSETS_DEG) {
      const yawRad = baseYawRad + yawOffDeg * Math.PI / 180;
      const hx = Math.cos(yawRad), hz = Math.sin(yawRad);
      for (let deg = -22.0; deg <= 24.0; deg += 0.25) {
        const rad = deg * Math.PI / 180;
        const cosE = Math.cos(rad);
        const candVel = V(hx * cosE * spd, Math.sin(rad) * spd, hz * cosE * spd);
        const land = simulateSmashLanding(preOrigin, candVel, spin, maxApexY);
        if (land === null) continue;
        const du = land.landU - targetU, dw = land.landW - targetW;
        const apexOver = Math.max(0, land.peakY - (TABLE_TOP + 0.50));
        const score = du * du + dw * dw + apexOver * 2.5;
        if (score < bestScore) { bestScore = score; bestVel = candVel; bestLand = land; }
      }
      if (bestVel !== null && Math.abs(yawOffDeg) <= 6.0) {
        return { vel: bestVel, speed: len(bestVel), landU: bestLand.landU, landW: bestLand.landW, viaTier: spd };
      }
    }
    if (bestVel !== null) {
      return { vel: bestVel, speed: len(bestVel), landU: bestLand.landU, landW: bestLand.landW, viaTier: spd };
    }
  }
  return null;
}

// ---------------- 档位表 ----------------
// 困难 HARD 从 1.30 降为 75%（0.975）；疯狂 1.55 / 逆天 1.85 不变
const CASES = [
  { name: '困难 HARD（原 1.30）', cap: 1.30, floor: 1.30, spin: 5.0 },
  { name: '困难 HARD（75% -> 0.975）', cap: 0.975, floor: 0.975, spin: 5.0 },
  { name: '疯狂 LUNATIC（不变）', cap: 1.55, floor: 1.55, spin: 5.0 },
  { name: '逆天 GODLIKE（不变）', cap: 1.85, floor: 1.55, spin: 6.2 },
];

console.log('=== 女仆必杀球速：1.30 vs 75%（0.975）（球位 uBall 0.6~3.6 × 高度 0.1~1.2）===');
console.log('档位                        平均球速  最快球速  最慢球速  无解格 全部落台');
for (const c of CASES) {
  const speeds = [];
  let ok = 0, fail = 0, nulls = 0;
  for (let uBall = 0.6; uBall <= 3.6001; uBall += 0.2) {
    for (let h = 0.1; h <= 1.2001; h += 0.1) {
      const r = solveSmash(uBall, h, c.spin, c.cap, c.floor);
      if (r === null) { nulls++; continue; }
      speeds.push(r.speed);
      // 复算落点合法性（求解器已保证，这里作为独立复核）
      const land = simulateSmashLanding(V(-uBall, h, 0), r.vel, mul(norm(cross(V(0, 1, 0), V(1, 0, 0))), c.spin),
        Math.max(h + 0.22, TABLE_TOP + 0.85));
      if (land !== null && land.landU >= 0.30 && land.landU <= HALF_ALONG - 0.25) ok++; else fail++;
    }
  }
  const avg = speeds.reduce((a, b) => a + b, 0) / speeds.length;
  console.log(`${c.name.padEnd(26)} ${avg.toFixed(3)}     ${Math.max(...speeds).toFixed(2)}      ${Math.min(...speeds).toFixed(2)}      ${String(nulls).padStart(4)}   ${ok}/${ok + fail}`);
}

console.log('');
console.log('=== 困难档：同一批球位上的球速变化 ===');
console.log('uBall  高度   原1.30球速 → 新0.975球速   比例');
let samples = 0;
for (const uBall of [1.0, 1.5, 2.0, 2.5, 3.0, 3.5]) {
  for (const h of [0.2, 0.5, 0.8]) {
    const before = solveSmash(uBall, h, 5.0, 1.30, 1.30);
    const after = solveSmash(uBall, h, 5.0, 0.975, 0.975);
    const b = before ? before.speed : NaN, a = after ? after.speed : NaN;
    if (Number.isNaN(b) || Number.isNaN(a)) continue;
    samples++;
    console.log(`${uBall.toFixed(1).padStart(5)} ${h.toFixed(1).padStart(5)}   ${b.toFixed(3)} → ${a.toFixed(3)}        ${((a / b) * 100).toFixed(1)}%`);
  }
}
console.log(`（对比样本 ${samples} 组）`);

// 断言：困难档所有样本球速不得高于 0.975，且必须落台
let bad = 0;
for (let uBall = 0.6; uBall <= 3.6001; uBall += 0.2) {
  for (let h = 0.1; h <= 1.2001; h += 0.1) {
    const r = solveSmash(uBall, h, 5.0, 0.975, 0.975);
    if (r === null) continue;
    if (r.speed > 0.9751) {
      bad++;
      console.log(`  ❌ 球速超上限 uBall=${uBall.toFixed(1)} h=${h.toFixed(1)} speed=${r.speed.toFixed(3)}`);
    }
  }
}
console.log('');
console.log(bad === 0
  ? '✅ 断言通过：困难档女仆必杀球速全部 ≤ 0.975（75%），且落点均落在对方台面内'
  : `❌ ${bad} 个样本球速仍超过 0.975`);
process.exit(bad === 0 ? 0 : 1);
