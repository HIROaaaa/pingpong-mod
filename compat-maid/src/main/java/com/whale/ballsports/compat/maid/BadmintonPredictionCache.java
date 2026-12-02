package com.whale.ballsports.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity;
import com.whale.ballsports.sport.badminton.item.MaidBadmintonRacketItem;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import com.whale.ballsports.sport.badminton.physics.BadmintonPhysics;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 羽毛球女仆共享落点预测、多拍协作与全场动态站位计算器。
 */
public final class BadmintonPredictionCache {

	public static final class Prediction {
		public final long stamp;
		public final long computedTick;
		public final Vec3d interceptPos;
		public final boolean incomingOnSide;
		public final UUID primaryAssignee;
		public final UUID secondaryAssignee;
		public final double landU;
		public final double landW;
		public final boolean hasGroundLanding;

		public Prediction(long stamp, long computedTick, Vec3d interceptPos, boolean incomingOnSide,
						  UUID primaryAssignee, UUID secondaryAssignee,
						  double landU, double landW, boolean hasGroundLanding) {
			this.stamp = stamp;
			this.computedTick = computedTick;
			this.interceptPos = interceptPos;
			this.incomingOnSide = incomingOnSide;
			this.primaryAssignee = primaryAssignee;
			this.secondaryAssignee = secondaryAssignee;
			this.landU = landU;
			this.landW = landW;
			this.hasGroundLanding = hasGroundLanding;
		}

		public boolean isAssigned(UUID uuid) {
			return uuid != null && (uuid.equals(this.primaryAssignee) || uuid.equals(this.secondaryAssignee));
		}
	}

	private static final ConcurrentHashMap<UUID, Prediction> CACHE = new ConcurrentHashMap<UUID, Prediction>();

	private BadmintonPredictionCache() {
	}

	public static void clear() {
		CACHE.clear();
	}

	/**
	 * 计算羽毛球场地上的初始站位点（支持单/双打与 10v10 大乱斗半场展开）。
	 */
	public static Vec3d computeCourtGridSpot(BadmintonCourtGeometry.CourtSpec court, int sideSign, int slotIndex, int teamSize) {
		Vec3d uAxis = court.uAxis();
		Vec3d maidAxis = uAxis.multiply(sideSign);
		Vec3d oppDir = maidAxis.multiply(-1.0);
		Vec3d rightAxis = oppDir.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();

		int safeSize = Math.max(1, teamSize);
		int safeIdx = Math.max(0, slotIndex) % safeSize;
		int cols;
		if (safeSize <= 4) {
			cols = Math.max(1, Math.min(2, safeSize));
		} else if (safeSize <= 12) {
			cols = Math.max(2, (safeSize + 1) / 2);
		} else {
			cols = Math.max(3, (safeSize + 3) / 4);
		}
		int rows = (safeSize + cols - 1) / cols;
		int row = safeIdx / cols;
		int col = safeIdx % cols;

		double frontU = safeSize <= 2 ? 6.8 : 4.2;
		double rowStep = safeSize <= 6 ? 3.2 : 2.3;
		double u = MathHelper.clamp(frontU + row * rowStep, 2.5, court.halfAlong + 2.5);
		double spanAcross = Math.max(2.0, court.halfAcrossDoubles * 2.0 - 1.2);
		double t = cols <= 1 ? 0.5 : (double) col / (double) (cols - 1);
		double stagger = rows > 1 ? ((row % 2 == 1) ? 0.65 : -0.65) : 0.0;
		double w = MathHelper.clamp((t - 0.5) * spanAcross + stagger,
				-(court.halfAcrossDoubles - 0.6), court.halfAcrossDoubles - 0.6);
		return new Vec3d(
				court.center.x + maidAxis.x * u + rightAxis.x * w,
				court.floorY,
				court.center.z + maidAxis.z * u + rightAxis.z * w);
	}

