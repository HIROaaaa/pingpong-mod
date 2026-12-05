package com.whale.ballsports.compat.maid.core;

import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 女仆高阶战术通用采样与对手采集底座（严禁导入任何具体运动类）：
 * <ul>
 *   <li>对手局部坐标与惯性速度采样 {@link #scanOpponents}；</li>
 *   <li>空档/回头球/重复落点惩罚评分 {@link #scoreTarget}；</li>
 *   <li>Top-K Softmax 随机采样 {@link #sampleTopKSoftmax}。</li>
 * </ul>
 */
public final class MaidTacticsSupport {

	private MaidTacticsSupport() {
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

	/** 从高威胁候选池中取 Top-K 进行温度 Softmax 加权随机抽样。 */
	public static double[] sampleTopKSoftmax(List<double[]> candidates, double[] scores,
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

	public static double scoreTarget(double candU, double candW, boolean attackBodyAllowed,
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
		double repeatDist = Math.hypot(candU - lastU, candW - lastW);
		double repeatPenalty = repeatDist < repeatRadius ? -4.5 : 0.0;
		double bodyBonus = attackBodyAllowed && minCurDist < bodyDistThresh ? 1.85 : 0.0;
		return minPredDist * 1.15 + minCurDist * 0.45 + reverseBonus + bodyBonus + repeatPenalty;
	}
}
