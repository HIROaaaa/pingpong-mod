package com.whale.ballsports.compat.maid.badminton;

import com.whale.ballsports.compat.maid.core.MaidTacticalMemory;
import com.whale.ballsports.compat.maid.core.MaidTacticsSupport;
import com.whale.ballsports.compat.maid.core.OppSnapshot;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;

import java.util.ArrayList;
import java.util.List;

/**
 * 逆天难度羽毛球实时对手感知与极限战术选点模块（独立切片，不接触乒乓球任何类）。
 */
public final class BadmintonGodlikeTactics {

	public static final double GODLIKE_LINE_MARGIN = 0.44;
	public static final double GODLIKE_RECOVER_SHADE_W = 0.96;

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

	private BadmintonGodlikeTactics() {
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
															  MaidTacticalMemory memory, Random rng) {
		double halfW = court.halfAcross(doubles);
		double edgeW = halfW - GODLIKE_LINE_MARGIN;
		double backU = court.halfAlong - GODLIKE_LINE_MARGIN;
		boolean netKillWindow = myU < 4.8 && shuttleY >= netTopY - 0.15;
		boolean frontLowWindow = myU < 4.8 && shuttleY < netTopY - 0.15;
		boolean lowDefenseWindow = shuttleY < court.floorY + 1.25 && myU >= 4.8;
		boolean doSmash = smashAllowed || netKillWindow;

		double jW0 = edgeW - rng.nextDouble() * 0.65;
		double jW1 = edgeW - rng.nextDouble() * 0.65;
		double frontW0 = Math.max(1.1, edgeW - 0.15 - rng.nextDouble() * 0.85);
		double frontW1 = Math.max(1.1, edgeW - 0.15 - rng.nextDouble() * 0.85);
		double midSmashU = 6.0 + rng.nextDouble() * 1.6;
		double deepSmashU = 8.8 + rng.nextDouble() * 1.4;
		double backCornerU = backU - rng.nextDouble() * 0.85;
		double dropU = 1.45 + rng.nextDouble() * 0.85;

		List<double[]> candidates = new ArrayList<double[]>(18);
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
			double score = MaidTacticsSupport.scoreTarget(c[0], c[1], kind == 0 || kind == 1, opps, lastTargetU, lastTargetW, 2.5, 2.4);
			if (kind == 1) {
				score += netKillWindow ? 2.2 : 1.0;
			} else if (kind == 2 && frontLowWindow) {
				score += 1.4;
			} else if (kind == 3 && !lowDefenseWindow && !frontLowWindow) {
				score += 1.3;
			}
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

		double[] chosen = MaidTacticsSupport.sampleTopKSoftmax(candidates, scores, 4, 1.55, rng);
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
			return new BadmintonAttackPlan(cu, cw, 11.0, 27.0, 17.0, 0.28, 0.19, GODLIKE_LINE_MARGIN, false, true);
		}
		if (kind == 3) {
			return new BadmintonAttackPlan(cu, cw, 10.0, 23.0, 15.0, 0.95, 0.20, GODLIKE_LINE_MARGIN, false, false);
		}
		return new BadmintonAttackPlan(cu, cw, 23.0, 38.0, 29.0, 0.95, 0.24, GODLIKE_LINE_MARGIN, false, false);
	}
}