	public static Prediction getOrCompute(ServerWorld world, ShuttlecockEntity shuttle,
										  BadmintonCourtGeometry.CourtSpec court, int sideSign,
										  ScoreboardBlockEntity activeMatch) {
		if (world == null || shuttle == null || court == null) {
			return null;
		}
		long stamp = computeStamp(shuttle, sideSign);
		Prediction existing = CACHE.get(shuttle.getUuid());
		long now = world.getTime();
		if (existing != null && existing.stamp == stamp && (now - existing.computedTick) <= 6L) {
			return existing;
		}
		if (CACHE.size() > 64) {
			Iterator<Map.Entry<UUID, Prediction>> it = CACHE.entrySet().iterator();
			while (it.hasNext()) {
				Map.Entry<UUID, Prediction> e = it.next();
				if ((now - e.getValue().computedTick) > 240L) {
					it.remove();
				}
			}
		}
		InterceptResult res = predictInterceptPoint(shuttle, court, sideSign);
		UUID[] pair = findBestAssignees(world, court, sideSign, res.pos, activeMatch);
		Prediction next = new Prediction(stamp, now, res.pos, res.incomingOnSide, pair[0], pair[1],
				res.landU, res.landW, res.hasGroundLanding);
		CACHE.put(shuttle.getUuid(), next);
		return next;
	}

	public static final class InterceptResult {
		public final Vec3d pos;
		public final boolean incomingOnSide;
		public final double landU;
		public final double landW;
		public final boolean hasGroundLanding;

		public InterceptResult(Vec3d pos, boolean incomingOnSide, double landU, double landW, boolean hasGroundLanding) {
			this.pos = pos;
			this.incomingOnSide = incomingOnSide;
			this.landU = landU;
			this.landW = landW;
			this.hasGroundLanding = hasGroundLanding;
		}
	}

	private static long computeStamp(ShuttlecockEntity shuttle, int sideSign) {
		long h = 1469598103934665603L;
		h = (h ^ sideSign) * 1099511628211L;
		h = (h ^ shuttle.getMotionRevision()) * 1099511628211L;
		h = (h ^ (shuttle.isAwaitingServe() ? 1L : 0L)) * 1099511628211L;
		return h;
	}

	private static InterceptResult predictInterceptPoint(ShuttlecockEntity shuttle, BadmintonCourtGeometry.CourtSpec court, int sideSign) {
		return predictTrajectory(shuttle.getPos(), shuttle.getPhysicsVelocity(),
				shuttle.isSmashShot(), shuttle.getSmashFlightTicks(), court, sideSign);
	}

