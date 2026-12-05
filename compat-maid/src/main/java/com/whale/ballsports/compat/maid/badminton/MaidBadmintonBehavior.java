package com.whale.ballsports.compat.maid.badminton;

import com.whale.ballsports.compat.maid.MaidPingPongCompat;
import com.whale.ballsports.compat.maid.MaidPingPongData;
import com.whale.ballsports.compat.maid.MaidPingPongDifficulty;
import com.whale.ballsports.compat.maid.MaidPingPongExtension;
import com.whale.ballsports.compat.maid.core.MaidDoublesClaim;
import com.whale.ballsports.compat.maid.core.MaidMotionController;
import com.whale.ballsports.compat.maid.core.MaidTacticalMemory;
import com.whale.ballsports.compat.maid.core.MaidTacticsSupport;
import com.whale.ballsports.compat.maid.core.OppSnapshot;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.MaidSchedule;
import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.task.MaidCheckRateTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.google.common.collect.ImmutableMap;
import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.core.client.EntityAnimCache;
import com.whale.ballsports.core.match.MatchBallHelper;
import com.whale.ballsports.core.match.MatchStamina;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.core.match.ScoreboardMatchRegistry;
import com.whale.ballsports.core.net.ModNetworking;
import com.whale.ballsports.core.server.PaddlePoseTracker;
import com.whale.ballsports.core.util.PlayerHand;
import com.whale.ballsports.core.util.StrokeType;
import com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity;
import com.whale.ballsports.sport.badminton.item.BadmintonRacketItem;
import com.whale.ballsports.sport.badminton.item.MaidBadmintonRacketItem;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import com.whale.ballsports.sport.badminton.physics.BadmintonPhysics;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.brain.MemoryModuleType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 车万女仆羽毛球 AI 行为：
 * - 统一委托 {@link MaidMotionController} 消除近点绕圈打转，并针对 5 档难度提供独立反应延迟、移速与分层失误；
 * - GODLIKE（逆天）接入 {@link MaidGodlikeTactics} 实现对手实时位置/速度感知、回头球与贴线绝杀；
 * - 遵守记分牌「比赛体力机制」，低体力时仅施加柔和惩罚、GODLIKE 拥有 0.35 倍体能抗性优势。
 */
public class MaidBadmintonBehavior extends MaidCheckRateTask {

	private static final double HIT_REACH = 2.45;
	private static final double DESPERATION_HIT_REACH = 2.85;
	private static final double SWEET_SPOT_REACH = 1.50;
	private static final double JUMP_SMASH_REACH = 3.00;
	private static final double JUMP_SMASH_SWEET_SPOT = 1.80;
	private static final double SERVE_TOSS_HIT_REACH = 2.15;
	private static final double RACKET_HAND_BODY_OFFSET = 0.34;

	private enum JumpSmashState {
		NONE,
		WINDUP,
		AIRBORNE_RISING
	}

	private enum ErrorKind {
		NONE,
		NET_FAULT,
		OUT_OF_BOUNDS
	}

	private final MaidMotionController.MotionState motionState = new MaidMotionController.MotionState();
	private final Map<UUID, Vec3d> oppPrevPos = new HashMap<UUID, Vec3d>();
	private final MaidTacticalMemory godlikeMemory = new MaidTacticalMemory();

	private int hitCooldownTicks;
	private int reactionDelayTicks;
	private int serveCooldownTicks;
	private int jumpSmashLockTicks;
	private int maidSideSign = 1;
	private UUID lastObservedHitter;
	private UUID activeShuttleUuid;
	private int observedShotRevision = -1;
	private int lastReactionShotRev = -1;
	private UUID rolledErrorShuttleUuid;
	private int rolledErrorRevision = -1;
	private ErrorKind activeErrorKind = ErrorKind.NONE;
	private double lastGodlikeTargetU = 9.0;
	private double lastGodlikeTargetW = 0.0;
	private double lastHitRecoveryShade = 0.0;
	private boolean planJumpSmash;
	private JumpSmashState jumpSmashState = JumpSmashState.NONE;
	private double jumpSmashTakeoffY;
	private int jumpSmashAirTicks;
	private float smashMeter = 0.0F;
	private BlockPos observedMatchPos;
	private int observedMatchPhase = -1;
	private int observedMatchGames = -1;
	private boolean celebratingActive;
	private int celebrationGroundPauseTicks;
	private int sideSwitchWaitTicks;
	private int serveSettleTicks;
	private int serveApproachTicks;
	private int pendingMaidServeTicks;
	private boolean pendingMaidServeHigh;
	private boolean pendingMaidServeLowFlick;
	private int pendingMaidServeStyle;
	private int lastGodlikeServeStyle = -1;
	private StrokeType lastWindupSentStroke;
	private long lastWindupSentTick = -100L;
	private UUID claimShuttleUuid;
	private int claimShotRevision = -1;
	private MaidDoublesClaim.TeamBallClaim activeTeamClaim = MaidDoublesClaim.TeamBallClaim.MAID_CLAIM;
	private int partnerAwayTicks = 0;

	public MaidBadmintonBehavior() {
		super(ImmutableMap.of(), 2400, 2400);
		this.setMaxCheckRate(1);
	}

	@Override
	protected boolean shouldRun(ServerWorld world, EntityMaid maid) {
		if (!super.shouldRun(world, maid)) {
			return false;
		}
		return isValidState(world, maid);
	}

	@Override
	protected boolean shouldKeepRunning(ServerWorld world, EntityMaid maid, long time) {
		return isValidState(world, maid);
	}

	@Override
	protected void finishRunning(ServerWorld world, EntityMaid maid, long time) {
		forceBrakeAndStopNav(maid, true);
		maid.getBrain().forget(MemoryModuleType.LOOK_TARGET);
		MaidPingPongCompat.reclaimInvalidMatchBallsForMaid(maid);
		this.observedShotRevision = -1;
		this.lastReactionShotRev = -1;
		this.rolledErrorRevision = -1;
		this.rolledErrorShuttleUuid = null;
		this.activeErrorKind = ErrorKind.NONE;
		this.planJumpSmash = false;
		this.jumpSmashState = JumpSmashState.NONE;
		this.jumpSmashAirTicks = 0;
		this.motionState.reset();
		this.godlikeMemory.reset();
		this.lastHitRecoveryShade = 0.0;
		if (this.celebratingActive) {
			ScoreboardMatchRegistry.clearVictoryCelebrationEntity(world, maid);
			this.celebratingActive = false;
		}
		this.celebrationGroundPauseTicks = 0;
		this.sideSwitchWaitTicks = 0;
		this.serveSettleTicks = 0;
		this.serveApproachTicks = 0;
		this.pendingMaidServeTicks = 0;
		this.lastWindupSentStroke = null;
		this.claimShuttleUuid = null;
		this.claimShotRevision = -1;
		this.activeTeamClaim = MaidDoublesClaim.TeamBallClaim.MAID_CLAIM;
		this.partnerAwayTicks = 0;
	}

	private static void forceBrakeAndStopNav(EntityMaid maid, boolean dampHoriz) {
		MaidMotionController.forceBrakeAndStopNav(maid, dampHoriz);
	}

	private static void clearLegacyModSpeedEffect(EntityMaid maid) {
		net.minecraft.entity.effect.StatusEffectInstance inst =
				maid.getStatusEffect(net.minecraft.entity.effect.StatusEffects.SPEED);
		if (inst != null && !inst.shouldShowParticles() && inst.getDuration() <= 25) {
			maid.removeStatusEffect(net.minecraft.entity.effect.StatusEffects.SPEED);
		}
	}

	private boolean isValidState(ServerWorld world, EntityMaid maid) {
		return maid.canBrainMoving()
				&& maid.getMainHandStack().getItem() instanceof MaidBadmintonRacketItem
				&& BadmintonCourtGeometry.findCourtSpec(world, maid.getPos()) != null;
	}

	private static void ensureHomeMode(ServerWorld world, EntityMaid maid,
									   BadmintonCourtGeometry.CourtSpec court, int sideSign, BlockPos safeHomeBlock) {
		if (maid == null || safeHomeBlock == null) {
			return;
		}
		BlockPos curWork = maid.getSchedulePos().getWorkPos();
		boolean wrongWorkPos = curWork == null;
		if (!wrongWorkPos && court != null) {
			if (court.anchor.equals(curWork)) {
				wrongWorkPos = true;
			} else {
				Vec3d workVec = Vec3d.ofCenter(curWork).subtract(court.center);
				double workU = workVec.dotProduct(court.uAxis()) * sideSign;
				double workW = Math.abs(workVec.dotProduct(court.wAxis()));
				if (workU < 4.5 || workU > 9.5 || workW > 3.0 || Math.abs(curWork.getY() - Math.round(court.floorY)) > 2) {
					wrongWorkPos = true;
				}
			}
		}
		boolean wrongDim = world != null && !world.getRegistryKey().getValue().equals(maid.getSchedulePos().getDimension());
		boolean needInit = !maid.isHomeModeEnable()
				|| maid.getSchedule() != MaidSchedule.ALL
				|| !maid.getSchedulePos().isConfigured()
				|| wrongWorkPos
				|| wrongDim;
		if (needInit) {
			maid.setInSittingPose(false);
			maid.setSchedule(MaidSchedule.ALL);
			maid.setHomeModeEnable(true);
			maid.getSchedulePos().setWorkPos(safeHomeBlock);
			maid.getSchedulePos().setIdlePos(safeHomeBlock);
			maid.getSchedulePos().setSleepPos(safeHomeBlock);
			if (world != null) {
				maid.getSchedulePos().setDimension(world.getRegistryKey().getValue());
			}
			maid.getSchedulePos().setConfigured(true);
			maid.getSchedulePos().setHomeModeEnable(maid, safeHomeBlock);
			maid.setPositionTarget(safeHomeBlock, 36);
		} else if (!safeHomeBlock.equals(maid.getPositionTarget()) || maid.getPositionTargetRange() < 30.0F) {
			// TLM SchedulePos.tick 每 40 ticks 会用 MAID_WORK_RANGE(12) 覆写半径，及时恢复 36 格防拦截冲突
			maid.setPositionTarget(safeHomeBlock, 36);
		}
	}

	/**
	 * 将 Home 锚点锁定在己方半场中轴 u = 7.0 格处：
	 * 从该点出发到全场边角与底线外救球区（u ∈ [0.75, 15.3], |w| <= 8.5）的最大欧氏距离 < 11.9 格，
	 * 即使 TLM Default MaidWorkRange=12 触发也绝不会拉回或传送走正在追救底线球的女仆。
	 */
	private static BlockPos computeSafeHomeAnchor(EntityMaid maid, BadmintonCourtGeometry.CourtSpec court, int sideSign) {
		if (court != null) {
			Vec3d base = court.center.add(court.uAxis().multiply(sideSign * 7.0));
			return BlockPos.ofFloored(base.x, court.floorY, base.z);
		}
		return maid.getBlockPos();
	}

