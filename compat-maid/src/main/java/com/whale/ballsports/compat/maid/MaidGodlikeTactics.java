package com.whale.ballsports.compat.maid;

import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import com.whale.ballsports.sport.pingpong.physics.TableGeometry;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 逆天难度（GODLIKE）实时对手感知与极限战术选点模块（严守真实物理与有效边界）：
 * <ul>
 *   <li>实时追踪对手坐标与瞬时速度，预测 0.35s 惯性位置，专打贴线大空档、结合部缝隙、追身与反方向回头球；</li>
 *   <li>严禁连续向同一舒适区喂中路慢球；支持羽毛球扑杀/紧贴滚网小球/平抽突击及乒乓球重弧圈极限调动。</li>
 * </ul>
 */
public final class MaidGodlikeTactics {

	public static final double GODLIKE_LINE_MARGIN = 0.50;
	public static final double GODLIKE_RECOVER_SHADE_W = 0.92;

	/**
	 * 逆天难度反套路战术记忆：记录最近 3 拍落点区域、击球类型与当前节奏模式，
	 * 避免双 GODLIKE 对战陷入固定两角对抽或 2-拍镜像死循环。
	 */
	public static final class TacticalMemory {
		private final double[] histU = new double[]{-1.0, -1.0, -1.0};
		private final double[] histW = new double[]{0.0, 0.0, 0.0};
		private final int[] histKind = new int[]{-1, -1, -1};
		private int count = 0;
		private int consecutiveSameKind = 0;
		/** 0=进攻连压, 1=拉吊变速, 2=网前/近台纠缠 */
		private int tempoMode = 0;
		private int shotsInMode = 0;

		public void reset() {
			for (int i = 0; i < 3; i++) {
				this.histU[i] = -1.0;
				this.histW[i] = 0.0;
				this.histKind[i] = -1;
			}
			this.count = 0;
			this.consecutiveSameKind = 0;
			this.tempoMode = 0;
			this.shotsInMode = 0;
		}

		public void record(double u, double w, int kind, Random rng) {
			if (this.count > 0 && this.histKind[0] == kind) {
				this.consecutiveSameKind++;
			} else {
				this.consecutiveSameKind = 1;
			}
			for (int i = 2; i >= 1; i--) {
				this.histU[i] = this.histU[i - 1];
				this.histW[i] = this.histW[i - 1];
				this.histKind[i] = this.histKind[i - 1];
			}
			this.histU[0] = u;
			this.histW[0] = w;
			this.histKind[0] = kind;
			if (this.count < 3) {
				this.count++;
			}
			this.shotsInMode++;
			if (this.shotsInMode >= 2 && (this.shotsInMode >= 4 || (rng != null && rng.nextDouble() < 0.48))) {
				int next = rng != null ? rng.nextInt(3) : ((this.tempoMode + 1) % 3);
				if (next == this.tempoMode) {
					next = (next + 1) % 3;
				}
				this.tempoMode = next;
				this.shotsInMode = 0;
			}
		}

		public double repetitionPenalty(double candU, double candW, int candKind, double zoneRadius) {
			double pen = 0.0;
			if (this.count >= 1 && this.histU[0] > 0.0) {
				double d0 = Math.hypot(candU - this.histU[0], candW - this.histW[0]);
				if (d0 < zoneRadius) {
					pen += 4.2;
				} else if (Math.abs(candW) > zoneRadius * 0.45 && Math.abs(this.histW[0]) > zoneRadius * 0.45
						&& (candW * this.histW[0] > 0.0) && Math.abs(candU - this.histU[0]) < zoneRadius * 1.4) {
					pen += 1.4;
				}
			}
			if (this.count >= 2 && this.histU[1] > 0.0) {
				// 打破 A -> B -> A -> B 双人镜像往复死循环
				double d1 = Math.hypot(candU - this.histU[1], candW - this.histW[1]);
				if (d1 < zoneRadius * 0.92) {
					pen += 3.1;
				}
			}
			if (this.count >= 3 && this.histU[2] > 0.0) {
				double d2 = Math.hypot(candU - this.histU[2], candW - this.histW[2]);
				if (d2 < zoneRadius * 0.85) {
					pen += 1.5;
				}
			}
			if (this.count >= 1 && this.histKind[0] == candKind) {
				pen += (this.consecutiveSameKind >= 2) ? 3.8 : 1.1;
			}
			return pen;
		}

