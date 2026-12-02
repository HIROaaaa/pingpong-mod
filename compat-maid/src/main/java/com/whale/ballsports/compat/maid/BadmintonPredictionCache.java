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

import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 羽毛球女仆击球瞬间锁定飞行计划 {@link ShotPlan} 与多拍协作计算器：
 * 仅在 {@code (shuttleUuid, shotRevision)} 变化（发球/击球/擦网弹偏）时一次性完整推演最多 240 tick 轨迹，
 * 缓存完整位置/速度表、站立迎击点、空中跳杀窗口点与精确着地坐标，回合内严禁每 tick 重算漂移。
 */
public final class BadmintonPredictionCache {

	public static final class ShotPlan {
		public final int shotRevision;
		public final int sideSign;
		public final long createdTick;
		public final Vec3d[] posTable;
		public final Vec3d[] velTable;
		public final int simLength;
		public final Vec3d standPos;
		public final int standTick;
		public final Vec3d interceptPos;
		public final boolean lowScoopShot;
		public final boolean hasJumpSmashWindow;
		public final Vec3d jumpSmashPos;
		public final Vec3d jumpTakeoffSpot;
		public final int jumpSmashTick;
		public final boolean incomingOnSide;
		public final UUID primaryAssignee;
		public final UUID secondaryAssignee;
		public final double landU;
		public final double landW;
		public final int landTick;
		public final boolean hasGroundLanding;

		public ShotPlan(int shotRevision, int sideSign, long createdTick,
						Vec3d[] posTable, Vec3d[] velTable, int simLength,
						Vec3d standPos, int standTick, boolean lowScoopShot,
						boolean hasJumpSmashWindow, Vec3d jumpSmashPos, Vec3d jumpTakeoffSpot, int jumpSmashTick,
						boolean incomingOnSide, UUID primaryAssignee, UUID secondaryAssignee,
						double landU, double landW, int landTick, boolean hasGroundLanding) {
			this.shotRevision = shotRevision;
			this.sideSign = sideSign;
			this.createdTick = createdTick;
			this.posTable = posTable;
			this.velTable = velTable;
			this.simLength = simLength;
			this.standPos = standPos;
			this.standTick = standTick;
			this.interceptPos = standPos;
			this.lowScoopShot = lowScoopShot;
			this.hasJumpSmashWindow = hasJumpSmashWindow;
			this.jumpSmashPos = jumpSmashPos;
			this.jumpTakeoffSpot = jumpTakeoffSpot;
			this.jumpSmashTick = jumpSmashTick;
			this.incomingOnSide = incomingOnSide;
			this.primaryAssignee = primaryAssignee;
			this.secondaryAssignee = secondaryAssignee;
			this.landU = landU;
			this.landW = landW;
			this.landTick = landTick;
			this.hasGroundLanding = hasGroundLanding;
		}

		public boolean isAssigned(UUID uuid) {
			return uuid != null && (uuid.equals(this.primaryAssignee) || uuid.equals(this.secondaryAssignee));
		}

		public int ticksLeftForStand(long nowTick) {
			return (int) ((this.createdTick + this.standTick) - nowTick);
		}

		public int ticksLeftForJumpSmash(long nowTick) {
			return (int) ((this.createdTick + this.jumpSmashTick) - nowTick);
		}

		public Vec3d predictedPosAt(long nowTick) {
			if (this.posTable == null || this.posTable.length == 0) {
				return this.standPos;
			}
			int idx = MathHelper.clamp((int) (nowTick - this.createdTick), 0, this.simLength);
			return this.posTable[idx];
		}
	}

	private static final ConcurrentHashMap<UUID, ShotPlan> CACHE = new ConcurrentHashMap<UUID, ShotPlan>();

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