	@Override
	protected void keepRunning(ServerWorld world, EntityMaid maid, long time) {
		clearLegacyModSpeedEffect(maid);
		if ((maid.age % 10) == 0) {
			MaidPingPongCompat.reclaimInvalidMatchBallsForMaid(maid);
		}
		if (ScoreboardMatchRegistry.consumeMaidSmashReset(maid.getUuid())) {
			this.smashMeter = 0.0F;
		}
		if (this.hitCooldownTicks > 0) {
			this.hitCooldownTicks--;
		}
		if (this.reactionDelayTicks > 0) {
			this.reactionDelayTicks--;
		}
		if (this.serveCooldownTicks > 0) {
			this.serveCooldownTicks--;
		}
		if (this.jumpSmashLockTicks > 0) {
			this.jumpSmashLockTicks--;
		}

		BadmintonCourtGeometry.CourtSpec court = BadmintonCourtGeometry.findCourtSpec(world, maid.getPos());
		if (court == null) {
			return;
		}
		Vec3d celebFace = ScoreboardMatchRegistry.getCelebrationFacePos(world, maid.getUuid());
		if (celebFace != null) {
			this.celebratingActive = true;
			this.jumpSmashState = JumpSmashState.NONE;
			this.planJumpSmash = false;
			forceBrakeAndStopNav(maid, true);
			if (maid.isOnGround()) {
				Vec3d vel = maid.getVelocity();
				if (vel.x * vel.x + vel.z * vel.z > 0.002) {
					maid.setVelocity(vel.x * 0.25, vel.y, vel.z * 0.25);
				}
				this.celebrationGroundPauseTicks++;
				if (this.celebrationGroundPauseTicks >= 5) {
					this.celebrationGroundPauseTicks = 0;
					maid.getJumpControl().setActive();
					maid.setVelocity(maid.getVelocity().x, 0.42, maid.getVelocity().z);
					maid.velocityModified = true;
				}
			} else {
				this.celebrationGroundPauseTicks = 0;
			}
			lookAt(maid, celebFace);
			return;
		} else if (this.celebratingActive) {
			this.celebratingActive = false;
			this.celebrationGroundPauseTicks = 0;
		}
		Vec3d uAxis = court.uAxis();
		Vec3d wAxis = court.wAxis();

		MaidPingPongDifficulty diff = maid.getOrCreateData(
				MaidPingPongExtension.PINGPONG_DATA, MaidPingPongData.DEFAULT).difficulty();
		ScoreboardBlockEntity activeMatch = ScoreboardMatchRegistry.findActiveMatchNear(world, court.center);
		boolean staminaActive = activeMatch != null && activeMatch.isStaminaEnabled()
				&& activeMatch.isParticipant(maid.getUuid());
		float stamina = staminaActive ? ScoreboardMatchRegistry.getStamina(maid.getUuid()) : MatchStamina.MAX_STAMINA;

		float moveSpeed = BadmintonMaidProfile.moveSpeed(diff);
		if (staminaActive && stamina <= MatchStamina.EXHAUSTED_THRESHOLD && diff != MaidPingPongDifficulty.GODLIKE) {
			moveSpeed *= 0.85F;
		}

		if (activeMatch != null) {
			int phaseNow = activeMatch.getPhase();
			int gamesNow = activeMatch.getGamesA() + activeMatch.getGamesB();
			BlockPos posNow = activeMatch.getPos();
			if (!posNow.equals(this.observedMatchPos)
					|| phaseNow != this.observedMatchPhase
					|| (phaseNow == ScoreboardBlockEntity.PHASE_PLAYING && gamesNow != this.observedMatchGames)) {
				this.smashMeter = 0.0F;
				this.observedMatchPos = posNow;
				this.observedMatchPhase = phaseNow;
				this.observedMatchGames = gamesNow;
			}
		} else {
			this.observedMatchPos = null;
			this.observedMatchPhase = -1;
			this.observedMatchGames = -1;
		}

		LivingEntity opponent = findOpponent(world, maid, court, uAxis, activeMatch);
		int assigned = activeMatch != null ? activeMatch.assignedSideSign(maid.getUuid()) : 0;
		if (assigned != 0) {
			this.maidSideSign = assigned;
		} else if (opponent != null) {
			double oppU = opponent.getPos().subtract(court.center).dotProduct(uAxis);
			double myU = maid.getPos().subtract(court.center).dotProduct(uAxis);
			if (Math.abs(oppU) > 0.3 && ((myU >= 0.0) != (oppU >= 0.0) || !(opponent instanceof EntityMaid))) {
				this.maidSideSign = oppU >= 0.0 ? -1 : 1;
			} else if (opponent instanceof EntityMaid) {
				this.maidSideSign = maid.getUuid().compareTo(opponent.getUuid()) < 0 ? -1 : 1;
			} else {
				this.maidSideSign = oppU >= 0.0 ? -1 : 1;
			}
		} else {
			double myU = maid.getPos().subtract(court.center).dotProduct(uAxis);
			this.maidSideSign = myU >= 0.0 ? 1 : -1;
		}

		Vec3d maidAxis = uAxis.multiply(this.maidSideSign);
		Vec3d oppDir = maidAxis.multiply(-1.0);
		Vec3d rightAxis = oppDir.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();

		boolean scoredDoubles = activeMatch != null && activeMatch.isDoublesMode() && activeMatch.isParticipant(maid.getUuid());
		LivingEntity teammate = (activeMatch == null || !activeMatch.isNoRulesMode())
				? findBadmintonTeammate(world, maid, court, uAxis, this.maidSideSign, activeMatch)
				: null;
		boolean hasDoublesPartner = (activeMatch != null && activeMatch.isEffectiveBadmintonDoubles()) || teammate != null;
		double defaultLaneSign = scoredDoubles
				? (activeMatch.getBadmintonDoublesBoxSign(maid.getUuid()) >= 0 ? 1.0 : -1.0)
				: (teammate != null ? (maid.getUuid().compareTo(teammate.getUuid()) < 0 ? 1.0 : -1.0)
				: (((maid.getUuid().hashCode() & 1) == 0) ? 1.0 : -1.0));

		Vec3d readySpot;
		int[] noRulesSlot = activeMatch != null ? activeMatch.getNoRulesSlotInfo(maid.getUuid()) : null;
		if (noRulesSlot != null) {
			readySpot = BadmintonPredictionCache.computeCourtGridSpot(court, this.maidSideSign, noRulesSlot[0], noRulesSlot[1]);
		} else if (hasDoublesPartner && teammate != null) {
			readySpot = computeDoublesComplementaryWorldSpot(court, maidAxis, rightAxis, teammate, defaultLaneSign);
		} else if (scoredDoubles) {
			boolean slotOne = activeMatch.isSlotOne(maid.getUuid());
			double lane = slotOne ? 2.4 : -2.4;
			Vec3d p = court.center.add(maidAxis.multiply(6.8)).add(rightAxis.multiply(lane));
			readySpot = new Vec3d(p.x, court.floorY, p.z);
		} else if (hasDoublesPartner) {
			double lane = ((maid.getUuid().hashCode() & 1) == 0) ? 2.4 : -2.4;
			Vec3d p = court.center.add(maidAxis.multiply(6.8)).add(rightAxis.multiply(lane));
			readySpot = new Vec3d(p.x, court.floorY, p.z);
		} else {
			double shadeW = diff == MaidPingPongDifficulty.GODLIKE ? this.lastHitRecoveryShade : 0.0;
			Vec3d p = court.center.add(maidAxis.multiply(6.2)).add(rightAxis.multiply(shadeW));
			readySpot = new Vec3d(p.x, court.floorY, p.z);
		}
		ensureHomeMode(world, maid, court, this.maidSideSign, computeSafeHomeAnchor(maid, court, this.maidSideSign));

		// 更新女仆体力走路/疾跑持续消耗与静止恢复（间歇期免耗体并恢复；GODLIKE 拥有 0.35 倍低耗高恢复体能）
		boolean inIntermission = activeMatch != null && activeMatch.isIntermission();
		if (staminaActive) {
			float drainMul = ScoreboardMatchRegistry.getStaminaDrainMultiplier(world, maid.getUuid()) * diff.maidStaminaDrainScale();
			float recMul = diff.maidStaminaRecoverScale();
			if (inIntermission) {
				stamina = MatchStamina.recover(stamina, MatchStamina.IDLE_RECOVER_PER_TICK * recMul);
			} else {
				double hDelta = Math.hypot(maid.getX() - maid.prevX, maid.getZ() - maid.prevZ);
				double hVel = Math.hypot(maid.getVelocity().x, maid.getVelocity().z);
				double moveMag = Math.max(hDelta, hVel);
				if (moveMag > 0.22D) {
					stamina = MatchStamina.drain(stamina, MatchStamina.SPRINT_DRAIN_PER_TICK * 0.72F * drainMul);
				} else if (maid.isOnGround() && moveMag > MatchStamina.WALK_MOVE_DEADZONE) {
					stamina = MatchStamina.drain(stamina, MatchStamina.WALK_DRAIN_PER_TICK * 0.85F * drainMul);
				} else {
					stamina = MatchStamina.recover(stamina, MatchStamina.IDLE_RECOVER_PER_TICK * recMul);
				}
			}
			ScoreboardMatchRegistry.setStamina(world, maid.getUuid(), stamina);
		}

		ShuttlecockEntity shuttle = findActiveShuttle(world, court);
		if (shuttle == null) {
			this.smashMeter = 0.0F;
			this.activeShuttleUuid = null;
			this.observedShotRevision = -1;
			this.lastReactionShotRev = -1;
			this.rolledErrorRevision = -1;
			this.rolledErrorShuttleUuid = null;
			this.activeErrorKind = ErrorKind.NONE;
			this.planJumpSmash = false;
			this.jumpSmashState = JumpSmashState.NONE;
			this.jumpSmashAirTicks = 0;
			this.lastObservedHitter = null;
			this.lastWindupSentStroke = null;
			this.claimShuttleUuid = null;
			this.claimShotRevision = -1;
			this.activeTeamClaim = MaidDoublesClaim.TeamBallClaim.MAID_CLAIM;
			this.partnerAwayTicks = 0;
			this.godlikeMemory.reset();
			boolean isServer = isAssignedServer(maid, court, uAxis, activeMatch, opponent);
			boolean rightBox = activeMatch == null || activeMatch.isCurrentBadmintonServeRightCourt();
			Vec3d idleTarget;
			if (isServer) {
				if (noRulesSlot != null) {
					idleTarget = readySpot;
				} else {
					idleTarget = BadmintonCourtGeometry.computeMaidServeSpot(court, this.maidSideSign, rightBox, hasDoublesPartner);
				}
			} else if (activeMatch != null && activeMatch.isDoublesMode() && activeMatch.isParticipant(maid.getUuid())) {
				if (maid.getUuid().equals(activeMatch.getDoublesReceiverUuid())) {
					int boxSign = activeMatch.getBadmintonDoublesBoxSign(maid.getUuid());
					double lane = (boxSign >= 0 ? 1.0 : -1.0) * 2.35;
					Vec3d p = court.center.add(maidAxis.multiply(5.5)).add(rightAxis.multiply(lane));
					idleTarget = new Vec3d(p.x, court.floorY, p.z);
				} else if (teammate != null) {
					idleTarget = readySpot;
				} else {
					int boxSign = activeMatch.getBadmintonDoublesBoxSign(maid.getUuid());
					boolean myTeamServing = activeMatch.assignedSideSign(maid.getUuid()) == activeMatch.sideSignOfServer();
					double lane = (boxSign >= 0 ? 1.0 : -1.0) * 2.55;
					double depth = myTeamServing ? 7.4 : 7.8;
					Vec3d p = court.center.add(maidAxis.multiply(depth)).add(rightAxis.multiply(lane));
					idleTarget = new Vec3d(p.x, court.floorY, p.z);
				}
			} else if (hasDoublesPartner && teammate != null) {
				idleTarget = readySpot;
			} else if (hasDoublesPartner) {
				double baseLane = readySpot.subtract(court.center).dotProduct(wAxis);
				double recvW = Math.abs(baseLane) >= 1.2 ? (baseLane >= 0.0 ? 2.2 : -2.2) : 2.2;
				Vec3d p = court.center.add(maidAxis.multiply(7.4)).add(wAxis.multiply(recvW));
				idleTarget = new Vec3d(p.x, court.floorY, p.z);
			} else if (activeMatch != null && !activeMatch.isNoRulesMode()) {
				// 单打接发站位于斜对角接发球区内（对方偶数分右区发球 -> 我方右区接发）
				double lane = (rightBox ? 1.0 : -1.0) * 2.10;
				Vec3d p = court.center.add(maidAxis.multiply(5.85)).add(rightAxis.multiply(lane));
				idleTarget = new Vec3d(p.x, court.floorY, p.z);
			} else {
				idleTarget = readySpot;
			}

			double maidPosU = maid.getPos().subtract(court.center).dotProduct(maidAxis);
			double distToServe = Math.hypot(maid.getX() - idleTarget.x, maid.getZ() - idleTarget.z);
			Vec3d oppLookTarget = court.center.add(oppDir.multiply(4.0));

			if (isServer && this.serveCooldownTicks <= 0) {
				this.serveApproachTicks++;
			} else {
				this.serveApproachTicks = 0;
			}

			// 靠近发球点时立即主动刹停水平速度并转向对侧球网，杜绝 GODLIKE 高移速反复过冲不发球
			boolean inOwnServeZone = maidPosU >= 1.5 && distToServe <= BadmintonMaidProfile.MOTION_PROFILE.stopDistIdle;
			if (inIntermission) {
				this.serveApproachTicks = 0;
				this.serveSettleTicks = 0;
				this.pendingMaidServeTicks = 0;
				moveToward(maid, court, idleTarget, Math.min(moveSpeed, 0.78F), false);
				lookAt(maid, isServer ? oppLookTarget : court.center);
				return;
			}
			if (isServer && (inOwnServeZone || this.pendingMaidServeTicks > 0)) {
				forceBrakeAndStopNav(maid, true);
				this.motionState.settled = true;
				lookAt(maid, oppLookTarget);
				snapFacingToward(maid, oppLookTarget);
			} else {
				moveToward(maid, court, idleTarget, moveSpeed, false);
				lookAt(maid, isServer ? oppLookTarget : court.center);
			}

			double horizSpeedSq = maid.getVelocity().x * maid.getVelocity().x + maid.getVelocity().z * maid.getVelocity().z;
			boolean atServeSpot = inOwnServeZone && maid.isOnGround() && horizSpeedSq <= 0.025;
			if (isServer && atServeSpot) {
				this.serveSettleTicks++;
			} else {
				this.serveSettleTicks = 0;
			}
			double yawRad = Math.toRadians(maid.getYaw());
			Vec3d maidForward = new Vec3d(-Math.sin(yawRad), 0.0, Math.cos(yawRad));
			boolean facingNet = maidForward.dotProduct(oppDir) > 0.70;
			boolean forceServeFallback = isServer && maidPosU >= 1.5 && maid.isOnGround()
					&& this.serveApproachTicks >= 35 && this.serveCooldownTicks <= 0;
			if (forceServeFallback && !facingNet) {
				forceBrakeAndStopNav(maid, true);
				snapFacingToward(maid, oppLookTarget);
				facingNet = true;
			}

			if (isServer && this.serveCooldownTicks <= 0 && ((atServeSpot && this.serveSettleTicks >= 7 && facingNet) || forceServeFallback || this.pendingMaidServeTicks > 0)) {
				if (this.pendingMaidServeTicks <= 0) {
					if (MaidPingPongCompat.hasShuttlecock(maid)) {
						boolean doublesRule = activeMatch != null && activeMatch.isEffectiveBadmintonDoubles();
						this.pendingMaidServeLowFlick = false;
						this.pendingMaidServeStyle = 0;
						if (diff == MaidPingPongDifficulty.GODLIKE) {
							List<OppSnapshot> opps = MaidTacticsSupport.scanOpponents(
									world, court.center, oppDir, rightAxis, this.maidSideSign, activeMatch, opponent, this.oppPrevPos);
							double nearOppU = opps.isEmpty() ? 7.0 : opps.get(0).u;
							// 逆天发球多样化：0=前场贴线短球, 1=中路追身平射, 2=偷发后场底线（平射偷袭/高远）
							double w0 = 0.44;
							double w1 = 0.26;
							double w2 = nearOppU < 6.2 ? 0.48 : 0.30;
							if (this.lastGodlikeServeStyle == 0) {
								w0 *= 0.25;
							} else if (this.lastGodlikeServeStyle == 1) {
								w1 *= 0.25;
							} else if (this.lastGodlikeServeStyle == 2) {
								w2 *= 0.25;
							}
							double totalW = w0 + w1 + w2;
							double r = maid.getRandom().nextDouble() * totalW;
							int style = r < w0 ? 0 : (r < w0 + w1 ? 1 : 2);
							this.pendingMaidServeStyle = style;
							this.lastGodlikeServeStyle = style;
							if (style == 2) {
								this.pendingMaidServeLowFlick = true;
								this.pendingMaidServeHigh = maid.getRandom().nextDouble() < 0.42;
							} else {
								this.pendingMaidServeHigh = false;
							}
						} else {
							this.pendingMaidServeHigh = !doublesRule || maid.getRandom().nextBoolean();
						}
						this.pendingMaidServeTicks = 5;
						Vec3d oppTarget = court.center.add(oppDir.multiply(7.5));
						snapFacingToward(maid, oppTarget);
						StrokeType serveStroke = this.pendingMaidServeHigh
								? StrokeType.BADMINTON_SERVE_FOREHAND
								: StrokeType.BADMINTON_SERVE_BACKHAND;
						ModNetworking.broadcastEntityAnim(world, maid, EntityAnimCache.SPORT_BADMINTON,
								PlayerHand.FOREHAND, serveStroke, this.pendingMaidServeHigh ? 0.80F : 0.45F, 12, 0);
					}
				} else if (maidPosU >= 1.2) {
					this.pendingMaidServeTicks--;
					net.minecraft.item.ItemStack consumedShuttle = this.pendingMaidServeTicks == 0
							? MaidPingPongCompat.consumeShuttlecockStack(maid)
							: net.minecraft.item.ItemStack.EMPTY;
					if (!consumedShuttle.isEmpty()) {
						this.serveSettleTicks = 0;
						this.serveApproachTicks = 0;
						boolean backhandStyle = !this.pendingMaidServeHigh;
						boolean doublesRule = activeMatch != null && activeMatch.isEffectiveBadmintonDoubles();
						boolean expectRightBox = activeMatch != null
								? activeMatch.isCurrentBadmintonServeRightCourt()
								: (maid.getPos().subtract(court.center).dotProduct(rightAxis) >= 0.0);
						double serveErrProb = BadmintonMaidProfile.serveErrorRate(diff);
						boolean serveFault = serveErrProb > 0.0 && maid.getRandom().nextDouble() < serveErrProb;
						Vec3d launchOrigin = new Vec3d(
								maid.getX() + oppDir.x * (backhandStyle ? 0.50 : 0.45) + rightAxis.x * (backhandStyle ? 0.0 : 0.25),
								maid.getY() + (backhandStyle ? 0.96 : 0.88),
								maid.getZ() + oppDir.z * (backhandStyle ? 0.50 : 0.45) + rightAxis.z * (backhandStyle ? 0.0 : 0.25));
						Vec3d targetPoint;
						Vec3d solvedVelocity;
						if (serveFault) {
							boolean doShort = maid.getRandom().nextBoolean();
							double errU = doShort ? (2.15 + maid.getRandom().nextDouble() * 0.75)
									: ((doublesRule ? BadmintonCourtGeometry.DOUBLES_LONG_SERVICE_LINE_U : court.halfAlong) + 0.65);
							double errRight = (expectRightBox ? 1.0 : -1.0) * (1.4 + maid.getRandom().nextDouble() * 2.2);
							Vec3d tp = court.center.add(oppDir.multiply(errU)).add(court.serviceRightAxis(-this.maidSideSign).multiply(errRight));
							targetPoint = new Vec3d(tp.x, court.floorY, tp.z);
							solvedVelocity = BadmintonCourtGeometry.solveMaidOutShot(launchOrigin, targetPoint, court, oppDir, doublesRule);
						} else if (diff == MaidPingPongDifficulty.GODLIKE && this.pendingMaidServeStyle == 2) {
							double maxBackU = doublesRule
									? (BadmintonCourtGeometry.DOUBLES_LONG_SERVICE_LINE_U - 0.85)
									: (court.halfAlong - 0.90);
							double flickU = MathHelper.lerp(maid.getRandom().nextDouble(), maxBackU - 1.35, maxBackU);
							boolean aimWideCorner = maid.getRandom().nextBoolean();
							double flickLat = aimWideCorner
									? (court.halfAcross(doublesRule) - 0.80)
									: (1.05 + maid.getRandom().nextDouble() * 0.75);
							double flickRight = (expectRightBox ? 1.0 : -1.0) * flickLat;
							Vec3d tp = court.center.add(oppDir.multiply(flickU)).add(court.serviceRightAxis(-this.maidSideSign).multiply(flickRight));
							targetPoint = new Vec3d(tp.x, court.floorY, tp.z);
							double dMin = this.pendingMaidServeHigh ? 38.0 : 28.0;
							double dMax = this.pendingMaidServeHigh ? 56.0 : 44.0;
							double dPref = this.pendingMaidServeHigh ? 46.0 : 34.0;
							solvedVelocity = BadmintonCourtGeometry.solveMaidServe(
									maid.getPos(), launchOrigin, targetPoint, court, oppDir,
									dMin, dMax, dPref, backhandStyle, doublesRule, expectRightBox);
						} else if (diff == MaidPingPongDifficulty.GODLIKE && this.pendingMaidServeStyle == 1) {
							// 中路追身平射发球：落在接发区中前至中后场内侧追身线
							double bodyU = MathHelper.lerp(maid.getRandom().nextDouble(), 5.10, doublesRule ? 7.20 : 7.80);
							double bodyLat = MathHelper.lerp(maid.getRandom().nextDouble(), 0.95, 2.25);
							double bodyRight = (expectRightBox ? 1.0 : -1.0) * bodyLat;
							Vec3d tp = court.center.add(oppDir.multiply(bodyU)).add(court.serviceRightAxis(-this.maidSideSign).multiply(bodyRight));
							targetPoint = new Vec3d(tp.x, court.floorY, tp.z);
							solvedVelocity = BadmintonCourtGeometry.solveMaidServe(
									maid.getPos(), launchOrigin, targetPoint, court, oppDir,
									24.0, 38.0, 29.0, backhandStyle, doublesRule, expectRightBox);
						} else {
							double depthFrac = (diff == MaidPingPongDifficulty.GODLIKE && !this.pendingMaidServeHigh)
									? (0.06 + maid.getRandom().nextDouble() * 0.28)
									: maid.getRandom().nextDouble();
							double latFrac = diff == MaidPingPongDifficulty.GODLIKE
									? (maid.getRandom().nextBoolean() ? (0.05 + maid.getRandom().nextDouble() * 0.25)
									: (0.68 + maid.getRandom().nextDouble() * 0.27))
									: maid.getRandom().nextDouble();
							targetPoint = BadmintonCourtGeometry.computeMaidServeTarget(
									court, this.maidSideSign, expectRightBox, doublesRule, this.pendingMaidServeHigh,
									depthFrac, latFrac);
							double degMin = this.pendingMaidServeHigh ? 40.0 : (diff == MaidPingPongDifficulty.GODLIKE ? 22.0 : 20.0);
							double degMax = this.pendingMaidServeHigh ? 58.0 : (diff == MaidPingPongDifficulty.GODLIKE ? 34.0 : 30.0);
							double preferDeg = this.pendingMaidServeHigh ? 48.0 : (diff == MaidPingPongDifficulty.GODLIKE ? 26.0 : 24.0);
							solvedVelocity = BadmintonCourtGeometry.solveMaidServe(
									maid.getPos(), launchOrigin, targetPoint, court, oppDir,
									degMin, degMax, preferDeg, backhandStyle, doublesRule, expectRightBox);
						}
						if (solvedVelocity.dotProduct(oppDir) <= 0.15) {
							Vec3d safeDir = targetPoint.subtract(launchOrigin);
							Vec3d flat = new Vec3d(safeDir.x, 0.0, safeDir.z);
							flat = flat.dotProduct(oppDir) <= 0.10 ? oppDir : flat.normalize();
							solvedVelocity = new Vec3d(flat.x * 0.56, 0.48, flat.z * 0.56);
						}
						snapFacingToward(maid, targetPoint);
						ShuttlecockEntity launched = ShuttlecockEntity.launchUnderhandServe(
								world, maid, solvedVelocity, backhandStyle, true,
								activeMatch != null ? activeMatch.getPos() : null, this.maidSideSign);
						if (launched != null && MatchBallHelper.isMatchBall(consumedShuttle)) {
							launched.setMatchBallInfo(true,
									MatchBallHelper.getBoardPos(consumedShuttle),
									MatchBallHelper.getSessionUuid(consumedShuttle));
						}
						this.serveCooldownTicks = (diff == MaidPingPongDifficulty.EASY) ? 50 : 36;
						this.reactionDelayTicks = 0;
					}
				} else {
					this.pendingMaidServeTicks = 0;
				}
			} else if (!isServer || this.pendingMaidServeTicks <= 0) {
				this.pendingMaidServeTicks = 0;
			}
			return;
		}
		if (inIntermission) {
			this.serveSettleTicks = 0;
			this.serveApproachTicks = 0;
			this.pendingMaidServeTicks = 0;
			moveToward(maid, court, readySpot, Math.min(moveSpeed, 0.78F), false);
			lookAt(maid, court.center);
			return;
		}
		this.serveSettleTicks = 0;
		this.serveApproachTicks = 0;
		this.pendingMaidServeTicks = 0;

		if (shuttle.isReturning() || shuttle.isPointEnded()) {
			this.smashMeter = 0.0F;
			this.activeShuttleUuid = null;
			this.observedShotRevision = -1;
			this.lastReactionShotRev = -1;
			this.rolledErrorRevision = -1;
			this.rolledErrorShuttleUuid = null;
			this.activeErrorKind = ErrorKind.NONE;
			this.planJumpSmash = false;
			this.jumpSmashState = JumpSmashState.NONE;
			this.jumpSmashAirTicks = 0;
			this.lastObservedHitter = null;
			this.lastWindupSentStroke = null;
			this.claimShuttleUuid = null;
			this.claimShotRevision = -1;
			this.activeTeamClaim = MaidDoublesClaim.TeamBallClaim.MAID_CLAIM;
			this.partnerAwayTicks = 0;
			this.godlikeMemory.reset();
			moveToward(maid, court, readySpot, moveSpeed * 0.95F, false);
			lookAt(maid, court.center.add(oppDir.multiply(4.0)));
			return;
		}

		if (!shuttle.getUuid().equals(this.activeShuttleUuid)) {
			this.smashMeter = 0.0F;
			this.activeShuttleUuid = shuttle.getUuid();
			this.observedShotRevision = -1;
			this.lastReactionShotRev = -1;
			this.rolledErrorRevision = -1;
			this.rolledErrorShuttleUuid = null;
			this.activeErrorKind = ErrorKind.NONE;
			this.planJumpSmash = false;
			this.jumpSmashState = JumpSmashState.NONE;
			this.jumpSmashAirTicks = 0;
			this.lastWindupSentStroke = null;
			this.claimShuttleUuid = shuttle.getUuid();
			this.claimShotRevision = -1;
			this.activeTeamClaim = MaidDoublesClaim.TeamBallClaim.MAID_CLAIM;
			this.partnerAwayTicks = 0;
		}
		UUID currentHitter = shuttle.getLastHitterUuid();
		int currentShotRev = shuttle.getShotRevision();
		if (currentHitter != null && (!currentHitter.equals(this.lastObservedHitter) || currentShotRev != this.lastReactionShotRev)) {
			this.lastObservedHitter = currentHitter;
			this.lastReactionShotRev = currentShotRev;
			if (!maid.getUuid().equals(currentHitter)) {
				this.reactionDelayTicks = BadmintonMaidProfile.rollReactionTicks(diff, maid.getRandom());
			}
		}

		Vec3d sPos = shuttle.getPos().add(0.0, 0.12, 0.0);
		Vec3d sVel = shuttle.getPhysicsVelocity();
		double uShuttle = sPos.subtract(court.center).dotProduct(maidAxis);
		double vu = sVel.dotProduct(maidAxis);
		boolean selfServeToss = shuttle.isAwaitingServe() && maid.getUuid().equals(currentHitter);
		int hitterSide = shuttle.getLastHitterSide();
		boolean fromOpposingSide = hitterSide != 0
				? (hitterSide != this.maidSideSign)
				: (currentHitter != null && !maid.getUuid().equals(currentHitter));

		BadmintonPredictionCache.ShotPlan plan = null;
		boolean myTurnToHit;
		if (selfServeToss) {
			myTurnToHit = true;
		} else if (!shuttle.isAwaitingServe() && fromOpposingSide
				&& !shuttle.isTeamHitLocked(this.maidSideSign, world.getTime())) {
			plan = BadmintonPredictionCache.getOrCompute(world, shuttle, court, this.maidSideSign, activeMatch);
			myTurnToHit = plan != null ? plan.incomingOnSide : (vu > -0.02 || uShuttle > 0.20);
			if (myTurnToHit && plan != null) {
				boolean isServeCheck = shuttle.isHitByServe() && (activeMatch == null || !activeMatch.isNoRulesMode());
				boolean expectRightServe = activeMatch != null
						? activeMatch.isCurrentBadmintonServeRightCourt()
						: (shuttle.getServeStartPos() == null || shuttle.getServeStartPos().subtract(court.center)
								.dotProduct(court.serviceRightAxis(-this.maidSideSign)) >= 0.0);
				boolean doublesBounds = activeMatch != null
						? activeMatch.isEffectiveBadmintonDoubles()
						: hasDoublesPartner;
				if ((activeMatch != null && activeMatch.getPhase() == ScoreboardBlockEntity.PHASE_PLAYING) || isServeCheck) {
					if (shouldLeaveShuttle(diff, court, doublesBounds, plan.landU, plan.landW, plan.hasGroundLanding,
							isServeCheck, expectRightServe, this.maidSideSign)) {
						myTurnToHit = false;
					}
				}
			}
		} else {
			myTurnToHit = false;
		}

		// 同一 (shuttleUuid, shotRevision) 最多只掷一次失误骰子 + 决定跳杀（严禁每 tick 重复掷骰；GODLIKE 0% 失误且必选高威胁跳杀）
		if (plan != null && plan.shotRevision != this.observedShotRevision) {
			this.observedShotRevision = plan.shotRevision;
			this.jumpSmashState = JumpSmashState.NONE;
			this.jumpSmashAirTicks = 0;
			this.lastWindupSentStroke = null;
			rollMistakeOnce(maid, shuttle, sVel, plan, diff, staminaActive, stamina, myTurnToHit);
			boolean highDiff = (diff == MaidPingPongDifficulty.HARD || diff == MaidPingPongDifficulty.LUNATIC
					|| diff == MaidPingPongDifficulty.GODLIKE);
			double jumpProb = diff == MaidPingPongDifficulty.GODLIKE ? 1.0
					: (diff == MaidPingPongDifficulty.LUNATIC ? 0.85
					: (diff == MaidPingPongDifficulty.HARD ? 0.55
					: (diff == MaidPingPongDifficulty.NORMAL ? 0.22 : 0.03)));
			boolean staminaOk = !staminaActive || stamina >= (diff == MaidPingPongDifficulty.GODLIKE ? 12.0F : 25.0F);
			this.planJumpSmash = myTurnToHit && plan.hasJumpSmashWindow
					&& (highDiff || (diff == MaidPingPongDifficulty.NORMAL && maid.getRandom().nextDouble() < jumpProb))
					&& this.activeErrorKind == ErrorKind.NONE
					&& this.jumpSmashLockTicks <= 0 && staminaOk
					&& (diff == MaidPingPongDifficulty.GODLIKE || this.smashMeter >= 0.72F || maid.getRandom().nextDouble() < jumpProb);
		} else if (!myTurnToHit && this.jumpSmashState != JumpSmashState.AIRBORNE_RISING) {
			this.planJumpSmash = false;
			this.jumpSmashState = JumpSmashState.NONE;
		}

		// 【阶段 3 — 跳杀空中击球下劈】仅当女仆真正离地腾空后再挥拍杀球，绝不地面起跳同 tick 挥拍
		if (this.jumpSmashState == JumpSmashState.AIRBORNE_RISING) {
			this.jumpSmashAirTicks++;
			forceBrakeAndStopNav(maid, false);
			lookAt(maid, court.center.add(oppDir.multiply(4.0)));
			double airGain = maid.getY() - this.jumpSmashTakeoffY;
			boolean airborneReady = !maid.isOnGround()
					&& (airGain >= 0.45 || (this.jumpSmashAirTicks >= 4 && maid.getVelocity().y <= 0.16));
			Vec3d handPos = racketHandPos(maid, oppDir, rightAxis, true);
			double dJump = handPos.distanceTo(sPos);
			if (airborneReady && this.hitCooldownTicks <= 0 && !shuttle.isTeamHitLocked(this.maidSideSign, world.getTime())
					&& dJump <= JUMP_SMASH_REACH && uShuttle >= 0.20) {
				if (dJump > JUMP_SMASH_SWEET_SPOT && shouldWaitForBadmintonSweetSpot(
						maid, shuttle, sPos, sVel, court, maidAxis, handPos, dJump, JUMP_SMASH_REACH, true)) {
					return;
				}
				performHit(world, maid, shuttle, court, uAxis, rightAxis, oppDir, diff, activeMatch, opponent, staminaActive, stamina, false, true);
				this.jumpSmashState = JumpSmashState.NONE;
				this.planJumpSmash = false;
				this.lastWindupSentStroke = null;
				return;
			}
			if (maid.isOnGround() && this.jumpSmashAirTicks >= 3) {
				this.jumpSmashState = JumpSmashState.NONE;
				this.planJumpSmash = false;
			}
			if (this.jumpSmashState == JumpSmashState.AIRBORNE_RISING) {
				return;
			}
		}

		long nowTime = world.getTime();
		boolean isAssignedChase = plan == null || plan.isDesignatedStriker(maid.getUuid());
		boolean doublesHumanClaimManaged = false;
		if (teammate instanceof PlayerEntity && !selfServeToss && !shuttle.isAwaitingServe()
				&& (activeMatch == null || !activeMatch.isNoRulesMode())) {
			if (myTurnToHit) {
				doublesHumanClaimManaged = true;
				PlayerEntity matePlayer = (PlayerEntity) teammate;
				if (!shuttle.getUuid().equals(this.claimShuttleUuid) || currentShotRev != this.claimShotRevision) {
					this.claimShuttleUuid = shuttle.getUuid();
					this.claimShotRevision = currentShotRev;
					this.activeTeamClaim = null;
					this.partnerAwayTicks = 0;
				}
				Vec3d interceptPos = (this.planJumpSmash && plan != null && plan.jumpTakeoffSpot != null)
						? plan.jumpTakeoffSpot
						: (plan != null ? plan.standPos : sPos);
				double hitU = interceptPos.subtract(court.center).dotProduct(maidAxis);
				double hitW = interceptPos.subtract(court.center).dotProduct(rightAxis);
				double mateU = matePlayer.getPos().subtract(court.center).dotProduct(maidAxis);
				double mateW = matePlayer.getPos().subtract(court.center).dotProduct(rightAxis);

				double pvx = matePlayer.getX() - matePlayer.prevX;
				double pvz = matePlayer.getZ() - matePlayer.prevZ;
				Vec3d pVelVec = matePlayer.getVelocity();
				if (pVelVec.x * pVelVec.x + pVelVec.z * pVelVec.z > pvx * pvx + pvz * pvz) {
					pvx = pVelVec.x;
					pvz = pVelVec.z;
				}
				double playerHorizSpeed = Math.hypot(pvx, pvz);
				double playerDist = Math.hypot(matePlayer.getX() - interceptPos.x, matePlayer.getZ() - interceptPos.z);
				double maidDist = Math.hypot(maid.getX() - interceptPos.x, maid.getZ() - interceptPos.z);
				double speedToward = MaidDoublesClaim.speedTowardTarget(
						matePlayer.getX(), matePlayer.getZ(), pvx, pvz, interceptPos.x, interceptPos.z);
				Vec3d mateLook = matePlayer.getRotationVec(1.0F);
				double facingDot = MaidDoublesClaim.facingDotTarget(
						matePlayer.getX(), matePlayer.getZ(), mateLook.x, mateLook.z, interceptPos.x, interceptPos.z);
				boolean playerMovingToward = MaidDoublesClaim.isPlayerMovingTowardBall(playerDist, speedToward, facingDot);
				PaddlePoseTracker.State mateState = matePlayer instanceof ServerPlayerEntity
						? PaddlePoseTracker.get((ServerPlayerEntity) matePlayer)
						: null;
				boolean playerWhiffed = mateState != null
						&& (nowTime - mateState.lastBadmintonWhiffTick) >= 0L
						&& (nowTime - mateState.lastBadmintonWhiffTick) <= 10L
						&& !matePlayer.getUuid().equals(shuttle.getLastHitterUuid());
				boolean ballPastBehindPlayer = hitU > mateU + 0.85 && uShuttle > mateU + 0.45 && playerDist > 1.75;
				int ticksLeft = plan != null
						? Math.max(0, plan.ticksLeftForStand(nowTime))
						: (int) Math.min(40, Math.max(1, (sPos.y - court.floorY) / Math.max(0.05, -sVel.y + 0.05)));

				boolean isServeReturn = shuttle.isHitByServe();
				boolean playerIsLegalReceiver = false;
				boolean maidIsLegalReceiver = false;
				if (isServeReturn) {
					if (activeMatch != null && activeMatch.isDoublesMode() && !activeMatch.isNoRulesMode()
							&& activeMatch.getDoublesReceiverUuid() != null) {
						UUID receiver = activeMatch.getDoublesReceiverUuid();
						playerIsLegalReceiver = receiver.equals(matePlayer.getUuid());
						maidIsLegalReceiver = receiver.equals(maid.getUuid());
					} else {
						boolean expectRightServe = activeMatch != null
								? activeMatch.isCurrentBadmintonServeRightCourt()
								: (shuttle.getServeStartPos() == null || shuttle.getServeStartPos().subtract(court.center)
										.dotProduct(court.serviceRightAxis(-this.maidSideSign)) >= 0.0);
						double hitBoxRight = interceptPos.subtract(court.center).dotProduct(court.serviceRightAxis(this.maidSideSign));
						double mateBoxRight = matePlayer.getPos().subtract(court.center).dotProduct(court.serviceRightAxis(this.maidSideSign));
						double maidBoxRight = maid.getPos().subtract(court.center).dotProduct(court.serviceRightAxis(this.maidSideSign));
						boolean mateInBox = expectRightServe ? (mateBoxRight >= -0.35) : (mateBoxRight <= 0.35);
						boolean maidInBox = expectRightServe ? (maidBoxRight >= -0.35) : (maidBoxRight <= 0.35);
						if (mateInBox != maidInBox) {
							playerIsLegalReceiver = mateInBox;
							maidIsLegalReceiver = maidInBox;
						} else if (expectRightServe ? (hitBoxRight >= 0.0) : (hitBoxRight < 0.0)) {
							playerIsLegalReceiver = Math.abs(mateBoxRight - hitBoxRight) <= Math.abs(maidBoxRight - hitBoxRight);
							maidIsLegalReceiver = !playerIsLegalReceiver;
						}
					}
				}

				MaidDoublesClaim.ClaimDecision decision = BadmintonDoublesHelper.decideClaim(
						isServeReturn, playerIsLegalReceiver, maidIsLegalReceiver,
						mateU, mateW, playerDist, playerHorizSpeed, speedToward, playerMovingToward,
						this.partnerAwayTicks, playerWhiffed, ballPastBehindPlayer,
						maidDist, hitU, hitW, sPos.y, court.floorY, sVel.y, ticksLeft,
						defaultLaneSign, this.activeTeamClaim);
				this.activeTeamClaim = decision.claim;
				this.partnerAwayTicks = decision.updatedAwayTicks;
				if (decision.claim == MaidDoublesClaim.TeamBallClaim.RESCUE_OVERRIDE) {
					this.reactionDelayTicks = 0;
				}
				isAssignedChase = decision.canMaidChaseAndHit();
			} else {
				this.activeTeamClaim = MaidDoublesClaim.TeamBallClaim.PLAYER_CLAIM;
				this.partnerAwayTicks = 0;
				isAssignedChase = false;
			}
		} else if (shuttle.isHitByServe() && activeMatch != null && activeMatch.isDoublesMode() && !activeMatch.isNoRulesMode()
				&& activeMatch.getDoublesReceiverUuid() != null) {
			isAssignedChase = maid.getUuid().equals(activeMatch.getDoublesReceiverUuid());
		}
		if (!isAssignedChase) {
			this.planJumpSmash = false;
			if (this.jumpSmashState != JumpSmashState.AIRBORNE_RISING) {
				this.jumpSmashState = JumpSmashState.NONE;
			}
		}
		if (myTurnToHit && !selfServeToss && !shuttle.isAwaitingServe()) {
			if (isAssignedChase) {
				if (this.reactionDelayTicks > 0 && diff != MaidPingPongDifficulty.GODLIKE) {
					moveToward(maid, court, readySpot, moveSpeed * 0.85F, false);
				} else {
					boolean activeJumpPlan = this.planJumpSmash && plan != null && plan.hasJumpSmashWindow && plan.jumpTakeoffSpot != null;
					Vec3d rawChase = activeJumpPlan
							? plan.jumpTakeoffSpot
							: (plan != null ? plan.standPos : new Vec3d(sPos.x, court.floorY, sPos.z));
					// 身体略微向非持拍左侧偏移 0.34 格，使右侧持拍手正好对准来球击球点
					Vec3d chase = rawChase.subtract(rightAxis.multiply(RACKET_HAND_BODY_OFFSET));
					moveToward(maid, court, chase, moveSpeed * (diff == MaidPingPongDifficulty.GODLIKE ? 1.18F : 1.08F), true);

					if (activeJumpPlan) {
						int jumpTicksLeft = plan.ticksLeftForJumpSmash(nowTime);
						double distTakeoff = Math.hypot(maid.getX() - chase.x, maid.getZ() - chase.z);
						if (distTakeoff <= 1.95 && jumpTicksLeft <= 12 && jumpTicksLeft >= 1) {
							this.jumpSmashState = JumpSmashState.WINDUP;
							sendWindupIfNeeded(world, maid, StrokeType.BADMINTON_WINDUP_SMASH, 0.95F, 14, nowTime);
						}
						// 【阶段 2 — 提前起跳】ticksLeft ∈ [2, 7] 且处于地面时先起跳腾空，本 tick 严禁击球
						if (jumpTicksLeft <= 7 && jumpTicksLeft >= 2 && maid.isOnGround()
								&& distTakeoff <= 1.95 && this.jumpSmashLockTicks <= 0) {
							forceBrakeAndStopNav(maid, false);
							double jumpVy = 0.52 * (staminaActive ? MatchStamina.jumpVelocityScale(stamina) : 1.0);
							maid.setVelocity(maid.getVelocity().x * 0.20, jumpVy, maid.getVelocity().z * 0.20);
							maid.velocityModified = true;
							maid.getJumpControl().setActive();
							if (staminaActive && activeMatch != null) {
								float jumpCost = MatchStamina.scaleCost(MatchStamina.JUMP_DRAIN, activeMatch.getStaminaDrainPercent())
										* diff.maidStaminaDrainScale();
								ScoreboardMatchRegistry.consumeStamina(world, maid.getUuid(), jumpCost);
							}
							this.jumpSmashTakeoffY = maid.getY();
							this.jumpSmashLockTicks = diff == MaidPingPongDifficulty.GODLIKE ? 16 : 24;
							this.jumpSmashState = JumpSmashState.AIRBORNE_RISING;
							this.jumpSmashAirTicks = 0;
							ModNetworking.broadcastEntityAnim(world, maid, EntityAnimCache.SPORT_BADMINTON,
									PlayerHand.FOREHAND, StrokeType.BADMINTON_WINDUP_SMASH, 0.98F, 14, 0);
							this.lastWindupSentStroke = StrokeType.BADMINTON_WINDUP_SMASH;
							this.lastWindupSentTick = nowTime;
							return;
						}
						if (jumpTicksLeft < 2 && maid.isOnGround()) {
							this.planJumpSmash = false;
							this.jumpSmashState = JumpSmashState.NONE;
						}
					} else if (plan != null) {
						int standTicksLeft = plan.ticksLeftForStand(nowTime);
						double distStand = Math.hypot(maid.getX() - chase.x, maid.getZ() - chase.z);
						if (distStand <= 2.15 && standTicksLeft >= 1 && standTicksLeft <= 14) {
							StrokeType windup = plan.lowScoopShot
									? StrokeType.BADMINTON_WINDUP_SCOOP
									: StrokeType.BADMINTON_WINDUP_HIGH;
							sendWindupIfNeeded(world, maid, windup, plan.lowScoopShot ? 0.55F : 0.85F, 14, nowTime);
						}
					}
				}
			} else {
				Vec3d support = (hasDoublesPartner && teammate instanceof PlayerEntity)
						? readySpot
						: BadmintonPredictionCache.computeDynamicSupportSpot(
						world, maid, court, this.maidSideSign, readySpot, sPos, sVel, plan, uShuttle > 0.0, hasDoublesPartner);
				moveToward(maid, court, support, moveSpeed * 0.96F, false);
			}
		} else if (!selfServeToss) {
			if (diff == MaidPingPongDifficulty.GODLIKE && !hasDoublesPartner && noRulesSlot == null) {
				// 逆天单打：出拍即刻高速回防至动态战术重心（封锁直线反击）
				moveToward(maid, court, readySpot, moveSpeed, false);
			} else {
				Vec3d support = (hasDoublesPartner && teammate instanceof PlayerEntity)
						? readySpot
						: BadmintonPredictionCache.computeDynamicSupportSpot(
						world, maid, court, this.maidSideSign, readySpot, sPos, sVel, plan, false, hasDoublesPartner);
				moveToward(maid, court, support, moveSpeed * 0.96F, false);
			}
		}
		lookAtShuttleOrNet(maid, court, sPos, oppDir);

		if (!myTurnToHit || (!selfServeToss && !isAssignedChase)
				|| (doublesHumanClaimManaged && this.activeTeamClaim == MaidDoublesClaim.TeamBallClaim.PLAYER_CLAIM)
				|| this.hitCooldownTicks > 0
				|| (!selfServeToss && diff != MaidPingPongDifficulty.GODLIKE && this.reactionDelayTicks > 0)) {
			return;
		}
		if (selfServeToss && sVel.y > 0.06 && shuttle.age < 5) {
			return;
		}

		Vec3d handPos = racketHandPos(maid, oppDir, rightAxis, false);
		double dist = handPos.distanceTo(sPos);
		double behindBody = selfServeToss ? 0.0 : sPos.subtract(maid.getPos()).dotProduct(maidAxis);
		boolean urgentDive = !selfServeToss && (shuttle.isHitByServe()
				|| sPos.y <= court.floorY + 1.12
				|| (shuttle.isSmashShot() && sVel.length() > 1.15)
				|| behindBody > 0.45);
		double reachLimit = selfServeToss ? SERVE_TOSS_HIT_REACH : (urgentDive ? DESPERATION_HIT_REACH : HIT_REACH);
		if (dist > reachLimit) {
			return;
		}
		if (!selfServeToss) {
			double maxBehind = urgentDive ? 1.60 : 1.25;
			if (behindBody > maxBehind || uShuttle < 0.20) {
				return;
			}
		}

		// 若仍处于预定跳杀等待窗口且球尚未落入低位，则再等起跳时机（不抢地面低平球）
		if (this.planJumpSmash && plan != null && plan.hasJumpSmashWindow && plan.ticksLeftForJumpSmash(nowTime) >= 2
				&& sPos.y >= court.floorY + 2.05) {
			return;
		}

		// 甜区近点触球闸门：仅常规从容回球时等 1~2 tick 至甜区；接发球/低位险球扑救直击不迟疑
		if (!selfServeToss && !urgentDive && dist > SWEET_SPOT_REACH && shouldWaitForBadmintonSweetSpot(
				maid, shuttle, sPos, sVel, court, maidAxis, handPos, dist, reachLimit, false)) {
			StrokeType waitWindup = sPos.y <= court.floorY + 1.25
					? StrokeType.BADMINTON_WINDUP_SCOOP
					: StrokeType.BADMINTON_WINDUP_HIGH;
			sendWindupIfNeeded(world, maid, waitWindup, 0.80F, 12, nowTime);
			return;
		}

		// 地面站立扣杀 / 高远 / 低手兜捞（严格禁止在地面打球同时叠加起跳）
		double netTopY = court.floorY + court.netHeight;
		double smashChance = diff == MaidPingPongDifficulty.EASY ? 0.0
				: (diff == MaidPingPongDifficulty.NORMAL ? 0.40
				: (diff == MaidPingPongDifficulty.HARD ? 0.68
				: (diff == MaidPingPongDifficulty.LUNATIC ? 0.88 : 1.00)));
		boolean heightSmashable = !selfServeToss && uShuttle >= 0.45 && uShuttle <= court.halfAlong + 0.25
				&& sPos.y >= netTopY + (diff == MaidPingPongDifficulty.GODLIKE ? 0.25 : 0.45);
		boolean meterReady = !selfServeToss && this.smashMeter >= 0.72F && sPos.y >= netTopY + 0.20 && uShuttle >= 0.45;
		boolean standingSmash = diff != MaidPingPongDifficulty.EASY && (heightSmashable || meterReady)
				&& (diff == MaidPingPongDifficulty.GODLIKE || this.smashMeter >= 0.72F || maid.getRandom().nextDouble() < smashChance);

		performHit(world, maid, shuttle, court, uAxis, rightAxis, oppDir, diff, activeMatch, opponent, staminaActive, stamina, standingSmash, false);
		this.lastWindupSentStroke = null;
	}