		public int tempoMode() {
			return this.tempoMode;
		}
	}

	public static final class OppSnapshot {
		public final double u;
		public final double w;
		public final double velU;
		public final double velW;
		public final double predU;
		public final double predW;

		OppSnapshot(double u, double w, double velU, double velW) {
			this.u = u;
			this.w = w;
			this.velU = velU;
			this.velW = velW;
			this.predU = u + velU * 7.0;
			this.predW = w + velW * 7.0;
		}
	}

	public static final class BadmintonAttackPlan {
		public final double targetU;
		public final double targetW;
		public final double degMin;
		public final double degMax;
		public final double preferDeg;
		public final double basePower;
		public final double minNetClear;
		public final double edgeMargin;
		public final boolean smash;
		public final boolean drop;

		BadmintonAttackPlan(double targetU, double targetW, double degMin, double degMax, double preferDeg,
							double basePower, double minNetClear, double edgeMargin, boolean smash, boolean drop) {
			this.targetU = targetU;
			this.targetW = targetW;
			this.degMin = degMin;
			this.degMax = degMax;
			this.preferDeg = preferDeg;
			this.basePower = basePower;
			this.minNetClear = minNetClear;
			this.edgeMargin = edgeMargin;
			this.smash = smash;
			this.drop = drop;
		}
	}

	private MaidGodlikeTactics() {
	}

	/** 采集场上对方所有存活选手的场地坐标与基于帧间位移的速度估计。 */
	public static List<OppSnapshot> scanOpponents(ServerWorld world, Vec3d center, Vec3d oppDir, Vec3d rightAxis,
												  int maidSideSign, ScoreboardBlockEntity activeMatch,
												  LivingEntity fallbackOpp, Map<UUID, Vec3d> prevPosCache) {
		List<LivingEntity> entities = new ArrayList<LivingEntity>(4);
		if (activeMatch != null) {
			int mySide = maidSideSign;
			int oppSide = -mySide;
			if (activeMatch.isNoRulesMode()) {
				List<UUID> team = activeMatch.getNoRulesTeamCopy(oppSide);
				for (int i = 0; i < Math.min(team.size(), 6); i++) {
					Entity e = world.getEntity(team.get(i));
					if (e instanceof LivingEntity && e.isAlive()) {
						entities.add((LivingEntity) e);
					}
				}
			} else if (mySide != 0) {
				boolean aIsOpp = (oppSide == activeMatch.getSideSignA());
				addIfAlive(world, aIsOpp ? activeMatch.getParticipantA() : activeMatch.getParticipantB(), entities);
				if (activeMatch.isDoublesMode()) {
					addIfAlive(world, aIsOpp ? activeMatch.getParticipantA2() : activeMatch.getParticipantB2(), entities);
				}
			}
		}
		if (entities.isEmpty() && fallbackOpp != null && fallbackOpp.isAlive()) {
			entities.add(fallbackOpp);
		}

		List<OppSnapshot> out = new ArrayList<OppSnapshot>(entities.size());
		for (int i = 0; i < entities.size(); i++) {
			LivingEntity opp = entities.get(i);
			Vec3d cur = opp.getPos();
			Vec3d prev = prevPosCache.put(opp.getUuid(), cur);
			Vec3d delta = prev != null ? cur.subtract(prev) : opp.getVelocity();
			double dHoriz = Math.hypot(delta.x, delta.z);
			if (dHoriz > 0.90) {
				delta = opp.getVelocity();
			} else if (dHoriz < 0.015) {
				Vec3d v = opp.getVelocity();
				if (Math.hypot(v.x, v.z) > dHoriz) {
					delta = v;
				}
			}
			Vec3d rel = cur.subtract(center);
			double u = rel.dotProduct(oppDir);
			double w = rel.dotProduct(rightAxis);
			double vu = delta.dotProduct(oppDir);
			double vw = delta.dotProduct(rightAxis);
			out.add(new OppSnapshot(u, w, vu, vw));
		}
		return out;
	}

	private static void addIfAlive(ServerWorld world, UUID uid, List<LivingEntity> out) {
		if (uid == null) {
			return;
		}
		Entity e = world.getEntity(uid);
		if (e instanceof LivingEntity && e.isAlive()) {
			out.add((LivingEntity) e);
		}
	}

