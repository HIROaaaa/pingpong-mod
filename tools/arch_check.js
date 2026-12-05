#!/usr/bin/env node
/**
 * 架构解耦门禁（Phase 1）：
 * 1) 任意 sport/<A>/** 严禁导入 sport/<B>/**（A != B）；
 * 2) compat/maid/<A>/**（非 core）严禁导入 compat/maid/<B>/**（B != core && B != A）与 sport/<C>/**（C != A）；
 * 3) compat/maid/core/** 严禁导入任何 sport.* 或具体运动 compat/maid/<sport>.*；
 * 4) 统计并锁住 common/.../core/** -> sport/** 的 Phase 1 基线白名单（禁止任何新增跨包耦合，目标 Phase 2 清零）。
 *
 * 用法：node tools/arch_check.js [--quiet]
 */

const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(__dirname, '..');
const QUIET = process.argv.includes('--quiet');

const MODULE_ROOTS = ['common', 'compat-maid', 'forge', 'fabric', 'neoforge'];

// Phase 1 基线白名单：已有 core/** 引用 sport/** 的 14 个文件（Phase 2 目标清零，期间严禁新增文件）
const CORE_TO_SPORT_ALLOWLIST = new Set([
  'core/client/BallSportsAnimations.java',
  'core/client/BallSportsClient.java',
  'core/client/BallSportsClientState.java',
  'core/client/BallSportsGuidebookScreen.java',
  'core/client/BallSportsHud.java',
  'core/client/ScoreboardBlockEntityRenderer.java',
  'core/match/ScoreboardBlockEntity.java',
  'core/match/ScoreboardMatchRegistry.java',
  'core/net/ModNetworking.java',
  'core/registry/ModBlocks.java',
  'core/registry/ModEntities.java',
  'core/registry/ModItemGroups.java',
  'core/registry/ModItems.java',
  'core/server/BallSportsCommands.java',
  'core/util/StrokeType.java',
]);

function walkJavaFiles(dir, out = []) {
  if (!fs.existsSync(dir)) return out;
  for (const ent of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, ent.name);
    if (ent.isDirectory()) {
      walkJavaFiles(full, out);
    } else if (ent.isFile() && ent.name.endsWith('.java')) {
      out.push(full);
    }
  }
  return out;
}

function stripStringsAndComments(code) {
  // 去掉块注释、行注释，避免 javadoc {@link ...} 或注释说明误报，但保留所有 import 与全限定类名引用
  return code
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\/\/[^\n]*/g, '');
}

function findPackageRefs(cleanCode, regex) {
  const hits = [];
  const lines = cleanCode.split(/\r?\n/);
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    let m;
    const re = new RegExp(regex.source, 'g');
    while ((m = re.exec(line)) !== null) {
      hits.push({ line: i + 1, pkg: m[1], snippet: line.trim() });
    }
  }
  return hits;
}

let violations = [];
let scannedFiles = 0;
let coreToSportFiles = new Map();
let totalCoreToSportRefs = 0;

for (const mod of MODULE_ROOTS) {
  const javaBase = path.join(ROOT, mod, 'src', 'main', 'java', 'com', 'whale', 'ballsports');
  if (!fs.existsSync(javaBase)) continue;
  for (const file of walkJavaFiles(javaBase)) {
    scannedFiles++;
    const relFromPkg = path.relative(javaBase, file).replace(/\\/g, '/');
    const relFromRoot = path.relative(ROOT, file).replace(/\\/g, '/');
    const clean = stripStringsAndComments(fs.readFileSync(file, 'utf8'));

    // 1. sport/<A>/** 不能引用 sport/<B>/**
    const sportMatch = /^sport\/([^/]+)\//.exec(relFromPkg);
    if (sportMatch) {
      const ownSport = sportMatch[1];
      for (const hit of findPackageRefs(clean, /com\.whale\.ballsports\.sport\.([a-zA-Z0-9_]+)\b/)) {
        if (hit.pkg !== ownSport) {
          violations.push(`${relFromRoot}:${hit.line} [sport/${ownSport} -> sport/${hit.pkg}] ${hit.snippet}`);
        }
      }
      continue;
    }

    // 2 & 3. compat/maid/<slice>/**
    const maidSliceMatch = /^compat\/maid\/([^/]+)\//.exec(relFromPkg);
    if (maidSliceMatch) {
      const slice = maidSliceMatch[1];
      if (slice === 'mixin') continue;
      if (slice === 'core') {
        for (const hit of findPackageRefs(clean, /com\.whale\.ballsports\.sport\.([a-zA-Z0-9_]+)\b/)) {
          violations.push(`${relFromRoot}:${hit.line} [compat/maid/core -> sport/${hit.pkg}] ${hit.snippet}`);
        }
        for (const hit of findPackageRefs(clean, /com\.whale\.ballsports\.compat\.maid\.([a-zA-Z0-9_]+)\b/)) {
          if (hit.pkg !== 'core' && !/^[A-Z]/.test(hit.pkg)) {
            violations.push(`${relFromRoot}:${hit.line} [compat/maid/core -> compat/maid/${hit.pkg}] ${hit.snippet}`);
          }
        }
      } else {
        for (const hit of findPackageRefs(clean, /com\.whale\.ballsports\.sport\.([a-zA-Z0-9_]+)\b/)) {
          if (hit.pkg !== slice) {
            violations.push(`${relFromRoot}:${hit.line} [compat/maid/${slice} -> sport/${hit.pkg}] ${hit.snippet}`);
          }
        }
        for (const hit of findPackageRefs(clean, /com\.whale\.ballsports\.compat\.maid\.([a-zA-Z0-9_]+)\b/)) {
          if (hit.pkg !== slice && hit.pkg !== 'core' && hit.pkg !== 'mixin' && !/^[A-Z]/.test(hit.pkg)) {
            violations.push(`${relFromRoot}:${hit.line} [compat/maid/${slice} -> compat/maid/${hit.pkg}] ${hit.snippet}`);
          }
        }
      }
      continue;
    }

    // 4. common core/** -> sport/** 基线审计与防新增
    if (mod === 'common' && relFromPkg.startsWith('core/')) {
      const hits = findPackageRefs(clean, /com\.whale\.ballsports\.sport\.([a-zA-Z0-9_]+)\b/);
      if (hits.length > 0) {
        totalCoreToSportRefs += hits.length;
        coreToSportFiles.set(relFromPkg, hits.length);
        if (!CORE_TO_SPORT_ALLOWLIST.has(relFromPkg)) {
          violations.push(`${relFromRoot}:${hits[0].line} [NEW core -> sport/${hits[0].pkg} not in Phase-1 allowlist] ${hits[0].snippet}`);
        }
      }
    }
  }
}

if (!QUIET) {
  console.log(`=== 架构隔离门禁（arch_check）：扫描 ${scannedFiles} 个源文件 ===`);
  console.log(`ℹ️ Phase 1 基线白名单：core/** -> sport/** 共 ${coreToSportFiles.size} 个文件 / ${totalCoreToSportRefs} 处引用（目标 Phase 2 清零）`);
}

if (violations.length > 0) {
  console.error(`\n❌ 发现 ${violations.length} 处架构越界依赖：\n`);
  for (const v of violations) {
    console.error(`  - ${v}`);
  }
  console.error('');
  process.exit(1);
}

if (!QUIET) {
  console.log('✅ sport/<A> vs sport/<B>、compat/maid/<A> vs compat/maid/<B>、compat/maid/core 隔离检查 100% 通过。');
}