	public static Vec3d racketHandPos(EntityMaid maid, Vec3d oppDir, Vec3d rightAxis, boolean airborne) {
		return maid.getPos().add(
				oppDir.x * 0.28 + rightAxis.x * RACKET_HAND_BODY_OFFSET,
				airborne ? 1.45 : 1.15,
				oppDir.z * 0.28 + rightAxis.z * RACKET_HAND_BODY_OFFSET);
	}

	private static boolean shouldWaitForBadmintonSweetSpot(EntityMaid maid, ShuttlecockEntity shuttle,
														   Vec3d sPos, Vec3d sVel,
														   BadmintonCourtGeometry.CourtSpec court, Vec3d maidAxis,
														   Vec3d curHandPos, double curDist, double maxReach, boolean airborne) {
		if (airborne && maid.isOnGround()) {
			return false;
		}
		BadmintonPhysics.StepResult nextStep = BadmintonPhysics.advanceSingleTick(
				shuttle.getPos(), sVel, shuttle.isSmashShot(), shuttle.getSmashFlightTicks(), court.floorY);
		if (nextStep.landed || nextStep.pos.y <= court.floorY + 0.30) {
			return false;
		}
		double nextU = nextStep.pos.subtract(court.center).dotProduct(maidAxis);
		if (nextU < 0.35) {
			return false;
		}
		Vec3d maidVel = maid.getVelocity();
		Vec3d nextHandPos = curHandPos.add(maidVel.x, airborne ? Math.max(-0.08, maidVel.y - 0.08) : 0.0, maidVel.z);
		Vec3d nextShuttlePos = nextStep.pos.add(0.0, 0.12, 0.0);
		double nextDist = nextHandPos.distanceTo(nextShuttlePos);
		return nextDist < curDist - 0.03 && nextDist <= maxReach - 0.05;
	}

