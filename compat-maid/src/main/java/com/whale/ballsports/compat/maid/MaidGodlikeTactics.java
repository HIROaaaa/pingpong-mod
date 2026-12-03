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

	public static final double GODLIKE_LINE_MARGIN = 0.44;
	public static final double GODLIKE_RECOVER_SHADE_W = 0.98;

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

	/** 逆天难度羽毛球：融合网前扑杀 / 极贴网小球 / 边线重杀 / 平抽压底 / 结合部 / 回头球决策树。 */
	public static BadmintonAttackPlan chooseBadmintonAttack(BadmintonCourtGeometry.CourtSpec court,
															  List<OppSnapshot> opps, double myU,
															  double shuttleY, double netTopY, boolean doubles,
															  boolean smashAllowed, boolean jumpSmash,
															  double lastTargetU, double lastTargetW, Random rng) {
		double halfW = court.halfAcross(doubles);
		double edgeW = halfW - GODLIKE_LINE_MARGIN;
		double backU = court.halfAlong - GODLIKE_LINE_MARGIN;
		boolean netKillWindow = myU < 4.8 && shuttleY >= netTopY - 0.15;
		boolean frontLowWindow = myU < 4.8 && shuttleY < netTopY - 0.15;
		boolean lowDefenseWindow = shuttleY < court.floorY + 1.25 && myU >= 4.8;
		boolean doSmash = smashAllowed || netKillWindow;

		List<double[]> candidates = new ArrayList<double[]>(14);
		// 类型代码 kind: 0=重杀/扑杀边角, 1=重杀追身/结合部, 2=极贴网滚网小球, 3=高速平抽压后场, 4=攻击性平高吊底角
		if (doSmash) {
			candidates.add(new double[]{6.8, -edgeW, 0});
			candidates.add(new double[]{6.8, edgeW, 0});
			candidates.add(new double[]{9.6, -edgeW, 0});
			candidates.add(new double[]{9.6, edgeW, 0});
			candidates.add(new double[]{backU - 0.4, -edgeW, 0});
			candidates.add(new double[]{backU - 0.4, edgeW, 0});
			if (netKillWindow) {
				candidates.add(new double[]{4.2, -edgeW * 0.88, 0});
				candidates.add(new double[]{4.2, edgeW * 0.88, 0});
			}
			if (!opps.isEmpty()) {
				OppSnapshot near = opps.get(0);
				candidates.add(new double[]{MathHelper.clamp(near.u, 4.4, backU - 0.6),
						MathHelper.clamp(near.w + 0.30, -edgeW, edgeW), 1});
			}
		} else if (frontLowWindow) {
			candidates.add(new double[]{1.22, -(edgeW - 0.12), 2});
			candidates.add(new double[]{1.22, (edgeW - 0.12), 2});
			candidates.add(new double[]{1.40, 0.0, 2});
			candidates.add(new double[]{backU, -edgeW, 4});
			candidates.add(new double[]{backU, edgeW, 4});
		} else if (lowDefenseWindow) {
			// 被动极限防守：优先顶对方最远后场两底角或极贴网挡网防反，杜绝送中路半场球
			candidates.add(new double[]{backU, -edgeW, 4});
			candidates.add(new double[]{backU, edgeW, 4});
			candidates.add(new double[]{1.28, -(edgeW - 0.18), 2});
			candidates.add(new double[]{1.28, (edgeW - 0.18), 2});
		} else {
			// 中后场主动压制：高速平抽 + 极近网劈吊 + 压底线平高调动交替
			candidates.add(new double[]{1.45, -(edgeW - 0.10), 2});
			candidates.add(new double[]{1.45, (edgeW - 0.10), 2});
			candidates.add(new double[]{8.2, -edgeW, 3});
			candidates.add(new double[]{8.2, edgeW, 3});
			candidates.add(new double[]{backU, -edgeW, 3});
			candidates.add(new double[]{backU, edgeW, 3});
			candidates.add(new double[]{backU, -edgeW * 0.82, 4});
			candidates.add(new double[]{backU, edgeW * 0.82, 4});
		}
		if (opps.size() >= 2) {
			double midU = MathHelper.clamp(0.5 * (opps.get(0).u + opps.get(1).u), 5.0, backU - 0.6);
			double midW = MathHelper.clamp(0.5 * (opps.get(0).w + opps.get(1).w), -edgeW, edgeW);
			candidates.add(new double[]{midU, midW, doSmash ? 1 : 3});
		}

		double[] best = candidates.get(0);
		double bestScore = -1.0e9;
		for (int i = 0; i < candidates.size(); i++) {
			double[] c = candidates.get(i);
			int kind = (int) c[2];
			double score = scoreTarget(c[0], c[1], kind == 0 || kind == 1, opps, lastTargetU, lastTargetW);
			if (kind == 1) {
				score += netKillWindow ? 2.2 : 1.0;
			} else if (kind == 2 && frontLowWindow) {
				score += 1.4;
			} else if (kind == 3 && !lowDefenseWindow && !frontLowWindow) {
				score += 1.3;
			}
			score += (rng.nextDouble() - 0.5) * 0.65;
			if (score > bestScore) {
				bestScore = score;
				best = c;
			}
		}

		int kind = (int) best[2];
		double cu = best[0];
		double cw = best[1];
		if (kind == 0 || kind == 1) {
			double degMin = netKillWindow ? -22.0 : (jumpSmash ? -18.0 : -10.0);
			double degMax = netKillWindow ? 4.0 : 14.0;
			double preferDeg = netKillWindow ? -10.0 : (jumpSmash ? -5.0 : 2.0);
			return new BadmintonAttackPlan(cu, cw, degMin, degMax, preferDeg, 1.00, 0.08, GODLIKE_LINE_MARGIN, true, false);
		}
		if (kind == 2) {
			return new BadmintonAttackPlan(cu, cw, 10.0, 25.0, 16.0, 0.28, 0.08, GODLIKE_LINE_MARGIN, false, true);
		}
		if (kind == 3) {
			return new BadmintonAttackPlan(cu, cw, 9.0, 21.0, 14.0, 0.94, 0.11, GODLIKE_LINE_MARGIN, false, false);
		}
		return new BadmintonAttackPlan(cu, cw, 24.0, 39.0, 30.0, 0.95, 0.16, GODLIKE_LINE_MARGIN, false, false);
	}

	/** 逆天难度乒乓球台内极限调动与反惯性落点选择。 */
	public static double[] choosePingPongAttack(TableGeometry.TableSpec table, List<OppSnapshot> opps,
												boolean pushStroke, boolean allowSmash,
												double lastTargetU, double lastTargetW, Random rng) {
		double minU = 0.48;
		double maxU = table.halfAlong - 0.24;
		double maxW = table.halfAcross - 0.18;

		List<double[]> candidates = new ArrayList<double[]>(8);
		candidates.add(new double[]{maxU, -maxW, 0});
		candidates.add(new double[]{maxU, maxW, 0});
		candidates.add(new double[]{maxU - 0.25, -(maxW * 0.92), 0});
		candidates.add(new double[]{maxU - 0.25, (maxW * 0.92), 0});
		if (pushStroke) {
			candidates.add(new double[]{minU + 0.12, -(maxW * 0.85), 2});
			candidates.add(new double[]{minU + 0.12, (maxW * 0.85), 2});
		} else if (!opps.isEmpty()) {
			OppSnapshot o = opps.get(0);
			candidates.add(new double[]{maxU - 0.15, MathHelper.clamp(o.w + 0.08, -maxW, maxW), allowSmash ? 1 : 0});
		}

		double[] best = candidates.get(0);
		double bestScore = -1.0e9;
		for (int i = 0; i < candidates.size(); i++) {
			double[] c = candidates.get(i);
			double s = scoreTarget(c[0], c[1], ((int) c[2]) == 1, opps, lastTargetU, lastTargetW)
					+ (rng.nextDouble() - 0.5) * 0.25;
			if (s > bestScore) {
				bestScore = s;
				best = c;
			}
		}
		return new double[]{best[0], best[1]};
	}

	private static double scoreTarget(double candU, double candW, boolean attackBodyAllowed,
									  List<OppSnapshot> opps, double lastU, double lastW) {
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
		if (!attackBodyAllowed && minCurDist < 2.5) {
			score -= 6.8;
		}
		if (lastU > 0.0 && Math.hypot(candU - lastU, candW - lastW) < 2.4) {
			score -= 3.2;
		}
		return score;
	}
}