	/**
	 * 基于 {@link BadmintonPhysics#advanceSingleTick} 的高保真落点与迎击点预测（前瞻 240 tick）：
	 * 与 {@code ShuttlecockEntity} 使用完全一致的扣杀减阻计数、二次方阻尼及子步床面插值公式，
	 * 并确保高远球不会因采样窗口或中途锁定导致拦截点滞留网前。
	 */
	public static InterceptResult predictTrajectory(Vec3d startPos, Vec3d startVel,
												  boolean smashShot, int smashFlightTicks,
												  BadmintonCourtGeometry.CourtSpec court, int sideSign) {
		Vec3d p = startPos;
		Vec3d v = startVel;
		int smashTicks = smashFlightTicks;
		Vec3d maidAxis = court.uAxis().multiply(sideSign);
		Vec3d wAxis = court.wAxis();

		boolean enteredSide = p.subtract(court.center).dotProduct(maidAxis) >= 0.05;
		Vec3d best = p;
		Vec3d latestOnSide = enteredSide ? p : null;
		boolean lockedIntercept = false;
		double landU = 0.0;
		double landW = 0.0;
		boolean hasGroundLanding = false;
		for (int t = 0; t < BadmintonPhysics.MAX_PREDICTION_TICKS; t++) {
			BadmintonPhysics.StepResult step = BadmintonPhysics.advanceSingleTick(
					p, v, smashShot, smashTicks, court.floorY);
			p = step.pos;
			v = step.vel;
			smashTicks = step.remainingSmashTicks;

			Vec3d relVec = p.subtract(court.center);
			double relU = relVec.dotProduct(maidAxis);
			if (relU >= 0.15) {
				enteredSide = true;
			}
			if (relU > 0.35) {
				latestOnSide = p;
			}
			double midY = p.y + BadmintonPhysics.SHUTTLE_RADIUS;
			if (!lockedIntercept && relU > 0.35 && midY <= court.floorY + 2.35 && midY >= court.floorY + 0.15) {
				best = p;
				if (midY <= court.floorY + 1.30 && v.y <= 0.05) {
					lockedIntercept = true;
				}
			}
			if (step.landed) {
				Vec3d exactLand = step.landPos;
				Vec3d exactRel = exactLand.subtract(court.center);
				double exactRelU = exactRel.dotProduct(maidAxis);
				if (exactRelU >= -0.25) {
					enteredSide = true;
				}
				if (!lockedIntercept) {
					best = new Vec3d(exactLand.x, court.floorY, exactLand.z);
				}
				landU = exactRelU;
				landW = exactRel.dotProduct(wAxis);
				hasGroundLanding = true;
				break;
			}
		}
		if (!hasGroundLanding) {
			if (!enteredSide && v.dotProduct(maidAxis) > 0.02) {
				enteredSide = true;
			}
			if (!lockedIntercept && latestOnSide != null) {
				best = latestOnSide;
			}
		}
		// 若中段锁定点仍显著浅于真实后场落点，自动向真实落点收敛，绝不在中场停步放掉后场高远球
		double bestRelU = best.subtract(court.center).dotProduct(maidAxis);
		double bestRelW = best.subtract(court.center).dotProduct(wAxis);
		double aimU = bestRelU + 0.45;
		if (hasGroundLanding && landU > 0.75) {
			if (landU - bestRelU > 0.40) {
				aimU = Math.max(aimU, landU + 0.20);
			}
			bestRelW = MathHelper.lerp(0.55, bestRelW, landW);
		}
		double relU = MathHelper.clamp(aimU, 0.75, court.halfAlong + 2.8);
		double relW = MathHelper.clamp(bestRelW,
				-(court.halfAcrossDoubles + 2.2), court.halfAcrossDoubles + 2.2);
		Vec3d centerOnSide = court.center.add(maidAxis.multiply(relU)).add(wAxis.multiply(relW));
		return new InterceptResult(new Vec3d(centerOnSide.x, court.floorY, centerOnSide.z),
				enteredSide, landU, landW, hasGroundLanding);
	}

	private static UUID[] findBestAssignees(ServerWorld world, BadmintonCourtGeometry.CourtSpec court,
											int sideSign, Vec3d intercept, ScoreboardBlockEntity activeMatch) {
		UUID first = null;
		UUID second = null;
		double d1 = Double.MAX_VALUE;
		double d2 = Double.MAX_VALUE;

		if (activeMatch != null && activeMatch.isNoRulesMode()) {
			List<UUID> team = activeMatch.getNoRulesTeamCopy(sideSign);
			for (int i = 0; i < team.size(); i++) {
				Entity e = world.getEntity(team.get(i));
				if (e instanceof EntityMaid && e.isAlive()) {
					EntityMaid m = (EntityMaid) e;
					if (!(m.getMainHandStack().getItem() instanceof MaidBadmintonRacketItem)) {
						continue;
					}
					double distSq = Math.pow(m.getX() - intercept.x, 2) + Math.pow(m.getZ() - intercept.z, 2);
					if (distSq < d1) {
						d2 = d1;
						second = first;
						d1 = distSq;
						first = m.getUuid();
					} else if (distSq < d2) {
						d2 = distSq;
						second = m.getUuid();
					}
				}
			}
			return new UUID[]{first, second};
		}

		Vec3d uAxis = court.uAxis();
		Box box = Box.of(court.center, 56.0, 32.0, 56.0);
		List<EntityMaid> maids = world.getEntitiesByClass(EntityMaid.class, box,
				m -> m != null && m.isAlive()
						&& m.getMainHandStack().getItem() instanceof MaidBadmintonRacketItem
						&& m.getTask() != null && MaidBallSportsTask.UID.equals(m.getTask().getUid()));
		for (int i = 0; i < maids.size(); i++) {
			EntityMaid m = maids.get(i);
			int assigned = activeMatch != null ? activeMatch.assignedSideSign(m.getUuid()) : 0;
			int mSide = assigned != 0 ? assigned : (m.getPos().subtract(court.center).dotProduct(uAxis) >= 0.0 ? 1 : -1);
			if (mSide != sideSign) {
				continue;
			}
			double distSq = Math.pow(m.getX() - intercept.x, 2) + Math.pow(m.getZ() - intercept.z, 2);
			if (distSq < d1) {
				d2 = d1;
				second = first;
				d1 = distSq;
				first = m.getUuid();
			} else if (distSq < d2) {
				d2 = distSq;
				second = m.getUuid();
			}
		}
		return new UUID[]{first, second};
	}