	private void rollMistakeOnce(EntityMaid maid, ShuttlecockEntity shuttle, Vec3d sVel,
								 BadmintonPredictionCache.ShotPlan plan, MaidPingPongDifficulty diff,
								 boolean staminaActive, float stamina, boolean myTurnToHit) {
		if (this.rolledErrorShuttleUuid != null
				&& this.rolledErrorShuttleUuid.equals(shuttle.getUuid())
				&& this.rolledErrorRevision == plan.shotRevision) {
			return;
		}
		this.rolledErrorShuttleUuid = shuttle.getUuid();
		this.rolledErrorRevision = plan.shotRevision;
		this.activeErrorKind = ErrorKind.NONE;
		if (!myTurnToHit || shuttle.isHitByServe()) {
			return;
		}

		int pressureCount = 0;
		boolean heavyAttackIn = shuttle.isSmashShot() || sVel.y < -0.18 || sVel.length() > 1.35;
		if (heavyAttackIn) {
			pressureCount++;
		}
		if (plan.lowScoopShot && plan.landU > 7.5) {
			pressureCount++;
		}
		double runDist = maid.getPos().distanceTo(plan.standPos);
		if (runDist > 4.8) {
			pressureCount++;
		}
		if (staminaActive && stamina <= MatchStamina.EXHAUSTED_THRESHOLD) {
			pressureCount++;
		}

		double prob;
		if (diff == MaidPingPongDifficulty.GODLIKE) {
			// 逆天难度：常规 0% 失误，仅当多重极限高压（如大跨度扑救重杀）时允许极低真实被动失误
			prob = (pressureCount >= 2 && (heavyAttackIn || plan.lowScoopShot))
					? BadmintonMaidProfile.pressuredErrorCap(diff)
					: 0.0;
		} else if (diff == MaidPingPongDifficulty.LUNATIC) {
			prob = (pressureCount >= 1 && (heavyAttackIn || plan.lowScoopShot)) ? 0.02 : 0.0;
		} else {
			double step = diff == MaidPingPongDifficulty.EASY ? 0.05 : (diff == MaidPingPongDifficulty.NORMAL ? 0.04 : 0.03);
			prob = Math.min(BadmintonMaidProfile.pressuredErrorCap(diff), BadmintonMaidProfile.baseErrorRate(diff) + pressureCount * step);
		}
		if (prob <= 0.0 || maid.getRandom().nextDouble() >= prob) {
			return;
		}
		// 只要跑进击球范围就真实挥拍击中羽毛球：100% 分配为真实下网（50%）或出界（50%），WHIFF_OR_LATE 权重 0%
		this.activeErrorKind = maid.getRandom().nextBoolean() ? ErrorKind.NET_FAULT : ErrorKind.OUT_OF_BOUNDS;
	}