	/** 逆天难度羽毛球：融合网前扑杀 / 极贴网小球 / 边线重杀 / 平抽压底 / 结合部 / 回头球 + Top-K Softmax 多样性决策。 */
	public static BadmintonAttackPlan chooseBadmintonAttack(BadmintonCourtGeometry.CourtSpec court,
															  List<OppSnapshot> opps, double myU,
															  double shuttleY, double netTopY, boolean doubles,
															  boolean smashAllowed, boolean jumpSmash,
															  double lastTargetU, double lastTargetW, Random rng) {
		return chooseBadmintonAttack(court, opps, myU, shuttleY, netTopY, doubles, smashAllowed, jumpSmash,
				lastTargetU, lastTargetW, null, rng);
	}

	public static BadmintonAttackPlan chooseBadmintonAttack(BadmintonCourtGeometry.CourtSpec court,
															  List<OppSnapshot> opps, double myU,
															  double shuttleY, double netTopY, boolean doubles,
															  boolean smashAllowed, boolean jumpSmash,
															  double lastTargetU, double lastTargetW,
															  TacticalMemory memory, Random rng) {
		double halfW = court.halfAcross(doubles);
		double edgeW = halfW - GODLIKE_LINE_MARGIN;
		double backU = court.halfAlong - GODLIKE_LINE_MARGIN;
		boolean netKillWindow = myU < 4.8 && shuttleY >= netTopY - 0.15;
		boolean frontLowWindow = myU < 4.8 && shuttleY < netTopY - 0.15;
		boolean lowDefenseWindow = shuttleY < court.floorY + 1.25 && myU >= 4.8;
		boolean doSmash = smashAllowed || netKillWindow;

		// 引入区域内战术落点抖动，彻底打破左右固定两点对抽
		double jW0 = edgeW - rng.nextDouble() * 0.65;
		double jW1 = edgeW - rng.nextDouble() * 0.65;
		double frontW0 = Math.max(1.1, edgeW - 0.15 - rng.nextDouble() * 0.85);
		double frontW1 = Math.max(1.1, edgeW - 0.15 - rng.nextDouble() * 0.85);
		double midSmashU = 6.0 + rng.nextDouble() * 1.6;
		double deepSmashU = 8.8 + rng.nextDouble() * 1.4;
		double backCornerU = backU - rng.nextDouble() * 0.85;
		double dropU = 1.45 + rng.nextDouble() * 0.85;

		List<double[]> candidates = new ArrayList<double[]>(18);
		// 类型代码 kind: 0=重杀/扑杀边角, 1=重杀追身/结合部, 2=极贴网滚网小球/劈吊, 3=高速平抽压后场/突击直线, 4=攻击性平高吊底角
		if (doSmash) {
			candidates.add(new double[]{midSmashU, -jW0, 0});
			candidates.add(new double[]{midSmashU, jW1, 0});
			candidates.add(new double[]{deepSmashU, -jW0, 0});
			candidates.add(new double[]{deepSmashU, jW1, 0});
			candidates.add(new double[]{backCornerU, -jW0, 0});
			candidates.add(new double[]{backCornerU, jW1, 0});
			if (netKillWindow) {
				candidates.add(new double[]{3.9 + rng.nextDouble() * 0.9, -jW0 * 0.88, 0});
				candidates.add(new double[]{3.9 + rng.nextDouble() * 0.9, jW1 * 0.88, 0});
				candidates.add(new double[]{dropU, -frontW0, 2});
				candidates.add(new double[]{dropU, frontW1, 2});
			} else {
				candidates.add(new double[]{1.75 + rng.nextDouble() * 0.70, -frontW0, 2});
				candidates.add(new double[]{1.75 + rng.nextDouble() * 0.70, frontW1, 2});
				candidates.add(new double[]{backCornerU, -(jW0 * 0.90), 3});
				candidates.add(new double[]{backCornerU, (jW1 * 0.90), 3});
			}
			if (!opps.isEmpty()) {
				OppSnapshot near = opps.get(0);
				candidates.add(new double[]{MathHelper.clamp(near.u + (rng.nextDouble() - 0.5) * 0.8, 4.4, backU - 0.6),
						MathHelper.clamp(near.w + (rng.nextBoolean() ? 0.35 : -0.35), -edgeW, edgeW), 1});
			}
		} else if (frontLowWindow) {
			candidates.add(new double[]{dropU, -frontW0, 2});
			candidates.add(new double[]{dropU, frontW1, 2});
			candidates.add(new double[]{1.55 + rng.nextDouble() * 0.45, (rng.nextDouble() - 0.5) * 0.9, 2});
			candidates.add(new double[]{6.4 + rng.nextDouble() * 1.4, -(jW0 * 0.88), 3});
			candidates.add(new double[]{6.4 + rng.nextDouble() * 1.4, (jW1 * 0.88), 3});
			candidates.add(new double[]{backCornerU, -jW0, 4});
			candidates.add(new double[]{backCornerU, jW1, 4});
		} else if (lowDefenseWindow) {
			candidates.add(new double[]{backCornerU, -jW0, 4});
			candidates.add(new double[]{backCornerU, jW1, 4});
			candidates.add(new double[]{backU - 0.7 - rng.nextDouble() * 0.8, (rng.nextDouble() - 0.5) * 1.2, 4});
			candidates.add(new double[]{1.50 + rng.nextDouble() * 0.65, -frontW0, 2});
			candidates.add(new double[]{1.50 + rng.nextDouble() * 0.65, frontW1, 2});
			candidates.add(new double[]{5.8 + rng.nextDouble() * 1.4, -(jW0 * 0.86), 3});
			candidates.add(new double[]{5.8 + rng.nextDouble() * 1.4, (jW1 * 0.86), 3});
		} else {
			candidates.add(new double[]{dropU, -frontW0, 2});
			candidates.add(new double[]{dropU, frontW1, 2});
			candidates.add(new double[]{2.10 + rng.nextDouble() * 0.75, -(jW0 * 0.72), 2});
			candidates.add(new double[]{2.10 + rng.nextDouble() * 0.75, (jW1 * 0.72), 2});
			candidates.add(new double[]{7.4 + rng.nextDouble() * 1.3, -jW0, 3});
			candidates.add(new double[]{7.4 + rng.nextDouble() * 1.3, jW1, 3});
			candidates.add(new double[]{backCornerU, -jW0, 3});
			candidates.add(new double[]{backCornerU, jW1, 3});
			candidates.add(new double[]{backCornerU, -jW0 * 0.84, 4});
			candidates.add(new double[]{backCornerU, jW1 * 0.84, 4});
			if (!opps.isEmpty()) {
				OppSnapshot near = opps.get(0);
				candidates.add(new double[]{MathHelper.clamp(near.u + 0.6 + (rng.nextDouble() - 0.5) * 0.7, 5.2, backU - 0.5),
						MathHelper.clamp(near.w + (rng.nextBoolean() ? 0.30 : -0.30), -edgeW, edgeW), 3});
			}
		}
		if (opps.size() >= 2) {
			double midU = MathHelper.clamp(0.5 * (opps.get(0).u + opps.get(1).u), 5.0, backU - 0.6);
			double midW = MathHelper.clamp(0.5 * (opps.get(0).w + opps.get(1).w), -edgeW, edgeW);
			candidates.add(new double[]{midU, midW, doSmash ? 1 : 3});
		}

		int tempoMode = memory != null ? memory.tempoMode() : 0;
		double[] scores = new double[candidates.size()];
		for (int i = 0; i < candidates.size(); i++) {
			double[] c = candidates.get(i);
			int kind = (int) c[2];
			double score = scoreTarget(c[0], c[1], kind == 0 || kind == 1, opps, lastTargetU, lastTargetW, 2.5, 2.4);
			if (kind == 1) {
				score += netKillWindow ? 2.2 : 1.0;
			} else if (kind == 2 && frontLowWindow) {
				score += 1.4;
			} else if (kind == 3 && !lowDefenseWindow && !frontLowWindow) {
				score += 1.3;
			}
			// 节奏模式自然切换加权：0=进攻连压, 1=拉吊变速, 2=网前纠缠
			if (tempoMode == 0 && (kind == 0 || kind == 3)) {
				score += 1.4;
			} else if (tempoMode == 1 && (kind == 2 || kind == 4)) {
				score += 1.6;
			} else if (tempoMode == 2 && kind == 2) {
				score += 1.8;
			}
			if (memory != null) {
				score -= memory.repetitionPenalty(c[0], c[1], kind, 2.45);
			}
			scores[i] = score;
		}

		double[] chosen = sampleTopKSoftmax(candidates, scores, 4, 1.55, rng);
		int kind = (int) chosen[2];
		double cu = chosen[0];
		double cw = chosen[1];
		if (memory != null) {
			memory.record(cu, cw, kind, rng);
		}
		if (kind == 0 || kind == 1) {
			double degMin = netKillWindow ? -34.0 : (jumpSmash ? -24.0 : -16.0);
			double degMax = netKillWindow ? 8.0 : (jumpSmash ? 12.0 : 14.0);
			double preferDeg = netKillWindow ? -14.0 : (jumpSmash ? -8.0 : -2.0);
			return new BadmintonAttackPlan(cu, cw, degMin, degMax, preferDeg, 1.00, 0.18, GODLIKE_LINE_MARGIN, true, false);
		}
		if (kind == 2) {
			return new BadmintonAttackPlan(cu, cw, 12.0, 28.0, 18.0, 0.28, 0.19, GODLIKE_LINE_MARGIN, false, true);
		}
		if (kind == 3) {
			return new BadmintonAttackPlan(cu, cw, 11.0, 24.0, 16.0, 0.94, 0.20, GODLIKE_LINE_MARGIN, false, false);
		}
		return new BadmintonAttackPlan(cu, cw, 24.0, 39.0, 30.0, 0.95, 0.24, GODLIKE_LINE_MARGIN, false, false);
	}