	/**
	 * 获取或一次性生成锁定在 {@code (shuttleUuid, shotRevision)} 上的 {@link ShotPlan}。
	 */
	public static ShotPlan getOrCompute(ServerWorld world, ShuttlecockEntity shuttle,
										BadmintonCourtGeometry.CourtSpec court, int sideSign,
										ScoreboardBlockEntity activeMatch) {
		if (world == null || shuttle == null || court == null) {
			return null;
		}
		int shotRev = shuttle.getShotRevision();
		ShotPlan existing = CACHE.get(shuttle.getUuid());
		if (existing != null && existing.shotRevision == shotRev && existing.sideSign == sideSign
				&& !shuttle.isAwaitingServe()) {
			return existing;
		}
		long now = world.getTime();
		if (CACHE.size() > 64) {
			Iterator<Map.Entry<UUID, ShotPlan>> it = CACHE.entrySet().iterator();
			while (it.hasNext()) {
				Map.Entry<UUID, ShotPlan> e = it.next();
				if ((now - e.getValue().createdTick) > 300L) {
					it.remove();
				}
			}
		}
		ShotPlan base = computeShotPlan(shuttle.getPos(), shuttle.getPhysicsVelocity(),
				shuttle.isSmashShot(), shuttle.getSmashFlightTicks(),
				court, sideSign, now, shotRev);
		UUID[] pair = findBestAssignees(world, court, sideSign, base.standPos, activeMatch);
		ShotPlan bound = new ShotPlan(
				base.shotRevision, base.sideSign, base.createdTick,
				base.posTable, base.velTable, base.simLength,
				base.standPos, base.standTick, base.lowScoopShot,
				base.hasJumpSmashWindow, base.jumpSmashPos, base.jumpTakeoffSpot, base.jumpSmashTick,
				base.incomingOnSide, pair[0], pair[1],
				base.landU, base.landW, base.landTick, base.hasGroundLanding);
		CACHE.put(shuttle.getUuid(), bound);
		return bound;
	}