	private void sendWindupIfNeeded(ServerWorld world, EntityMaid maid, StrokeType windupStroke,
									float power, int durationTicks, long nowTime) {
		if (this.lastWindupSentStroke != windupStroke || (nowTime - this.lastWindupSentTick) >= 5L) {
			ModNetworking.broadcastEntityAnim(world, maid, EntityAnimCache.SPORT_BADMINTON,
					PlayerHand.FOREHAND, windupStroke, power, durationTicks, 0);
			this.lastWindupSentStroke = windupStroke;
			this.lastWindupSentTick = nowTime;
		}
	}

	private void performHit(ServerWorld world, EntityMaid maid, ShuttlecockEntity shuttle,
							BadmintonCourtGeometry.CourtSpec court, Vec3d uAxis, Vec3d rightAxis, Vec3d oppDir,
							MaidPingPongDifficulty diff, ScoreboardBlockEntity activeMatch, LivingEntity opponent,
							boolean staminaActive, float stamina, boolean standingSmash, boolean jumpSmash) {
		boolean isServe = shuttle.isAwaitingServe();
		Vec3d sPos = shuttle.getPos().add(0.0, 0.12, 0.0);
		double myU = Math.abs(maid.getPos().subtract(court.center).dotProduct(uAxis));
		boolean doubles = activeMatch != null && activeMatch.isEffectiveBadmintonDoubles();

		ErrorKind error = !isServe ? this.activeErrorKind : ErrorKind.NONE;
		this.activeErrorKind = ErrorKind.NONE;

		boolean useSmash;
		boolean isDrop;
		double targetW;
		double targetU;
		double degMin;
		double degMax;
		double preferDeg;
		double basePower;
		Vec3d targetPoint;
		Vec3d solvedVelocity;

		if (error == ErrorKind.NET_FAULT) {
			useSmash = false;
			isDrop = true;
			targetW = (maid.getRandom().nextDouble() * 2.0 - 1.0) * 3.0;
			targetPoint = court.center.add(rightAxis.multiply(targetW));
			basePower = 0.55;
			solvedVelocity = BadmintonCourtGeometry.solveMaidNetFaultShot(sPos, court, oppDir, targetW);
		} else if (error == ErrorKind.OUT_OF_BOUNDS) {
			useSmash = false;
			isDrop = false;
			double halfW = doubles ? court.halfAcrossDoubles : court.halfAcrossSingles;
			boolean outLong = maid.getRandom().nextBoolean();
			if (outLong) {
				targetU = court.halfAlong + 0.70 + maid.getRandom().nextDouble() * 1.10;
				targetW = (maid.getRandom().nextDouble() * 2.0 - 1.0) * (halfW - 0.5);
			} else {
				targetU = 6.5 + maid.getRandom().nextDouble() * 5.0;
				targetW = (maid.getRandom().nextBoolean() ? 1.0 : -1.0) * (halfW + 0.60 + maid.getRandom().nextDouble() * 0.90);
			}
			targetPoint = new Vec3d(
					court.center.x + oppDir.x * targetU + rightAxis.x * targetW,
					court.floorY,
					court.center.z + oppDir.z * targetU + rightAxis.z * targetW);
			basePower = 0.85;
			solvedVelocity = BadmintonCourtGeometry.solveMaidOutShot(sPos, targetPoint, court, oppDir, doubles);
		} else if (!isServe && diff == MaidPingPongDifficulty.GODLIKE) {
			List<OppSnapshot> opps = MaidTacticsSupport.scanOpponents(
					world, court.center, oppDir, rightAxis, this.maidSideSign, activeMatch, opponent, this.oppPrevPos);
			BadmintonGodlikeTactics.BadmintonAttackPlan atk = BadmintonGodlikeTactics.chooseBadmintonAttack(
					court, opps, myU, sPos.y, court.floorY + court.netHeight, doubles,
					jumpSmash || standingSmash || this.smashMeter >= 0.72F, jumpSmash,
					this.lastGodlikeTargetU, this.lastGodlikeTargetW, this.godlikeMemory, maid.getRandom());
			useSmash = atk.smash;
			isDrop = atk.drop;
			targetU = atk.targetU;
			targetW = atk.targetW;
			basePower = atk.basePower;
			this.lastGodlikeTargetU = targetU;
			this.lastGodlikeTargetW = targetW;
			double shadeFactor = Math.abs(targetW) < 0.8 ? 0.0 : (0.55 + maid.getRandom().nextDouble() * 0.50);
			this.lastHitRecoveryShade = (targetW >= 0.0 ? 1.0 : -1.0) * BadmintonGodlikeTactics.GODLIKE_RECOVER_SHADE_W * shadeFactor;
			targetPoint = new Vec3d(
					court.center.x + oppDir.x * targetU + rightAxis.x * targetW,
					court.floorY,
					court.center.z + oppDir.z * targetU + rightAxis.z * targetW);
			solvedVelocity = useSmash
					? BadmintonCourtGeometry.solveMaidGodlikeSmashShot(
							sPos, targetPoint, court, oppDir, atk.degMin, atk.degMax, atk.preferDeg,
							doubles, atk.minNetClear, atk.edgeMargin, jumpSmash || myU < 4.8)
					: BadmintonCourtGeometry.solveMaidAttackShot(
							sPos, targetPoint, court, oppDir, atk.degMin, atk.degMax, atk.preferDeg,
							false, doubles, atk.minNetClear, atk.edgeMargin);
		} else {
			double dropProb = diff == MaidPingPongDifficulty.EASY ? 0.08
					: (diff == MaidPingPongDifficulty.NORMAL ? 0.22
					: (diff == MaidPingPongDifficulty.HARD ? 0.34 : 0.42));
			double smashTriggerProb = diff == MaidPingPongDifficulty.EASY ? 0.0
					: (diff == MaidPingPongDifficulty.NORMAL ? 0.22
					: (diff == MaidPingPongDifficulty.HARD ? 0.55 : 0.85));
			double aimNoise = diff == MaidPingPongDifficulty.EASY ? 0.90
					: (diff == MaidPingPongDifficulty.NORMAL ? 0.55
					: (diff == MaidPingPongDifficulty.HARD ? 0.30 : 0.15));

			useSmash = !isServe && (jumpSmash || standingSmash || (this.smashMeter >= 0.999F
					&& maid.getRandom().nextDouble() < smashTriggerProb));
			isDrop = !isServe && !useSmash && myU <= 5.4
					&& maid.getRandom().nextDouble() < dropProb;

			double safeHalfW = (doubles ? court.halfAcrossDoubles : court.halfAcrossSingles) - 0.85;
			if (isServe) {
				boolean highServe = !doubles || maid.getRandom().nextBoolean();
				targetU = highServe ? (court.halfAlong - 1.55) : 3.20;
				targetW = (maid.getRandom().nextDouble() * 2.0 - 1.0) * (safeHalfW * 0.55);
				degMin = highServe ? 32.0 : 18.0;
				degMax = highServe ? 54.0 : 38.0;
				preferDeg = highServe ? 44.0 : 28.0;
				basePower = highServe ? 0.78 : 0.36;
			} else if (useSmash) {
				targetU = 6.0 + maid.getRandom().nextDouble() * 4.0;
				double cornerBias = diff == MaidPingPongDifficulty.LUNATIC ? 0.85 : 0.55;
				targetW = (maid.getRandom().nextBoolean() ? 1.0 : -1.0) * safeHalfW * cornerBias;
				degMin = jumpSmash ? -16.0 : -8.0;
				degMax = 18.0;
				preferDeg = jumpSmash ? -4.0 : 4.0;
				basePower = 0.90;
			} else if (isDrop) {
				targetU = 2.05 + maid.getRandom().nextDouble() * 1.95;
				targetW = (maid.getRandom().nextDouble() * 2.0 - 1.0) * (safeHalfW * 0.80);
				degMin = 12.0;
				degMax = 38.0;
				preferDeg = 24.0;
				basePower = 0.28 + maid.getRandom().nextDouble() * 0.12;
			} else {
				double clearFloor = diff == MaidPingPongDifficulty.EASY ? 5.8 : 8.4;
				double clearSpan = diff == MaidPingPongDifficulty.EASY ? 2.6 : 2.5;
				targetU = clearFloor + maid.getRandom().nextDouble() * clearSpan;
				targetW = (maid.getRandom().nextDouble() * 2.0 - 1.0) * (safeHalfW * (diff == MaidPingPongDifficulty.EASY ? 0.45 : 0.82));
				degMin = 30.0;
				degMax = 56.0;
				preferDeg = 42.0;
				basePower = (diff == MaidPingPongDifficulty.EASY ? 0.58 : 0.70) + maid.getRandom().nextDouble() * 0.18;
			}

			if (staminaActive && stamina < MatchStamina.EXHAUSTED_THRESHOLD && !isServe) {
				double shrink = MatchStamina.shotSpeedMultiplier(stamina);
				targetU = MathHelper.lerp(shrink, 3.2, targetU);
			}
			targetU += (maid.getRandom().nextDouble() * 2.0 - 1.0) * aimNoise;
			targetW += (maid.getRandom().nextDouble() * 2.0 - 1.0) * aimNoise;
			targetU = MathHelper.clamp(targetU, 1.85, court.halfAlong - 1.05);
			targetW = MathHelper.clamp(targetW, -safeHalfW, safeHalfW);

			targetPoint = new Vec3d(
					court.center.x + oppDir.x * targetU + rightAxis.x * targetW,
					court.floorY,
					court.center.z + oppDir.z * targetU + rightAxis.z * targetW);
			solvedVelocity = BadmintonCourtGeometry.solveMaidShot(
					sPos, targetPoint, court, oppDir, degMin, degMax, preferDeg, useSmash, doubles);
			if (isServe && solvedVelocity.dotProduct(oppDir) <= 0.15) {
				Vec3d safeDir = targetPoint.subtract(sPos);
				Vec3d flat = new Vec3d(safeDir.x, 0.0, safeDir.z);
				flat = flat.dotProduct(oppDir) <= 0.10 ? oppDir : flat.normalize();
				solvedVelocity = new Vec3d(flat.x * 0.56, 0.48, flat.z * 0.56);
			}
		}

		snapFacingToward(maid, targetPoint);
		StrokeType animStroke = useSmash
				? StrokeType.CHOP_FOREHAND
				: (isDrop || sPos.y < court.floorY + 1.35
				? StrokeType.PUSH_FOREHAND
				: (basePower >= 0.65 ? StrokeType.LOOP_FOREHAND : StrokeType.DRIVE_FOREHAND));
		ModNetworking.broadcastEntityAnim(world, maid, EntityAnimCache.SPORT_BADMINTON,
				PlayerHand.FOREHAND, animStroke, (float) basePower, useSmash ? 11 : 10, 0);
		boolean hitOk = shuttle.hitByRacket(maid, solvedVelocity, basePower, useSmash, jumpSmash);
		if (hitOk) {
			this.hitCooldownTicks = diff == MaidPingPongDifficulty.GODLIKE ? 4 : 6;
			if (staminaActive) {
				float drainMul = ScoreboardMatchRegistry.getStaminaDrainMultiplier(world, maid.getUuid())
						* diff.maidStaminaDrainScale();
				ScoreboardMatchRegistry.consumeStamina(world, maid.getUuid(),
						MatchStamina.badmintonHitCost(basePower, useSmash, jumpSmash) * drainMul);
			}
			if (useSmash) {
				this.smashMeter = 0.0F;
			} else if (!isServe) {
				float gain = diff == MaidPingPongDifficulty.GODLIKE ? 0.55F : 0.22F;
				this.smashMeter = Math.min(1.0F, this.smashMeter + gain);
			}
		}
	}

