package com.whale.ballsports.compat.maid.badminton;

import com.whale.ballsports.compat.maid.MaidBallSportsTask;
import com.whale.ballsports.compat.maid.MaidPingPongData;
import com.whale.ballsports.compat.maid.MaidPingPongDifficulty;
import com.whale.ballsports.compat.maid.MaidPingPongExtension;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity;
import com.whale.ballsports.sport.badminton.item.BadmintonRacketItem;
import com.whale.ballsports.sport.badminton.item.MaidBadmintonRacketItem;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import com.whale.ballsports.sport.badminton.physics.BadmintonPhysics;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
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
		public final UUID designatedStrikerUuid;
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
			this.designatedStrikerUuid = primaryAssignee;
			this.primaryAssignee = primaryAssignee;
			this.secondaryAssignee = secondaryAssignee;
			this.landU = landU;
			this.landW = landW;
			this.landTick = landTick;
			this.hasGroundLanding = hasGroundLanding;
		}

		public ShotPlan withAssignees(UUID newPrimary, UUID newSecondary) {
			return new ShotPlan(
					this.shotRevision, this.sideSign, this.createdTick,
					this.posTable, this.velTable, this.simLength,
					this.standPos, this.standTick, this.lowScoopShot,
					this.hasJumpSmashWindow, this.jumpSmashPos, this.jumpTakeoffSpot, this.jumpSmashTick,
					this.incomingOnSide, newPrimary, newSecondary,
					this.landU, this.landW, this.landTick, this.hasGroundLanding);
		}

		public boolean isDesignatedStriker(UUID uuid) {
			return uuid != null && uuid.equals(this.designatedStrikerUuid);
		}

		public boolean isAssigned(UUID uuid) {
			return isDesignatedStriker(uuid);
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
			if (existing.designatedStrikerUuid != null) {
				Entity strikerEntity = world.getEntity(existing.designatedStrikerUuid);
				if (strikerEntity instanceof EntityMaid && strikerEntity.isAlive()
						&& ((EntityMaid) strikerEntity).getMainHandStack().getItem() instanceof MaidBadmintonRacketItem) {
					return existing;
				}
				UUID[] repaired = findBestAssignees(world, court, sideSign, existing, activeMatch);
				ShotPlan rebound = existing.withAssignees(repaired[0], repaired[1]);
				CACHE.put(shuttle.getUuid(), rebound);
				return rebound;
			}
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
		UUID[] pair = findBestAssignees(world, court, sideSign, base, activeMatch);
		ShotPlan bound = base.withAssignees(pair[0], pair[1]);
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
											int sideSign, ShotPlan plan, ScoreboardBlockEntity activeMatch) {
		UUID first = null;
		UUID second = null;
		double s1 = Double.MAX_VALUE;
		double s2 = Double.MAX_VALUE;

		Vec3d uAxis = court.uAxis();
		Vec3d maidAxis = uAxis.multiply(sideSign);
		Vec3d wAxis = court.wAxis();
		double standU = plan.standPos.subtract(court.center).dotProduct(maidAxis);
		double standW = plan.standPos.subtract(court.center).dotProduct(wAxis);

		if (activeMatch != null && activeMatch.isNoRulesMode()) {
			List<UUID> team = activeMatch.getNoRulesTeamCopy(sideSign);
			for (int i = 0; i < team.size(); i++) {
				Entity e = world.getEntity(team.get(i));
				if (e instanceof EntityMaid && e.isAlive()) {
					EntityMaid m = (EntityMaid) e;
					if (!(m.getMainHandStack().getItem() instanceof MaidBadmintonRacketItem)) {
						continue;
					}
					double sc = scoreStrikerCandidate(m, court, maidAxis, wAxis, plan, standU, standW);
					if (sc < s1) {
						s2 = s1;
						second = first;
						s1 = sc;
						first = m.getUuid();
					} else if (sc < s2) {
						s2 = sc;
						second = m.getUuid();
					}
				}
			}
			return new UUID[]{first, second};
		}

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
			double sc = scoreStrikerCandidate(m, court, maidAxis, wAxis, plan, standU, standW);
			if (sc < s1) {
				s2 = s1;
				second = first;
				s1 = sc;
				first = m.getUuid();
			} else if (sc < s2) {
				s2 = sc;
				second = m.getUuid();
			}
		}
		return new UUID[]{first, second};
	}

	private static double scoreStrikerCandidate(EntityMaid m, BadmintonCourtGeometry.CourtSpec court,
												Vec3d maidAxis, Vec3d wAxis, ShotPlan plan,
												double standU, double standW) {
		MaidPingPongDifficulty diff = MaidPingPongDifficulty.NORMAL;
		try {
			diff = m.getOrCreateData(MaidPingPongExtension.PINGPONG_DATA, MaidPingPongData.DEFAULT).difficulty();
		} catch (Throwable ignored) {
		}
		boolean canJump = plan.hasJumpSmashWindow && plan.jumpTakeoffSpot != null
				&& (diff == MaidPingPongDifficulty.HARD || diff == MaidPingPongDifficulty.LUNATIC || diff == MaidPingPongDifficulty.GODLIKE);
		Vec3d target = canJump ? plan.jumpTakeoffSpot : plan.standPos;
		double dist = Math.hypot(m.getX() - target.x, m.getZ() - target.z);
		double speed = Math.max(0.28, BadmintonMaidProfile.moveSpeed(diff) * (canJump ? 1.05 : 1.0));
		double eta = dist / speed;

		Vec3d mRel = m.getPos().subtract(court.center);
		double mU = mRel.dotProduct(maidAxis);
		double mW = mRel.dotProduct(wAxis);

		// 分区权责加权：前场球优先网前队员，后场球优先后场队员，同侧半区优先
		double zoneBias = 0.0;
		if (standU < 6.5) {
			if (mU < 6.5) {
				zoneBias -= 1.8;
			} else if (mU >= 7.0) {
				zoneBias += 1.2;
			}
		} else {
			if (mU >= 6.5) {
				zoneBias -= 1.8;
			} else if (mU < 5.5) {
				zoneBias += 1.2;
			}
		}
		if (Math.abs(standW) > 0.75) {
			zoneBias += (standW * mW >= 0.0) ? -0.75 : 0.65;
		}
		return eta + zoneBias;
	}

	public static Vec3d computeDynamicSupportSpot(ServerWorld world, EntityMaid maid,
												  BadmintonCourtGeometry.CourtSpec court, int sideSign,
												  Vec3d baseSpot, Vec3d shuttlePos, Vec3d shuttleVel,
												  ShotPlan plan, boolean onOurHalf, boolean doubles) {
		Vec3d uAxis = court.uAxis();
		Vec3d maidAxis = uAxis.multiply(sideSign);
		Vec3d wAxis = court.wAxis();

		Vec3d strikerTarget = null;
		double targetU = 6.2;
		double baseW = baseSpot.subtract(court.center).dotProduct(wAxis);
		double targetW = baseW;

		if (doubles) {
			if (onOurHalf && plan != null) {
				boolean useJumpRef = plan.hasJumpSmashWindow && plan.jumpTakeoffSpot != null;
				strikerTarget = useJumpRef ? plan.jumpTakeoffSpot : plan.standPos;
				double strikerU = strikerTarget.subtract(court.center).dotProduct(maidAxis);
				double strikerW = strikerTarget.subtract(court.center).dotProduct(wAxis);
				boolean heavyOpponentAttack = shuttleVel != null && shuttleVel.y < -0.045 && strikerU >= 5.6 && strikerU < 7.2 && !useJumpRef;
				if (heavyOpponentAttack) {
					// 防守左右平行站位
					targetU = 7.6;
					targetW = strikerW >= 0.0 ? -3.0 : 3.0;
				} else if (strikerU >= 6.8) {
					// 队友退居后场强攻/拉吊 -> 我方推进网前中路封网
					targetU = 3.9;
					targetW = MathHelper.clamp(strikerW * 0.30, -1.6, 1.6);
				} else if (strikerU < 5.6) {
					// 队友扑前处理网前球 -> 我方退守中后场补位
					targetU = 8.6;
					targetW = MathHelper.clamp(-strikerW * 0.25, -1.8, 1.8);
				} else {
					// 中场平抽转左右平行防守
					targetU = 7.5;
					targetW = strikerW >= 0.0 ? -3.0 : 3.0;
				}
			} else if (shuttlePos != null) {
				double sW = shuttlePos.subtract(court.center).dotProduct(wAxis);
				boolean liftedHighToOpponent = shuttleVel != null && shuttleVel.y > 0.16;
				if (liftedHighToOpponent) {
					// 我方挑高给对方 -> 双打左右平行防守
					targetU = 7.6;
					targetW = baseW >= 0.0 ? 3.0 : -3.0;
				} else {
					// 我方进攻下压/平抽 -> 双打前后进攻阵型（近网者守前，靠后者守后）
					EntityMaid partner = findNearestTeammate(world, maid, court, sideSign);
					double myU = maid.getPos().subtract(court.center).dotProduct(maidAxis);
					boolean takeFront;
					if (partner != null) {
						double mateU = partner.getPos().subtract(court.center).dotProduct(maidAxis);
						takeFront = Math.abs(myU - mateU) > 0.4 ? (myU < mateU) : (maid.getUuid().compareTo(partner.getUuid()) < 0);
					} else {
						takeFront = baseW >= 0.0;
					}
					if (takeFront) {
						targetU = 3.9;
						targetW = MathHelper.clamp(sW * 0.28, -1.6, 1.6);
					} else {
						targetU = 8.7;
						targetW = MathHelper.clamp(-sW * 0.25, -1.8, 1.8);
					}
				}
			}
		} else {
			targetU = onOurHalf ? 5.8 : 6.4;
			if (shuttlePos != null) {
				double relW = shuttlePos.subtract(court.center).dotProduct(wAxis);
				targetW = MathHelper.lerp(0.28, baseW, MathHelper.clamp(relW, -court.halfAcrossDoubles, court.halfAcrossDoubles));
			}
		}

		Vec3d rawDesired = court.center.add(maidAxis.multiply(targetU)).add(wAxis.multiply(targetW));
		Vec3d separated = applyTeammateSeparation(world, maid, new Vec3d(rawDesired.x, court.floorY, rawDesired.z), strikerTarget);
		double safeU = MathHelper.clamp(separated.subtract(court.center).dotProduct(maidAxis), 1.2, court.halfAlong + 2.4);
		double safeW = MathHelper.clamp(separated.subtract(court.center).dotProduct(wAxis),
				-(court.halfAcrossDoubles + 1.8), court.halfAcrossDoubles + 1.8);
		Vec3d clamped = court.center.add(maidAxis.multiply(safeU)).add(wAxis.multiply(safeW));
		return new Vec3d(clamped.x, court.floorY, clamped.z);
	}

	private static EntityMaid findNearestTeammate(ServerWorld world, EntityMaid self,
													BadmintonCourtGeometry.CourtSpec court, int sideSign) {
		Vec3d uAxis = court.uAxis();
		List<EntityMaid> nearby = world.getEntitiesByClass(EntityMaid.class,
				Box.of(court.center, 44.0, 20.0, 44.0),
				other -> other != self && other.isAlive()
						&& other.getMainHandStack().getItem() instanceof MaidBadmintonRacketItem);
		EntityMaid best = null;
		double bestDist = Double.MAX_VALUE;
		for (int i = 0; i < nearby.size(); i++) {
			EntityMaid other = nearby.get(i);
			int oSide = other.getPos().subtract(court.center).dotProduct(uAxis) >= 0.0 ? 1 : -1;
			if (oSide != sideSign) {
				continue;
			}
			double d = self.squaredDistanceTo(other);
			if (d < bestDist) {
				bestDist = d;
				best = other;
			}
		}
		return best;
	}

	private static Vec3d applyTeammateSeparation(ServerWorld world, EntityMaid self, Vec3d desired, Vec3d strikerTarget) {
		double minSep = 2.45;
		double minSepSq = minSep * minSep;
		double pushX = 0.0;
		double pushZ = 0.0;
		if (strikerTarget != null) {
			double dx = desired.x - strikerTarget.x;
			double dz = desired.z - strikerTarget.z;
			double distSq = dx * dx + dz * dz;
			if (distSq < 0.001) {
				pushX += (self.getUuid().hashCode() & 1) == 0 ? 1.8 : -1.8;
			} else if (distSq < minSepSq) {
				double dist = Math.sqrt(distSq);
				double factor = (minSep - dist);
				pushX += (dx / dist) * factor;
				pushZ += (dz / dist) * factor;
			}
		}
		List<EntityMaid> nearby = world.getEntitiesByClass(EntityMaid.class,
				self.getBoundingBox().expand(3.2, 2.0, 3.2),
				other -> other != self && other.isAlive()
						&& other.getMainHandStack().getItem() instanceof MaidBadmintonRacketItem);
		for (int i = 0; i < nearby.size(); i++) {
			EntityMaid other = nearby.get(i);
			double dx = (desired.x + pushX) - other.getX();
			double dz = (desired.z + pushZ) - other.getZ();
			double distSq = dx * dx + dz * dz;
			if (distSq < 0.001) {
				pushX += (self.getUuid().hashCode() & 1) == 0 ? 1.4 : -1.4;
			} else if (distSq < minSepSq) {
				double dist = Math.sqrt(distSq);
				double factor = (minSep - dist) * 0.90;
				pushX += (dx / dist) * factor;
				pushZ += (dz / dist) * factor;
			}
		}
		List<PlayerEntity> nearbyPlayers = world.getEntitiesByClass(PlayerEntity.class,
				self.getBoundingBox().expand(3.2, 2.0, 3.2),
				p -> !p.isSpectator() && p.isAlive() && BadmintonRacketItem.isHoldingPlayerRacket(p));
		for (int i = 0; i < nearbyPlayers.size(); i++) {
			PlayerEntity mate = nearbyPlayers.get(i);
			double dx = (desired.x + pushX) - mate.getX();
			double dz = (desired.z + pushZ) - mate.getZ();
			double distSq = dx * dx + dz * dz;
			if (distSq < 0.001) {
				pushX += (self.getUuid().hashCode() & 1) == 0 ? 1.6 : -1.6;
			} else if (distSq < minSepSq) {
				double dist = Math.sqrt(distSq);
				double factor = (minSep - dist);
				pushX += (dx / dist) * factor;
				pushZ += (dz / dist) * factor;
			}
		}
		return new Vec3d(desired.x + pushX, desired.y, desired.z + pushZ);
	}
}