	public static Vec3d computeDynamicSupportSpot(ServerWorld world, EntityMaid maid,
												  BadmintonCourtGeometry.CourtSpec court, int sideSign,
												  Vec3d baseSpot, Vec3d shuttlePos, boolean onOurHalf) {
		Vec3d uAxis = court.uAxis();
		Vec3d maidAxis = uAxis.multiply(sideSign);
		Vec3d wAxis = court.wAxis();
		double targetU = onOurHalf ? 5.6 : 6.4;
		if (shuttlePos != null) {
			double relW = shuttlePos.subtract(court.center).dotProduct(wAxis);
			double baseW = baseSpot.subtract(court.center).dotProduct(wAxis);
			double blendedW = MathHelper.lerp(0.28, baseW, MathHelper.clamp(relW, -court.halfAcrossDoubles, court.halfAcrossDoubles));
			Vec3d p = court.center.add(maidAxis.multiply(targetU)).add(wAxis.multiply(blendedW));
			Vec3d separated = applyTeammateSeparation(world, maid, new Vec3d(p.x, court.floorY, p.z));
			double safeU = MathHelper.clamp(separated.subtract(court.center).dotProduct(maidAxis), 1.1, court.halfAlong + 2.8);
			double safeW = MathHelper.clamp(separated.subtract(court.center).dotProduct(wAxis),
					-(court.halfAcrossDoubles + 2.0), court.halfAcrossDoubles + 2.0);
			Vec3d clamped = court.center.add(maidAxis.multiply(safeU)).add(wAxis.multiply(safeW));
			return new Vec3d(clamped.x, court.floorY, clamped.z);
		}
		return baseSpot;
	}

	private static Vec3d applyTeammateSeparation(ServerWorld world, EntityMaid self, Vec3d desired) {
		List<EntityMaid> nearby = world.getEntitiesByClass(EntityMaid.class,
				self.getBoundingBox().expand(2.8, 2.0, 2.8),
				other -> other != self && other.isAlive()
						&& other.getMainHandStack().getItem() instanceof MaidBadmintonRacketItem);
		if (nearby.isEmpty()) {
			return desired;
		}
		double pushX = 0.0;
		double pushZ = 0.0;
		for (int i = 0; i < nearby.size(); i++) {
			EntityMaid other = nearby.get(i);
			double dx = desired.x - other.getX();
			double dz = desired.z - other.getZ();
			double distSq = dx * dx + dz * dz;
			if (distSq < 0.001) {
				pushX += (self.getUuid().hashCode() & 1) == 0 ? 0.8 : -0.8;
			} else if (distSq < 6.25) {
				double dist = Math.sqrt(distSq);
				double factor = (2.5 - dist) / 2.5 * 0.7;
				pushX += (dx / dist) * factor;
				pushZ += (dz / dist) * factor;
			}
		}
		return new Vec3d(desired.x + pushX, desired.y, desired.z + pushZ);
	}
}