	private boolean isAssignedServer(EntityMaid maid, BadmintonCourtGeometry.CourtSpec court, Vec3d uAxis,
									 ScoreboardBlockEntity activeMatch, LivingEntity opponent) {
		if (activeMatch != null) {
			return maid.getUuid().equals(activeMatch.getCurrentServerUuid());
		}
		if (opponent == null) {
			return true;
		}
		if (opponent instanceof EntityMaid) {
			return maid.getUuid().compareTo(opponent.getUuid()) < 0;
		}
		return false;
	}

	private void moveToward(EntityMaid maid, BadmintonCourtGeometry.CourtSpec court, Vec3d target, float speed, boolean chasing) {
		double minU = 0.75;
		Vec3d maidAxis = court.uAxis().multiply(this.maidSideSign);
		Vec3d wAxis = court.wAxis();
		double relU = MathHelper.clamp(target.subtract(court.center).dotProduct(maidAxis), minU, court.halfAlong + 3.0);
		double relW = MathHelper.clamp(target.subtract(court.center).dotProduct(wAxis),
				-(court.halfAcrossDoubles + 2.2), court.halfAcrossDoubles + 2.2);
		Vec3d safe = new Vec3d(
				court.center.x + maidAxis.x * relU + wAxis.x * relW,
				court.floorY,
				court.center.z + maidAxis.z * relU + wAxis.z * relW);

		double maidU = maid.getPos().subtract(court.center).dotProduct(maidAxis);
		double maidW = maid.getPos().subtract(court.center).dotProduct(wAxis);
		if (maidU < 0.35) {
			this.sideSwitchWaitTicks++;
			if (this.sideSwitchWaitTicks > 80) {
				maid.refreshPositionAndAngles(safe.x, safe.y, safe.z, maid.getYaw(), maid.getPitch());
				this.motionState.reset();
		this.godlikeMemory.reset();
		this.lastHitRecoveryShade = 0.0;
				MaidMotionController.forceBrakeAndStopNav(maid, true);
				this.sideSwitchWaitTicks = 0;
				return;
			}
			double detourW = maidW >= 0.0 ? (court.halfAcrossDoubles + 1.15) : -(court.halfAcrossDoubles + 1.15);
			double detourU = Math.abs(maidW) < court.halfAcrossDoubles + 0.55
					? (maidU < -0.45 ? -0.45 : 1.50)
					: 1.85;
			Vec3d detour = new Vec3d(
					court.center.x + maidAxis.x * detourU + wAxis.x * detourW,
					court.floorY,
					court.center.z + maidAxis.z * detourU + wAxis.z * detourW);
			MaidMotionController.driveTo(maid, detour, Math.max(speed, 0.56F), false, true, this.motionState, BadmintonMaidProfile.MOTION_PROFILE);
			return;
		}
		this.sideSwitchWaitTicks = 0;
		MaidMotionController.driveTo(maid, safe, speed, chasing, false, this.motionState, BadmintonMaidProfile.MOTION_PROFILE);
	}

