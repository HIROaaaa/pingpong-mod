package com.whale.ballsports.compat.maid.pingpong;

import com.whale.ballsports.compat.maid.core.MaidTacticalMemory;
import com.whale.ballsports.compat.maid.core.MaidTacticsSupport;
import com.whale.ballsports.compat.maid.core.OppSnapshot;
import com.whale.ballsports.sport.pingpong.physics.TableGeometry;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;

import java.util.ArrayList;
import java.util.List;

/**
 * 逆天难度乒乓球台内极限调动与反惯性落点选择（独立切片，不接触羽毛球任何类）。
 */
public final class PingPongGodlikeTactics {

	private PingPongGodlikeTactics() {
	}

	public static double[] choosePingPongAttack(TableGeometry.TableSpec table, List<OppSnapshot> opps,
												boolean pushStroke, boolean allowSmash,
												double lastTargetU, double lastTargetW, Random rng) {
		return choosePingPongAttack(table, opps, pushStroke, allowSmash, lastTargetU, lastTargetW, null, rng);
	}

	public static double[] choosePingPongAttack(TableGeometry.TableSpec table, List<OppSnapshot> opps,
												boolean pushStroke, boolean allowSmash,
												double lastTargetU, double lastTargetW,
												MaidTacticalMemory memory, Random rng) {
		double minU = table.isGiant ? Math.max(4.0, table.halfAlong * 0.26) : 0.46;
		double maxU = table.isGiant ? (table.halfAlong - 0.90) : (table.halfAlong - 0.20);
		double maxW = table.isGiant ? (table.halfAcross - 0.80) : (table.halfAcross - 0.15);
		double midU = MathHelper.lerp(0.66, minU, maxU);
		double zoneRadius = table.isGiant ? 2.6 : 0.62;
		double bodyDistThresh = table.isGiant ? 2.5 : 0.72;

		double scale = table.isGiant ? (table.halfAlong / 2.5) : 1.0;
		double deepU0 = maxU - rng.nextDouble() * 0.20 * scale;
		double deepU1 = maxU - rng.nextDouble() * 0.20 * scale;
		double wideW0 = maxW * (0.84 + rng.nextDouble() * 0.16);
		double wideW1 = maxW * (0.84 + rng.nextDouble() * 0.16);
		double midUVar = midU + (rng.nextDouble() - 0.5) * 0.28 * scale;
		double shortU = minU + (0.10 + rng.nextDouble() * 0.20) * scale;

		List<double[]> candidates = new ArrayList<double[]>(12);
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
			double s = MaidTacticsSupport.scoreTarget(c[0], c[1], kind == 1, opps, lastTargetU, lastTargetW, bodyDistThresh, zoneRadius);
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
		double[] chosen = MaidTacticsSupport.sampleTopKSoftmax(candidates, scores, 4, table.isGiant ? 1.40 : 0.75, rng);
		if (memory != null) {
			memory.record(chosen[0], chosen[1], (int) chosen[2], rng);
		}
		return new double[]{chosen[0], chosen[1]};
	}
}