	/** 逆天难度乒乓球台内极限调动与反惯性落点选择（含 Top-K Softmax 与反套路记忆）。 */
	public static double[] choosePingPongAttack(TableGeometry.TableSpec table, List<OppSnapshot> opps,
												boolean pushStroke, boolean allowSmash,
												double lastTargetU, double lastTargetW, Random rng) {
		return choosePingPongAttack(table, opps, pushStroke, allowSmash, lastTargetU, lastTargetW, null, rng);
	}

	public static double[] choosePingPongAttack(TableGeometry.TableSpec table, List<OppSnapshot> opps,
												boolean pushStroke, boolean allowSmash,
												double lastTargetU, double lastTargetW,
												TacticalMemory memory, Random rng) {
		double minU = table.isGiant ? Math.max(4.0, table.halfAlong * 0.26) : 0.48;
		double maxU = table.halfAlong - (table.isGiant ? 0.95 : 0.24);
		double maxW = table.halfAcross - (table.isGiant ? 0.85 : 0.18);
		double midU = MathHelper.lerp(0.66, minU, maxU);
		double zoneRadius = table.isGiant ? 2.6 : 0.65;
		double bodyDistThresh = table.isGiant ? 2.5 : 0.75;

		double scale = table.isGiant ? (table.halfAlong / 2.5) : 1.0;
		double deepU0 = maxU - rng.nextDouble() * 0.24 * scale;
		double deepU1 = maxU - rng.nextDouble() * 0.24 * scale;
		double wideW0 = maxW * (0.80 + rng.nextDouble() * 0.20);
		double wideW1 = maxW * (0.80 + rng.nextDouble() * 0.20);
		double midUVar = midU + (rng.nextDouble() - 0.5) * 0.28 * scale;
		double shortU = minU + (0.12 + rng.nextDouble() * 0.20) * scale;

		List<double[]> candidates = new ArrayList<double[]>(12);
		// kind: 0=深角大调动, 1=追身突袭, 2=短球切网前, 3=中台大角度变线
		candidates.add(new double[]{deepU0, -wideW0, 0});
		candidates.add(new double[]{deepU1, wideW1, 0});
		candidates.add(new double[]{maxU - (0.28 + rng.nextDouble() * 0.18) * scale, -(maxW * (0.72 + rng.nextDouble() * 0.18)), 0});
		candidates.add(new double[]{maxU - (0.28 + rng.nextDouble() * 0.18) * scale, (maxW * (0.72 + rng.nextDouble() * 0.18)), 0});
		candidates.add(new double[]{midUVar, -wideW0, 3});
		candidates.add(new double[]{midUVar, wideW1, 3});
		candidates.add(new double[]{shortU, -(maxW * (0.68 + rng.nextDouble() * 0.20)), 2});
		candidates.add(new double[]{shortU, (maxW * (0.68 + rng.nextDouble() * 0.20)), 2});
		if (!opps.isEmpty()) {
			OppSnapshot o = opps.get(0);
			candidates.add(new double[]{maxU - (0.14 + rng.nextDouble() * 0.22) * scale,
					MathHelper.clamp(o.w + (rng.nextBoolean() ? 0.12 : -0.12) * scale, -maxW, maxW), allowSmash ? 1 : 3});
		}

		int tempoMode = memory != null ? memory.tempoMode() : 0;
		double[] scores = new double[candidates.size()];
		for (int i = 0; i < candidates.size(); i++) {
			double[] c = candidates.get(i);
			int kind = (int) c[2];
			double s = scoreTarget(c[0], c[1], kind == 1, opps, lastTargetU, lastTargetW, bodyDistThresh, zoneRadius);
			if (kind == 2) {
				s += pushStroke ? 1.15 : (tempoMode == 2 ? 0.65 : -0.85);
			} else if (kind == 3 && tempoMode == 1) {
				s += 0.85;
			} else if (kind == 0 && tempoMode == 0) {
				s += 0.70;
			}
			if (memory != null) {
				s -= memory.repetitionPenalty(c[0], c[1], kind, zoneRadius) * (table.isGiant ? 1.0 : 0.55);
			}
			scores[i] = s;
		}
		double[] chosen = sampleTopKSoftmax(candidates, scores, 4, table.isGiant ? 1.40 : 0.75, rng);
		if (memory != null) {
			memory.record(chosen[0], chosen[1], (int) chosen[2], rng);
		}
		return new double[]{chosen[0], chosen[1]};
	}