	private static LivingEntity findBadmintonTeammate(ServerWorld world, EntityMaid maid,
													  BadmintonCourtGeometry.CourtSpec court,
													  Vec3d uAxis, int sideSign,
													  ScoreboardBlockEntity activeMatch) {
		if (activeMatch != null && activeMatch.isDoublesMode() && activeMatch.isParticipant(maid.getUuid())) {
			UUID partnerId = activeMatch.getPartnerUuid(maid.getUuid());
			if (partnerId != null) {
				Entity e = world.getEntity(partnerId);
				if (e instanceof LivingEntity && e.isAlive()) {
					return (LivingEntity) e;
				}
			}
		}
		if (activeMatch != null && !activeMatch.isDoublesMode()) {
			return null;
		}
		Box box = Box.of(court.center, 44.0, 20.0, 44.0);
		List<PlayerEntity> sameSidePlayers = world.getEntitiesByClass(PlayerEntity.class, box,
				p -> !p.isSpectator() && p.isAlive() && BadmintonRacketItem.isHoldingPlayerRacket(p));
		for (int i = 0; i < sameSidePlayers.size(); i++) {
			PlayerEntity p = sameSidePlayers.get(i);
			int pSide = (activeMatch != null && activeMatch.assignedSideSign(p.getUuid()) != 0)
					? activeMatch.assignedSideSign(p.getUuid())
					: (p.getPos().subtract(court.center).dotProduct(uAxis) >= 0.0 ? 1 : -1);
			if (pSide == sideSign) {
				return p;
			}
		}
		List<EntityMaid> sameSideMaids = world.getEntitiesByClass(EntityMaid.class, box,
				other -> other != maid && other.isAlive()
						&& other.getMainHandStack().getItem() instanceof MaidBadmintonRacketItem);
		for (int i = 0; i < sameSideMaids.size(); i++) {
			EntityMaid other = sameSideMaids.get(i);
			int oSide = (activeMatch != null && activeMatch.assignedSideSign(other.getUuid()) != 0)
					? activeMatch.assignedSideSign(other.getUuid())
					: (other.getPos().subtract(court.center).dotProduct(uAxis) >= 0.0 ? 1 : -1);
			if (oSide == sideSign) {
				return other;
			}
		}
		return null;
	}