	/**
	 * 兼容与离线数值验证入口：调用共享 {@link BadmintonPhysics#advanceSingleTick}
	 * 一次性完整推演最多 240 tick 并输出确定性 {@link ShotPlan}。
	 */
	public static ShotPlan computeShotPlan(Vec3d startPos, Vec3d startVel,
										   boolean smashShot, int smashFlightTicks,
										   BadmintonCourtGeometry.CourtSpec court, int sideSign,
										   long nowTick, int shotRevision) {
		Vec3d p = startPos;
		Vec3d v = startVel;
		int smashTicks = smashFlightTicks;
		Vec3d maidAxis = court.uAxis().multiply(sideSign);
		Vec3d wAxis = court.wAxis();

		int maxTicks = BadmintonPhysics.MAX_PREDICTION_TICKS;
		Vec3d[] posBuf = new Vec3d[maxTicks + 1];
		Vec3d[] velBuf = new Vec3d[maxTicks + 1];
		posBuf[0] = p;
		velBuf[0] = v;
		int simLen = 0;

		boolean enteredSide = p.subtract(court.center).dotProduct(maidAxis) >= 0.05;
		Vec3d bestStand = p;
		int bestStandTick = 0;
		Vec3d latestOnSide = enteredSide ? p : null;
		int latestOnSideTick = 0;
		boolean lockedStand = false;

		boolean hasJumpSmash = false;
		Vec3d bestJumpPos = null;
		Vec3d bestJumpTakeoff = null;
		int bestJumpTick = 0;
		double bestJumpHeightScore = Double.MAX_VALUE;

		double landU = 0.0;
		double landW = 0.0;
		int landTick = maxTicks;
		boolean hasGroundLanding = false;

		for (int t = 1; t <= maxTicks; t++) {
			BadmintonPhysics.StepResult step = BadmintonPhysics.advanceSingleTick(
					p, v, smashShot, smashTicks, court.floorY);
			p = step.pos;
			v = step.vel;
			smashTicks = step.remainingSmashTicks;
			posBuf[t] = p;
			velBuf[t] = v;
			simLen = t;

			Vec3d relVec = p.subtract(court.center);
			double relU = relVec.dotProduct(maidAxis);
			double relW = relVec.dotProduct(wAxis);
			if (relU >= 0.15) {
				enteredSide = true;
			}
			if (relU > 0.35) {
				latestOnSide = p;
				latestOnSideTick = t;
			}

			double midY = p.y + BadmintonPhysics.SHUTTLE_RADIUS;
			// 空中跳杀窗口扫描：己方半场 relU ∈ [1.1, halfAlong - 0.5] 且绝对高度 y ∈ [floorY + 2.15, floorY + 3.55]
			double heightAboveFloor = midY - court.floorY;
			if (relU >= 1.1 && relU <= court.halfAlong - 0.5
					&& Math.abs(relW) <= court.halfAcrossDoubles + 0.6
					&& heightAboveFloor >= 2.15 && heightAboveFloor <= 3.55
					&& v.y <= 0.18) {
				double score = Math.abs(heightAboveFloor - 2.85) + (t < 4 ? 1.5 : 0.0);
				if (!hasJumpSmash || score < bestJumpHeightScore) {
					hasJumpSmash = true;
					bestJumpHeightScore = score;
					bestJumpPos = p;
					bestJumpTick = t;
					double takeoffU = MathHelper.clamp(relU + 0.45, 0.90, court.halfAlong + 1.5);
					double takeoffW = MathHelper.clamp(relW,
							-(court.halfAcrossDoubles + 1.0), court.halfAcrossDoubles + 1.0);
					Vec3d takeoffWorld = court.center.add(maidAxis.multiply(takeoffU)).add(wAxis.multiply(takeoffW));
					bestJumpTakeoff = new Vec3d(takeoffWorld.x, court.floorY, takeoffWorld.z);
				}
			}

			if (!lockedStand && relU > 0.35 && midY <= court.floorY + 2.25 && midY >= court.floorY + 0.25) {
				bestStand = p;
				bestStandTick = t;
				if (midY <= court.floorY + 1.35 && v.y <= 0.05) {
					lockedStand = true;
				}
			}

			if (step.landed) {
				Vec3d exactLand = step.landPos;
				Vec3d exactRel = exactLand.subtract(court.center);
				double exactRelU = exactRel.dotProduct(maidAxis);
				if (exactRelU >= -0.25) {
					enteredSide = true;
				}
				if (!lockedStand) {
					bestStand = new Vec3d(exactLand.x, court.floorY, exactLand.z);
					bestStandTick = Math.max(1, t - 1);
				}
				landU = exactRelU;
				landW = exactRel.dotProduct(wAxis);
				landTick = t;
				hasGroundLanding = true;
				break;
			}
		}

		if (!hasGroundLanding) {
			if (!enteredSide && v.dotProduct(maidAxis) > 0.02) {
				enteredSide = true;
			}
			if (!lockedStand && latestOnSide != null) {
				bestStand = latestOnSide;
				bestStandTick = latestOnSideTick;
			}
		}

		boolean lowScoopShot = (bestStand.y + BadmintonPhysics.SHUTTLE_RADIUS) <= court.floorY + 1.15;
		// 站位保持在击球点身后 0.55 格（严禁站死在球体垂直正下方），并保证深后场高远球充分追到真落点
		double bestRelU = bestStand.subtract(court.center).dotProduct(maidAxis);
		double bestRelW = bestStand.subtract(court.center).dotProduct(wAxis);
		double aimU = bestRelU + 0.55;
		if (hasGroundLanding && landU > 0.75) {
			if (landU - bestRelU > 0.40) {
				aimU = Math.max(aimU, landU + 0.35);
			}
			bestRelW = MathHelper.lerp(0.55, bestRelW, landW);
		}
		double relU = MathHelper.clamp(aimU, 0.75, court.halfAlong + 2.8);
		double relW = MathHelper.clamp(bestRelW,
				-(court.halfAcrossDoubles + 2.2), court.halfAcrossDoubles + 2.2);
		Vec3d standWorld = court.center.add(maidAxis.multiply(relU)).add(wAxis.multiply(relW));
		Vec3d standPos = new Vec3d(standWorld.x, court.floorY, standWorld.z);

		return new ShotPlan(
				shotRevision, sideSign, nowTick,
				Arrays.copyOf(posBuf, simLen + 1),
				Arrays.copyOf(velBuf, simLen + 1),
				simLen,
				standPos, bestStandTick, lowScoopShot,
				hasJumpSmash, bestJumpPos, bestJumpTakeoff, bestJumpTick,
				enteredSide, null, null,
				landU, landW, landTick, hasGroundLanding);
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