	/** 从高威胁候选池中取 Top-K 进行温度 Softmax 加权随机抽样，保持高强度同时避免机械固定选点。 */
	private static double[] sampleTopKSoftmax(List<double[]> candidates, double[] scores,
											  int topK, double temperature, Random rng) {
		int n = candidates.size();
		int k = Math.min(topK, n);
		int[] idx = new int[n];
		for (int i = 0; i < n; i++) {
			idx[i] = i;
		}
		for (int i = 0; i < k; i++) {
			int bestPos = i;
			for (int j = i + 1; j < n; j++) {
				if (scores[idx[j]] > scores[idx[bestPos]]) {
					bestPos = j;
				}
			}
			int tmp = idx[i];
			idx[i] = idx[bestPos];
			idx[bestPos] = tmp;
		}
		double maxScore = scores[idx[0]];
		double minAllowed = maxScore - 3.6 * temperature;
		double[] weights = new double[k];
		double sum = 0.0;
		for (int i = 0; i < k; i++) {
			double sc = scores[idx[i]];
			if (sc < minAllowed) {
				weights[i] = 0.0;
			} else {
				weights[i] = Math.exp((sc - maxScore) / Math.max(0.15, temperature));
				sum += weights[i];
			}
		}
		if (sum <= 1.0e-9) {
			return candidates.get(idx[0]);
		}
		double r = rng.nextDouble() * sum;
		double acc = 0.0;
		for (int i = 0; i < k; i++) {
			acc += weights[i];
			if (r <= acc) {
				return candidates.get(idx[i]);
			}
		}
		return candidates.get(idx[0]);
	}