	private static Vec3d computeDoublesComplementaryWorldSpot(BadmintonCourtGeometry.CourtSpec court,
															  Vec3d maidAxis, Vec3d rightAxis,
															  LivingEntity teammate, double defaultLaneSign) {
		Vec3d rel = teammate.getPos().subtract(court.center);
		double mateU = rel.dotProduct(maidAxis);
		double mateW = rel.dotProduct(rightAxis);
		double[] local = BadmintonDoublesHelper.computeComplementarySpot(
				mateU, mateW, defaultLaneSign, court.halfAlong, court.halfAcrossDoubles);
		Vec3d p = court.center.add(maidAxis.multiply(local[0])).add(rightAxis.multiply(local[1]));
		return new Vec3d(p.x, court.floorY, p.z);
	}

	private static LivingEntity findOpponent(ServerWorld world, EntityMaid maid,
											   BadmintonCourtGeometry.CourtSpec court, Vec3d uAxis,
											   ScoreboardBlockEntity activeMatch) {
		if (activeMatch != null && activeMatch.getPhase() == ScoreboardBlockEntity.PHASE_PLAYING) {
			int mySide = activeMatch.assignedSideSign(maid.getUuid());
			if (mySide != 0) {
				if (activeMatch.isNoRulesMode()) {
					List<UUID> opp = activeMatch.getNoRulesTeamCopy(-mySide);
					if (!opp.isEmpty()) {
						Entity e = world.getEntity(opp.get(0));
						if (e instanceof LivingEntity && e.isAlive()) {
							return (LivingEntity) e;
						}
					}
				} else {
					UUID other = (mySide == activeMatch.getSideSignA()) ? activeMatch.getParticipantB() : activeMatch.getParticipantA();
					if (other != null) {
						Entity e = world.getEntity(other);
						if (e instanceof LivingEntity && e.isAlive()) {
							return (LivingEntity) e;
						}
					}
				}
			}
		}
		Box box = Box.of(court.center, 56.0, 32.0, 56.0);
		List<PlayerEntity> players = world.getEntitiesByClass(PlayerEntity.class, box, p -> !p.isSpectator() && p.isAlive());
		for (int i = 0; i < players.size(); i++) {
			PlayerEntity p = players.get(i);
			if (MaidPingPongCompat.isPlayerHoldingAnyPaddle(p)) {
				return p;
			}
		}
		List<EntityMaid> others = world.getEntitiesByClass(EntityMaid.class, box,
				o -> o != maid && o.isAlive() && o.getMainHandStack().getItem() instanceof MaidBadmintonRacketItem);
		return others.isEmpty() ? (players.isEmpty() ? null : players.get(0)) : others.get(0);
	}

	private static ShuttlecockEntity findActiveShuttle(ServerWorld world, BadmintonCourtGeometry.CourtSpec court) {
		Box box = Box.of(court.center, 64.0, 256.0, 64.0);
		List<ShuttlecockEntity> list = world.getEntitiesByClass(ShuttlecockEntity.class, box, s -> !s.isRemoved());
		return list.isEmpty() ? null : list.get(0);
	}

	private static void lookAt(EntityMaid maid, Vec3d pos) {
		MaidMotionController.lockLookHorizontally(maid, pos);
	}

	private void lookAtShuttleOrNet(EntityMaid maid, BadmintonCourtGeometry.CourtSpec court,
									Vec3d sPos, Vec3d oppDir) {
		double horizDist = Math.hypot(sPos.x - maid.getX(), sPos.z - maid.getZ());
		if (this.motionState.settled || horizDist < BadmintonMaidProfile.MOTION_PROFILE.lookLockDist) {
			Vec3d netAhead = court.center.add(oppDir.multiply(5.0));
			MaidMotionController.lockLookHorizontally(maid, netAhead);
			return;
		}
		MaidMotionController.lockLookHorizontally(maid, sPos);
	}

	private static void snapFacingToward(EntityMaid maid, Vec3d target) {
		double dx = target.x - maid.getX();
		double dz = target.z - maid.getZ();
		if (dx * dx + dz * dz < 1.0e-6) {
			return;
		}
		float yaw = (float) (MathHelper.atan2(dz, dx) * 57.29577951308232) - 90.0F;
		maid.setYaw(yaw);
		maid.setHeadYaw(yaw);
		maid.bodyYaw = yaw;
	}

	/**
	 * 判定女仆是否应当主动放掉明显出界球（严禁把 11.0 格双打后发球线或高吊悬空未落地来球误判为出界）：
	 * 仅当完整弹道已收敛落地（hasGroundLanding）且落点显著越过有效边界 + 边线容差 + 难度放球边距时返回 true。
	 */
	public static boolean shouldLeaveShuttle(MaidPingPongDifficulty diff, BadmintonCourtGeometry.CourtSpec court,
											  boolean doubles, double landU, double landW, boolean hasGroundLanding) {
		return shouldLeaveShuttle(diff, court, doubles, landU, landW, hasGroundLanding, false, true, 0);
	}

	public static boolean shouldLeaveShuttle(MaidPingPongDifficulty diff, BadmintonCourtGeometry.CourtSpec court,
											  boolean doubles, double landU, double landW, boolean hasGroundLanding,
											  boolean isServe, boolean expectRightBox, int maidSideSign) {
		if (!hasGroundLanding || landU < 0.0 || court == null) {
			return false;
		}
		double lineTol = BadmintonPhysics.SHUTTLE_RADIUS + 0.18;
		double validHalfW = court.halfAcross(doubles) + lineTol;
		double validHalfU = court.halfAlong + lineTol;
		double leaveMargin;
		if (diff == MaidPingPongDifficulty.GODLIKE) {
			leaveMargin = 0.28;
		} else if (diff == MaidPingPongDifficulty.LUNATIC) {
			leaveMargin = 0.36;
		} else if (diff == MaidPingPongDifficulty.HARD) {
			leaveMargin = 0.44;
		} else if (diff == MaidPingPongDifficulty.NORMAL) {
			leaveMargin = 0.85;
		} else {
			leaveMargin = 1.25;
		}
		if (landU > (validHalfU + leaveMargin) || Math.abs(landW) > (validHalfW + leaveMargin)) {
			return true;
		}
		if (!isServe) {
			return false;
		}
		// 羽毛球接发球放球：明显短于前发球线（3.5）、双打长于后发球线（11.0）、或明显落入错区
		if (landU < (BadmintonCourtGeometry.FRONT_SERVICE_LINE_U - lineTol - leaveMargin)) {
			return true;
		}
		if (doubles && landU > (BadmintonCourtGeometry.DOUBLES_LONG_SERVICE_LINE_U + lineTol + leaveMargin)) {
			return true;
		}
		if (maidSideSign != 0) {
			Vec3d maidAxis = court.uAxis().multiply(maidSideSign);
			Vec3d wAxis = court.wAxis();
			Vec3d landWorld = court.center.add(maidAxis.multiply(landU)).add(wAxis.multiply(landW));
			double landOppRight = landWorld.subtract(court.center).dotProduct(court.serviceRightAxis(maidSideSign));
			double diagErr = expectRightBox ? -landOppRight : landOppRight;
			if (diagErr > (lineTol + leaveMargin)) {
				return true;
			}
		}
		return false;
	}
}