	private static double scoreTarget(double candU, double candW, boolean attackBodyAllowed,
									  List<OppSnapshot> opps, double lastU, double lastW,
									  double bodyDistThresh, double repeatRadius) {
		double minPredDist = Double.MAX_VALUE;
		double minCurDist = Double.MAX_VALUE;
		double reverseBonus = 0.0;
		for (int i = 0; i < opps.size(); i++) {
			OppSnapshot o = opps.get(i);
			double pd = Math.hypot(candU - o.predU, candW - o.predW);
			double cd = Math.hypot(candU - o.u, candW - o.w);
			if (pd < minPredDist) {
				minPredDist = pd;
			}
			if (cd < minCurDist) {
				minCurDist = cd;
			}
			double vMag = Math.hypot(o.velU, o.velW);
			if (vMag > 0.05 && cd > 0.2) {
				double toCandU = (candU - o.u) / cd;
				double toCandW = (candW - o.w) / cd;
				double align = (toCandU * o.velU + toCandW * o.velW) / vMag;
				if (align < -0.15) {
					reverseBonus = Math.max(reverseBonus, -align * 4.8);
				}
			}
		}
		if (opps.isEmpty()) {
			minPredDist = 5.0;
			minCurDist = 5.0;
		}
		double score = minPredDist * 3.2 + minCurDist * 1.6 + reverseBonus;
		if (!attackBodyAllowed && minCurDist < bodyDistThresh) {
			score -= 5.8;
		}
		if (lastU > 0.0 && Math.hypot(candU - lastU, candW - lastW) < repeatRadius) {
			score -= 3.2;
		}
		return score;
	}
}
