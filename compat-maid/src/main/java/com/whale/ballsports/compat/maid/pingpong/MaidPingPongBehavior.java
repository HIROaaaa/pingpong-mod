package com.whale.ballsports.compat.maid.pingpong;

import com.whale.ballsports.compat.maid.MaidBallSportsTask;
import com.whale.ballsports.compat.maid.MaidPingPongCompat;
import com.whale.ballsports.compat.maid.MaidPingPongData;
import com.whale.ballsports.compat.maid.MaidPingPongDifficulty;
import com.whale.ballsports.compat.maid.MaidPingPongDrillMode;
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
import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.sport.pingpong.block.PingPongTableBlock;
import com.whale.ballsports.sport.pingpong.entity.PingPongBallEntity;
import com.whale.ballsports.sport.pingpong.item.MaidPingPongPaddleItem;
import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.core.match.MatchBallHelper;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.core.match.ScoreboardMatchRegistry;
import com.whale.ballsports.core.server.PaddlePoseTracker;
import com.whale.ballsports.sport.pingpong.physics.PingPongContact;
import com.whale.ballsports.sport.pingpong.physics.PingPongPhysics;
import com.whale.ballsports.core.util.PlayerHand;
import com.whale.ballsports.core.util.StrokeType;
import com.whale.ballsports.sport.pingpong.physics.TableGeometry;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.brain.EntityLookTarget;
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
 * 车万女仆乒乓球对战 AI 行为（运行在服务端 20Hz）：
 * - 支持「玩家 vs 女仆」与「女仆 vs 女仆」对战，以及记分牌正式赛；
 * - 平时站在己方端线外地面，接台内短球时会安全前迎贴近台边/边线伸手，但绝不踩上球台；
 * - 背包/副手有乒乓球时按轮次两跳发球（先跳己方半台再过网落对方半台），无球不发球。
 */
public class MaidPingPongBehavior extends MaidCheckRateTask {

	private static final int SERVE_COOLDOWN_DEFAULT = 30;
	private static final double ENDLINE_CLEARANCE_MIN = TableGeometry.TABLE_HALF_ALONG + 0.36;
	private static final double ENDLINE_CLEARANCE_MAX = TableGeometry.TABLE_HALF_ALONG + 5.60;
	private static final double READY_OFFSET_BEHIND_END = TableGeometry.TABLE_HALF_ALONG + 0.85;
	private static final double SIDELINE_CLEARANCE = TableGeometry.TABLE_HALF_ACROSS + 0.42;
	private static final double SWEET_SPOT_REACH = 1.15;
	private static final double PADDLE_HAND_BODY_OFFSET = 0.32;

	private enum ErrorKind {
		NONE,
		NET_FAULT,
		OUT_OF_BOUNDS
	}

	private int maidSideSign = 1;
	private int prevObservedSideSign = 0;
	private int sideSwitchWaitTicks = 0;
	private int reactionDelayTicks;
	private int hitCooldownTicks;
	private int serveCooldownTicks = SERVE_COOLDOWN_DEFAULT;
	private UUID lastObservedBallHitter;
	private UUID activeRallyBallUuid;
	private boolean missedThisBall;
	private int freePlayServeToggle;
	private int serveVariantCounter;
	private int lastGodlikeServeStyle = -1;
	private float smashMeter;
	private BlockPos observedMatchPos;
	private int observedMatchPhase = -1;
	private int observedMatchGames = -1;
	private int noBallIdleTicks;
	private int yieldCooldownTicks;
	private Vec3d yieldSpot;
	private final MaidMotionController.MotionState motionState = new MaidMotionController.MotionState();
	private final Map<UUID, Vec3d> oppPrevPos = new HashMap<UUID, Vec3d>();
	private final MaidTacticalMemory godlikeMemory = new MaidTacticalMemory();
	private Vec3d smoothedIntercept;
	private double lastGodlikeTargetU = 1.6;
	private double lastGodlikeTargetW = 0.0;
	private double lastHitRecoveryShade = 0.0;
	private PlayerHand lastHand = PlayerHand.FOREHAND;
	private int drillCornerSide = 1;
	private boolean celebratingActive;
	private int celebrationGroundPauseTicks;
	private int serveSettleTicks;
	private int serveApproachTicks;
	private StrokeType lastWindupSentStroke;
	private long lastWindupSentTick = -100L;
	private UUID claimBallUuid;
	private int claimMotionRevision = -1;
	private MaidDoublesClaim.TeamBallClaim activePingPongClaim = MaidDoublesClaim.TeamBallClaim.MAID_CLAIM;
	private int partnerAwayTicks = 0;

	public MaidPingPongBehavior() {
		super(ImmutableMap.of(), 2400, 2400);
		this.setMaxCheckRate(1);
	}

	@Override
	protected boolean shouldRun(ServerWorld world, EntityMaid maid) {
		if (!super.shouldRun(world, maid)) {
			return false;
		}
		if (!isValidState(world, maid)) {
			return false;
		}
		TableGeometry.TableSpec table = findNearestTableSpec(world, maid);
		ensureHomeMode(world, maid, table, computeSafeHomeAnchor(maid, table, null));
		return true;
	}

	@Override
	protected boolean shouldKeepRunning(ServerWorld world, EntityMaid maid, long time) {
		return isValidState(world, maid);
	}

	@Override
	protected void finishRunning(ServerWorld world, EntityMaid maid, long time) {
		this.smashMeter = 0.0F;
		this.prevObservedSideSign = 0;
		this.sideSwitchWaitTicks = 0;
		this.observedMatchPos = null;
		this.observedMatchPhase = -1;
		this.observedMatchGames = -1;
		this.motionState.reset();
		this.godlikeMemory.reset();
		this.lastHitRecoveryShade = 0.0;
		this.smoothedIntercept = null;
		if (this.celebratingActive) {
			ScoreboardMatchRegistry.clearVictoryCelebrationEntity(world, maid);
			this.celebratingActive = false;
		}
		this.celebrationGroundPauseTicks = 0;
		this.serveSettleTicks = 0;
		this.serveApproachTicks = 0;
		this.lastWindupSentStroke = null;
		this.claimBallUuid = null;
		this.claimMotionRevision = -1;
		this.activePingPongClaim = MaidDoublesClaim.TeamBallClaim.MAID_CLAIM;
		this.partnerAwayTicks = 0;
		MaidPingPongCompat.reclaimInvalidMatchBallsForMaid(maid);
		forceBrakeAndStopNav(maid, true);
		maid.getBrain().forget(MemoryModuleType.LOOK_TARGET);
	}

	private static void forceBrakeAndStopNav(EntityMaid maid, boolean dampHoriz) {
		MaidMotionController.forceBrakeAndStopNav(maid, dampHoriz);
	}

	private static TableGeometry.TableSpec findNearestTableSpec(ServerWorld world, EntityMaid maid) {
		TableGeometry.TableSpec spec = TableGeometry.findTableSpec(world, maid.getPos());
		if (spec == null) {
			spec = TableGeometry.findTableSpec(world, Vec3d.ofCenter(maid.getBrainSearchPos()));
		}
		return spec;
	}

	private static BlockPos computeSafeHomeAnchor(EntityMaid maid, TableGeometry.TableSpec table, Vec3d preferredSpot) {
		if (preferredSpot != null) {
			return BlockPos.ofFloored(preferredSpot);
		}
		if (table == null) {
			return maid.getBlockPos();
		}
		Vec3d uAxis = table.alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
		double u = maid.getPos().subtract(table.center).dotProduct(uAxis);
		double sign = u < 0.0 ? -1.0 : 1.0;
		double safeU = Math.max(Math.abs(u), table.halfAlong + (table.isGiant ? 1.25 : 0.85));
		double groundY = table.center.y - table.topY;
		Vec3d safe = table.center.add(uAxis.multiply(sign * safeU));
		return BlockPos.ofFloored(safe.x, groundY, safe.z);
	}

	/**
	 * 打球时自动切换为居家模式（Home Mode），并严格将 Home 锚点设为女仆自身端线外地面位置（严禁设为球台中央），
	 * 彻底杜绝 FollowOwner 瞬移到玩家脚边或 SchedulePos 越界瞬移回球台中心。
	 */
	private static void ensureHomeMode(ServerWorld world, EntityMaid maid, TableGeometry.TableSpec table, BlockPos safeHomeBlock) {
		ensureHomeMode(world, maid, table, safeHomeBlock, false);
	}

	private static void ensureHomeMode(ServerWorld world, EntityMaid maid, TableGeometry.TableSpec table,
									   BlockPos safeHomeBlock, boolean forceUpdateAnchor) {
		if (maid == null || safeHomeBlock == null) {
			return;
		}
		boolean anchorTrappedAtTableCenter = table != null && table.anchor != null
				&& table.anchor.equals(maid.getSchedulePos().getWorkPos());
		boolean needInit = forceUpdateAnchor
				|| !maid.isHomeModeEnable()
				|| !maid.getSchedulePos().isConfigured()
				|| anchorTrappedAtTableCenter;
		if (!needInit) {
			return;
		}
		maid.setInSittingPose(false);
		if (table != null && table.isGiant && maid.getSchedule() != MaidSchedule.ALL) {
			maid.setSchedule(MaidSchedule.ALL);
		}
		maid.setHomeModeEnable(true);
		maid.getSchedulePos().setWorkPos(safeHomeBlock);
		maid.getSchedulePos().setIdlePos(safeHomeBlock);
		maid.getSchedulePos().setSleepPos(safeHomeBlock);
		if (world != null) {
			maid.getSchedulePos().setDimension(world.getRegistryKey().getValue());
		}
		maid.getSchedulePos().setConfigured(true);
		maid.getSchedulePos().setHomeModeEnable(maid, safeHomeBlock);
		maid.setPositionTarget(safeHomeBlock, (table != null && table.isGiant) ? 64 : 24);
	}

	private static void keepHomeRangeUnlocked(EntityMaid maid, TableGeometry.TableSpec table, Vec3d readySpot, boolean chasing) {
		if (maid == null || table == null || !table.isGiant || readySpot == null) {
			return;
		}
		BlockPos readyBlock = BlockPos.ofFloored(readySpot);
		BlockPos currentWork = maid.getSchedulePos().getWorkPos();
		if (chasing && maid.getBlockPos().getSquaredDistance(currentWork) > 100.0) {
			maid.getSchedulePos().setWorkPos(maid.getBlockPos());
			maid.getSchedulePos().restrictTo(maid);
		} else if (!chasing && !readyBlock.equals(currentWork) && maid.getBlockPos().getSquaredDistance(readyBlock) <= 100.0) {
			maid.getSchedulePos().setWorkPos(readyBlock);
			maid.getSchedulePos().restrictTo(maid);
		}
	}

	private boolean isValidState(ServerWorld world, EntityMaid maid) {
		return maid.canBrainMoving()
				&& MaidPingPongPaddleItem.isAnyMaidPaddle(maid.getMainHandStack())
				&& findNearestTableSpec(world, maid) != null;
	}

	@Override
	protected void keepRunning(ServerWorld world, EntityMaid maid, long time) {
		net.minecraft.entity.effect.StatusEffectInstance speedInst =
				maid.getStatusEffect(net.minecraft.entity.effect.StatusEffects.SPEED);
		if (speedInst != null && !speedInst.shouldShowParticles() && speedInst.getDuration() <= 25) {
			maid.removeStatusEffect(net.minecraft.entity.effect.StatusEffects.SPEED);
		}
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
		if (this.yieldCooldownTicks > 0) {
			this.yieldCooldownTicks--;
		}
		if (this.serveCooldownTicks > 0) {
			this.serveCooldownTicks--;
		}

		TableGeometry.TableSpec table = findNearestTableSpec(world, maid);
		if (table == null) {
			return;
		}
		Vec3d celebFace = ScoreboardMatchRegistry.getCelebrationFacePos(world, maid.getUuid());
		if (celebFace != null) {
			this.celebratingActive = true;
			maid.getBrain().forget(MemoryModuleType.WALK_TARGET);
			maid.getNavigation().stop();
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
			lookAtHorizontally(maid, celebFace);
			return;
		} else if (this.celebratingActive) {
			this.celebratingActive = false;
			this.celebrationGroundPauseTicks = 0;
		}
		BlockPos tablePos = table.anchor;
		boolean alongX = table.alongX;
		boolean isGiantTable = table.isGiant;
		boolean giantPaddle = MaidPingPongPaddleItem.isGiantMaidPaddle(maid.getMainHandStack());
		Vec3d tableCenter = table.center;
		double groundY = tableCenter.y - table.topY;
		Vec3d uAxis = alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
		Vec3d wAxis = uAxis.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();

		MaidPingPongDifficulty diff = maid.getOrCreateData(
				MaidPingPongExtension.PINGPONG_DATA, MaidPingPongData.DEFAULT).difficulty();
		PingPongMaidProfile.TierParams tp = PingPongMaidProfile.of(diff);
		ScoreboardBlockEntity activeMatch = ScoreboardMatchRegistry.findActiveMatchNear(world, tableCenter);
		boolean staminaActive = activeMatch != null && activeMatch.isStaminaEnabled()
				&& activeMatch.isParticipant(maid.getUuid());
		float maidStamina = staminaActive ? ScoreboardMatchRegistry.getStamina(maid.getUuid())
				: com.whale.ballsports.core.match.MatchStamina.MAX_STAMINA;
		boolean inIntermission = activeMatch != null && activeMatch.isIntermission();
		if (staminaActive) {
			if (inIntermission) {
				maidStamina = com.whale.ballsports.core.match.MatchStamina.recover(
						maidStamina, com.whale.ballsports.core.match.MatchStamina.IDLE_RECOVER_PER_TICK * diff.maidStaminaRecoverScale());
			} else {
				float drainMul = ScoreboardMatchRegistry.getStaminaDrainMultiplier(world, maid.getUuid()) * diff.maidStaminaDrainScale();
				double hDelta = Math.hypot(maid.getX() - maid.prevX, maid.getZ() - maid.prevZ);
				double hVel = Math.hypot(maid.getVelocity().x, maid.getVelocity().z);
				double moveMag = Math.max(hDelta, hVel);
				if (moveMag > 0.22D) {
					maidStamina = com.whale.ballsports.core.match.MatchStamina.drain(
							maidStamina, com.whale.ballsports.core.match.MatchStamina.SPRINT_DRAIN_PER_TICK * 0.65F * drainMul);
				} else if (maid.isOnGround() && moveMag > com.whale.ballsports.core.match.MatchStamina.WALK_MOVE_DEADZONE) {
					maidStamina = com.whale.ballsports.core.match.MatchStamina.drain(
							maidStamina, com.whale.ballsports.core.match.MatchStamina.WALK_DRAIN_PER_TICK * 0.75F * drainMul);
				} else {
					maidStamina = com.whale.ballsports.core.match.MatchStamina.recover(
							maidStamina, com.whale.ballsports.core.match.MatchStamina.IDLE_RECOVER_PER_TICK * diff.maidStaminaRecoverScale());
				}
			}
			ScoreboardMatchRegistry.setStamina(world, maid.getUuid(), maidStamina);
		}
		float effectiveMoveSpeed = tp.moveSpeed * (isGiantTable ? 2.25F : (giantPaddle ? 1.25F : 1.0F));
		if (staminaActive && maidStamina <= com.whale.ballsports.core.match.MatchStamina.EXHAUSTED_THRESHOLD
				&& diff != MaidPingPongDifficulty.GODLIKE) {
			effectiveMoveSpeed *= 0.85F;
		}
		boolean isOfficialSingleOrDoubles = activeMatch != null && !activeMatch.isNoRulesMode()
				&& activeMatch.isParticipant(maid.getUuid());
		boolean isNoRulesChaos = (activeMatch != null && activeMatch.isNoRulesMode())
				|| (isGiantTable && !isOfficialSingleOrDoubles);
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
			if (this.observedMatchPhase == ScoreboardBlockEntity.PHASE_PLAYING) {
				this.smashMeter = 0.0F;
			}
			this.observedMatchPos = null;
			this.observedMatchPhase = -1;
			this.observedMatchGames = -1;
		}
		LivingEntity opponent = findOpponent(world, maid, table, uAxis, activeMatch);

		int matchAssignedSide = activeMatch != null ? activeMatch.assignedSideSign(maid.getUuid()) : 0;
		if (matchAssignedSide != 0) {
			this.maidSideSign = matchAssignedSide;
		} else if (opponent != null) {
			double oppU = opponent.getPos().subtract(tableCenter).dotProduct(uAxis);
			double myU = maid.getPos().subtract(tableCenter).dotProduct(uAxis);
			if (Math.abs(oppU) > 0.25 && ((myU >= 0.0) != (oppU >= 0.0) || !(opponent instanceof EntityMaid))) {
				this.maidSideSign = oppU >= 0.0 ? -1 : 1;
			} else if (opponent instanceof EntityMaid) {
				// 两只女仆初始同侧时按 UUID 拆开，确保各站一端不会挤在同一侧
				this.maidSideSign = maid.getUuid().compareTo(opponent.getUuid()) < 0 ? -1 : 1;
			} else {
				this.maidSideSign = oppU >= 0.0 ? -1 : 1;
			}
		} else {
			double maidU = maid.getPos().subtract(tableCenter).dotProduct(uAxis);
			this.maidSideSign = maidU >= 0.0 ? 1 : -1;
		}

		boolean sideSwitchedThisTick = (this.prevObservedSideSign != 0 && this.prevObservedSideSign != this.maidSideSign);
		this.prevObservedSideSign = this.maidSideSign;
		if (sideSwitchedThisTick) {
			this.motionState.reset();
			this.smoothedIntercept = null;
			this.yieldSpot = null;
			this.yieldCooldownTicks = 0;
			this.godlikeMemory.reset();
			this.serveSettleTicks = 0;
			this.serveApproachTicks = 0;
			this.sideSwitchWaitTicks = 0;
		}

		Vec3d maidAxis = uAxis.multiply(this.maidSideSign);
		Vec3d oppDir = maidAxis.multiply(-1.0);
		Vec3d serverRight = oppDir.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();

		boolean isDoublesMatch = activeMatch != null && activeMatch.isDoublesMode() && activeMatch.isParticipant(maid.getUuid());
		LivingEntity teammate = isNoRulesChaos
				? null
				: findSameSideTeammate(world, maid, tableCenter, uAxis, this.maidSideSign, activeMatch);
		boolean hasPartner = !isNoRulesChaos && (isDoublesMatch || teammate != null);
		boolean isRightLane;
		if (isDoublesMatch) {
			UUID srv = activeMatch.getCurrentServerUuid();
			UUID rcv = activeMatch.getDoublesReceiverUuid();
			isRightLane = maid.getUuid().equals(srv) || maid.getUuid().equals(rcv);
		} else if (teammate != null) {
			LivingEntity oppTeammate = findSameSideTeammate(world, null, tableCenter, uAxis, -this.maidSideSign, null);
			if (oppTeammate != null && opponent != null) {
				boolean iAmServer = isFreePlayServeTurn(world, tablePos, this.maidSideSign, maid, teammate);
				int fpTurn = ScoreboardMatchRegistry.freePlayServeTurn(world, tablePos);
				int fpServerSide = (fpTurn == 0 || fpTurn == 2) ? -1 : 1;
				int fpServerSlot = (fpTurn < 2) ? 0 : 1;
				boolean iAmSlot0 = maid.getUuid().compareTo(teammate.getUuid()) < 0;
				boolean iAmReceiver = (this.maidSideSign == -fpServerSide) && ((iAmSlot0 && fpServerSlot == 0) || (!iAmSlot0 && fpServerSlot == 1));
				isRightLane = iAmServer || iAmReceiver;
			} else {
				isRightLane = maid.getUuid().compareTo(teammate.getUuid()) < 0;
			}
		} else {
			isRightLane = true;
		}
		boolean doublesDiagonalServe = isDoublesMatch
				|| (!isNoRulesChaos && teammate != null && findSameSideTeammate(world, null, tableCenter, uAxis, -this.maidSideSign, null) != null);
		double giantLaneWidth = Math.min(3.60, table.halfAcross * 0.42);
		double laneOffset = hasPartner ? (isRightLane ? (isGiantTable ? giantLaneWidth : 0.80) : -(isGiantTable ? giantLaneWidth : 0.80)) : 0.0;
		double partnerDepth = hasPartner ? (isRightLane ? 0.0 : (isGiantTable ? 1.35 : 0.45)) : 0.0;
		Vec3d readySpot;
		int[] noRulesSlot = activeMatch != null ? activeMatch.getNoRulesSlotInfo(maid.getUuid()) : null;
		if (noRulesSlot != null) {
			readySpot = ArenaBallPredictionCache.computeArenaGridSpot(table, this.maidSideSign, noRulesSlot[0], noRulesSlot[1]);
		} else if (isGiantTable && isNoRulesChaos) {
			int hashSlot = Math.abs(maid.getUuid().hashCode()) % 50;
			readySpot = ArenaBallPredictionCache.computeArenaGridSpot(table, this.maidSideSign, hashSlot, 50);
		} else {
			double shadeW = (!isGiantTable && !hasPartner && diff == MaidPingPongDifficulty.GODLIKE)
					? this.lastHitRecoveryShade
					: laneOffset;
			double readyBackOffset = isGiantTable ? 1.15 : 0.85;
			readySpot = groundPoint(tableCenter
					.add(maidAxis.multiply((table.halfAlong + readyBackOffset) + partnerDepth))
					.add(serverRight.multiply(shadeW)), groundY);
		}
		boolean isDesignatedServer;
		if (activeMatch != null && activeMatch.isParticipant(maid.getUuid())) {
			isDesignatedServer = maid.getUuid().equals(activeMatch.getCurrentServerUuid());
		} else if (!isNoRulesChaos && teammate != null
				&& findSameSideTeammate(world, null, tableCenter, uAxis, -this.maidSideSign, null) != null) {
			isDesignatedServer = isFreePlayServeTurn(world, tablePos, this.maidSideSign, maid, teammate);
		} else {
			isDesignatedServer = !hasPartner || isRightLane;
		}
		double detourPrefSide = (laneOffset >= 0.0 ? 1.0 : -1.0) * serverRight.dotProduct(wAxis);
		if (Math.abs(detourPrefSide) < 0.25) {
			detourPrefSide = isRightLane ? 1.0 : -1.0;
		}
		ensureHomeMode(world, maid, table, computeSafeHomeAnchor(maid, table, readySpot), sideSwitchedThisTick || inIntermission);
		PingPongBallEntity ball = findActiveBall(world, table);

		if (ball == null) {
			this.noBallIdleTicks++;
			// 每一分 / 每一小局结束或新开前清空女仆必杀充能与让位计时
			this.smashMeter = 0.0F;
			this.yieldCooldownTicks = 0;
			this.yieldSpot = null;
			this.lastObservedBallHitter = null;
			this.activeRallyBallUuid = null;
			this.missedThisBall = false;
			this.smoothedIntercept = null;
			this.claimBallUuid = null;
			this.claimMotionRevision = -1;
			this.activePingPongClaim = MaidDoublesClaim.TeamBallClaim.MAID_CLAIM;
			this.partnerAwayTicks = 0;
			this.godlikeMemory.reset();
			boolean isAssignedNoRulesServer = activeMatch != null && activeMatch.isNoRulesMode()
					&& maid.getUuid().equals(activeMatch.getCurrentServerUuid());
			double myReadyW = readySpot.subtract(tableCenter).dotProduct(serverRight);
			double serveW = MathHelper.clamp(myReadyW, -(table.halfAcross - 1.25), table.halfAcross - 1.25);
			Vec3d idleSpot = isAssignedNoRulesServer
					? groundPoint(tableCenter
					.add(maidAxis.multiply(table.halfAlong + (isGiantTable ? 1.15 : 0.85)))
					.add(serverRight.multiply(serveW)), groundY)
					: readySpot;
			keepHomeRangeUnlocked(maid, table, readySpot, isAssignedNoRulesServer);

			boolean attemptServe = shouldAttemptServe(world, table, maid, opponent, teammate, activeMatch, maidAxis, wAxis, serverRight, idleSpot, isDoublesMatch, isRightLane, doublesDiagonalServe);
			double serveMaxDist = isGiantTable ? 1.85 : 1.05;
			double maidUNow = maid.getPos().subtract(tableCenter).dotProduct(maidAxis);
			boolean inServeZone = attemptServe && maidUNow >= table.halfAlong + 0.35
					&& horizDist(maid.getPos(), idleSpot) <= serveMaxDist;
			if (!inIntermission && isDesignatedServer && !isOnOrOverTable(maid, table, maidAxis, wAxis)
					&& MaidPingPongCompat.hasPingPongBall(maid) && this.serveCooldownTicks <= 0) {
				this.serveApproachTicks++;
			} else {
				this.serveApproachTicks = 0;
			}

			if (inIntermission) {
				this.serveApproachTicks = 0;
				this.serveSettleTicks = 0;
				float switchSpeed = Math.max(effectiveMoveSpeed, isGiantTable ? 1.28F : 0.72F);
				moveForSideSwitchOrRally(maid, table, idleSpot, maidAxis, wAxis, groundY, switchSpeed,
						detourPrefSide, isRightLane, hasPartner, true, false, activeMatch);
				lookAtHorizontally(maid, tableCenter);
				return;
			}
			if (isDesignatedServer && this.motionState.settled
					&& horizDist(maid.getPos(), idleSpot) > PingPongMaidProfile.SERVE_SPOT_STOP_DIST + 0.15) {
				this.motionState.settled = false;
			}
			if (!inServeZone && isDesignatedServer && this.serveApproachTicks >= 60 && this.serveCooldownTicks <= 0
					&& maidUNow >= table.halfAlong + 0.15 && maid.isOnGround()
					&& MaidPingPongCompat.hasPingPongBall(maid)) {
				maid.refreshPositionAndAngles(idleSpot.x, idleSpot.y, idleSpot.z, maid.getYaw(), maid.getPitch());
				this.motionState.reset();
				forceBrakeAndStopNav(maid, true);
				maidUNow = maid.getPos().subtract(tableCenter).dotProduct(maidAxis);
				attemptServe = shouldAttemptServe(world, table, maid, opponent, teammate, activeMatch, maidAxis, wAxis, serverRight, idleSpot, isDoublesMatch, isRightLane, doublesDiagonalServe);
				inServeZone = attemptServe && maidUNow >= table.halfAlong + 0.35
						&& horizDist(maid.getPos(), idleSpot) <= serveMaxDist;
			}
			if (inServeZone) {
				forceBrakeAndStopNav(maid, true);
				this.motionState.settled = true;
				snapFacingToward(maid, tableCenter);
			} else {
				double approachStopOverride = isDesignatedServer ? PingPongMaidProfile.SERVE_SPOT_STOP_DIST : -1.0;
				moveForSideSwitchOrRally(maid, table, idleSpot, maidAxis, wAxis, groundY,
						Math.max(effectiveMoveSpeed, maidUNow < 0.25 ? (isGiantTable ? 1.28F : 0.72F) : effectiveMoveSpeed),
						detourPrefSide, isRightLane, hasPartner, true, false, activeMatch, approachStopOverride);
			}
			lookAtHorizontally(maid, tableCenter);

			double horizSpeedSq = maid.getVelocity().x * maid.getVelocity().x + maid.getVelocity().z * maid.getVelocity().z;
			boolean settledAtServe = inServeZone && maid.isOnGround() && horizSpeedSq <= 0.025;
			if (settledAtServe) {
				this.serveSettleTicks++;
				snapFacingToward(maid, tableCenter);
			} else {
				this.serveSettleTicks = 0;
			}
			boolean forceServeFallback = attemptServe && maidUNow >= table.halfAlong + 0.25 && maid.isOnGround()
					&& this.serveApproachTicks >= 35 && this.serveCooldownTicks <= 0;
			if (forceServeFallback) {
				forceBrakeAndStopNav(maid, true);
				snapFacingToward(maid, tableCenter);
			}

			if ((settledAtServe && this.serveSettleTicks >= 7) || forceServeFallback) {
				net.minecraft.item.ItemStack consumedBall = this.serveCooldownTicks <= 0
						? MaidPingPongCompat.consumePingPongBallStack(maid)
						: net.minecraft.item.ItemStack.EMPTY;
				if (!consumedBall.isEmpty()) {
					this.serveSettleTicks = 0;
					this.serveApproachTicks = 0;
					Vec3d oppFront = doublesDiagonalServe
							? tableCenter.add(maidAxis.multiply(-table.halfAlong * 0.60)).add(serverRight.multiply(-table.halfAcross * 0.48))
							: tableCenter.add(maidAxis.multiply(-table.halfAlong * 0.60));
					snapFacingToward(maid, oppFront);
					double tossSpeed = (isGiantTable ? 0.215 : 0.26) + maid.getRandom().nextDouble() * (isGiantTable ? 0.035 : 0.05);
					PingPongBallEntity tossed = PingPongBallEntity.tossFromMaid(
							world, maid, oppFront.subtract(maid.getPos()).normalize(), tossSpeed);
					if (tossed != null && MatchBallHelper.isMatchBall(consumedBall)) {
						tossed.setMatchBallInfo(true,
								MatchBallHelper.getBoardPos(consumedBall),
								MatchBallHelper.getSessionUuid(consumedBall));
					}
					com.whale.ballsports.core.net.ModNetworking.broadcastEntityAnim(
							world, maid, com.whale.ballsports.core.client.EntityAnimCache.SPORT_PINGPONG,
							PlayerHand.FOREHAND, StrokeType.PUSH_FOREHAND, 0.45F, 10, 0);
					world.playSound(null, maid.getX(), maid.getY(), maid.getZ(),
							SoundEvents.ENTITY_SNOWBALL_THROW, SoundCategory.NEUTRAL, 0.55F, 1.25F);
					if (isGiantTable) {
						BallSportsMod.LOGGER.info("[ballsports] Giant/Arena maid {} tossed serve at ({}, {}, {})",
								maid.getUuid(), String.format("%.1f", maid.getX()), String.format("%.1f", maid.getY()), String.format("%.1f", maid.getZ()));
					}
					this.serveCooldownTicks = isGiantTable ? 12 : ((diff == MaidPingPongDifficulty.EASY) ? 60 : 48);
					this.reactionDelayTicks = 0;
					this.freePlayServeToggle++;
					this.serveVariantCounter++;
				}
			}
			return;
		}
		if (inIntermission) {
			this.serveSettleTicks = 0;
			this.serveApproachTicks = 0;
			float switchSpeed = Math.max(effectiveMoveSpeed, isGiantTable ? 1.28F : 0.72F);
			moveForSideSwitchOrRally(maid, table, readySpot, maidAxis, wAxis, groundY, switchSpeed,
					detourPrefSide, isRightLane, hasPartner, true, false, activeMatch);
			lookAtHorizontally(maid, tableCenter);
			return;
		}
		this.noBallIdleTicks = 0;
		this.serveSettleTicks = 0;
		this.serveApproachTicks = 0;

		this.serveCooldownTicks = Math.min(this.serveCooldownTicks, isGiantTable ? 8 : (diff == MaidPingPongDifficulty.EASY ? 36 : 26));
		if (ball.isReturning() || ball.isPointEnded()) {
			this.smashMeter = 0.0F;
			this.yieldCooldownTicks = 0;
			this.yieldSpot = null;
			this.smoothedIntercept = null;
			this.activeRallyBallUuid = null;
			this.lastObservedBallHitter = null;
			this.claimBallUuid = null;
			this.claimMotionRevision = -1;
			this.activePingPongClaim = MaidDoublesClaim.TeamBallClaim.MAID_CLAIM;
			this.partnerAwayTicks = 0;
			this.godlikeMemory.reset();
			keepHomeRangeUnlocked(maid, table, readySpot, false);
			if (!inIntermission && isDesignatedServer && this.motionState.settled
					&& horizDist(maid.getPos(), readySpot) > PingPongMaidProfile.SERVE_SPOT_STOP_DIST + 0.15) {
				this.motionState.settled = false;
			}
			moveMaidSafelyCore(maid, table, readySpot, maidAxis, wAxis, groundY, effectiveMoveSpeed * 0.95F,
					detourPrefSide, isRightLane, hasPartner, true, false,
					(!inIntermission && isDesignatedServer) ? PingPongMaidProfile.SERVE_SPOT_STOP_DIST : -1.0);
			lookAtHorizontally(maid, tableCenter);
			return;
		}

		if (!ball.getUuid().equals(this.activeRallyBallUuid)) {
			// 新球 / 新一小局开始：强制清空上一小局残留的必杀充能
			this.smashMeter = 0.0F;
			this.yieldCooldownTicks = 0;
			this.yieldSpot = null;
			this.activeRallyBallUuid = ball.getUuid();
			this.missedThisBall = false;
			this.claimBallUuid = ball.getUuid();
			this.claimMotionRevision = -1;
			this.activePingPongClaim = MaidDoublesClaim.TeamBallClaim.MAID_CLAIM;
			this.partnerAwayTicks = 0;
		}

		UUID currentHitter = ball.getLastHitterUuid();
		if (currentHitter != null && !currentHitter.equals(this.lastObservedBallHitter)) {
			this.lastObservedBallHitter = currentHitter;
			this.missedThisBall = false;
			if (!maid.getUuid().equals(currentHitter)) {
				this.reactionDelayTicks = tp.reactionTicks;
			}
		}

		Vec3d ballPos = ball.getBoundingBox().getCenter();
		Vec3d ballVel = ball.getPhysicsVelocity();
		double uBall = ballPos.subtract(tableCenter).dotProduct(maidAxis);
		double wBall = ballPos.subtract(tableCenter).dotProduct(wAxis);
		double vu = ballVel.dotProduct(maidAxis);
		boolean selfServeToss = ball.isAwaitingServe() && maid.getUuid().equals(currentHitter);
		boolean myTurnToHit;
		if (selfServeToss) {
			myTurnToHit = true;
		} else if (isNoRulesChaos) {
			myTurnToHit = !ball.isTeamHitLocked(this.maidSideSign, world.getTime());
		} else if (isDoublesMatch) {
			UUID exp = activeMatch.getDoublesExpectedHitterUuid();
			myTurnToHit = exp == null || maid.getUuid().equals(exp);
		} else if (hasPartner) {
			UUID lastTeamHitter = ball.getLastTeamHitterUuid(this.maidSideSign);
			myTurnToHit = lastTeamHitter == null || !maid.getUuid().equals(lastTeamHitter);
		} else {
			myTurnToHit = true;
		}
		boolean hitByOpponent;
		if (isNoRulesChaos) {
			hitByOpponent = !ball.isAwaitingServe()
					&& currentHitter != null
					&& ball.getLastHitterSide() != this.maidSideSign;
		} else {
			hitByOpponent = !ball.isAwaitingServe()
					&& currentHitter != null
					&& !maid.getUuid().equals(currentHitter)
					&& (teammate == null || !teammate.getUuid().equals(currentHitter));
		}
		double approachMargin = isGiantTable ? -(table.halfAlong * 0.25) : 0.10;
		boolean incomingToMaid = hitByOpponent && myTurnToHit && (vu > 0.012 || uBall > approachMargin);

		if (selfServeToss) {
			this.smoothedIntercept = null;
			double myReadyW = readySpot.subtract(tableCenter).dotProduct(serverRight);
			double serveW = MathHelper.clamp(myReadyW, -(table.halfAcross - 1.25), table.halfAcross - 1.25);
			Vec3d serveAnchor = isNoRulesChaos
					? groundPoint(tableCenter
					.add(maidAxis.multiply(table.halfAlong + (isGiantTable ? 1.15 : 0.85)))
					.add(serverRight.multiply(serveW)), groundY)
					: readySpot;
			keepHomeRangeUnlocked(maid, table, readySpot, true);
			moveMaidSafely(maid, table, serveAnchor, maidAxis, wAxis, groundY, effectiveMoveSpeed, detourPrefSide, true, false);
			maid.getBrain().remember(MemoryModuleType.LOOK_TARGET, new EntityLookTarget(ball, false));
			boolean droppedToStrike = ball.age >= 12 && ballVel.y <= -0.035 && ballPos.y <= maid.getEyePos().y + (isGiantTable ? 0.45 : 0.18);
			boolean fallbackTimeout = ball.age >= (isGiantTable ? 24 : 18) && ballPos.y <= tableCenter.y + (isGiantTable ? 2.40 : 0.95);
			if ((droppedToStrike || fallbackTimeout) && this.hitCooldownTicks <= 0) {
				performHit(world, activeMatch, table, maid, ball, opponent, diff, maidAxis, wAxis, true, doublesDiagonalServe, teammate, ErrorKind.NONE);
			}
			return;
		}

		if (incomingToMaid && (this.reactionDelayTicks <= 0 || diff != MaidPingPongDifficulty.EASY)) {
			this.yieldCooldownTicks = 0;
			if (isNoRulesChaos) {
				ArenaBallPredictionCache.Prediction pred = ArenaBallPredictionCache.getOrCompute(
						world, ball, table, this.maidSideSign, activeMatch, maid);
				double backupSq = isGiantTable ? 196.0 : 20.25;
				boolean isPrimary = pred != null && maid.getUuid().equals(pred.primaryAssignee);
				boolean isAssigned = isPrimary || (isGiantTable && pred != null
						&& maid.getUuid().equals(pred.secondaryAssignee)
						&& maid.getPos().squaredDistanceTo(pred.interceptPos) < backupSq);
				if (isAssigned && pred.interceptPos != null) {
					Vec3d shifted = pred.interceptPos.subtract(serverRight.multiply(PADDLE_HAND_BODY_OFFSET));
					if (this.smoothedIntercept == null || shifted.squaredDistanceTo(this.smoothedIntercept) > 0.03) {
						this.smoothedIntercept = shifted;
					}
					boolean allowRescue = isGiantTable && isPrimary && pred.allowOnTableRescue;
					keepHomeRangeUnlocked(maid, table, readySpot, true);
					moveMaidSafely(maid, table, this.smoothedIntercept, maidAxis, wAxis, groundY, effectiveMoveSpeed, detourPrefSide, false, allowRescue);
				} else {
					if (!isGiantTable) {
						myTurnToHit = false;
					}
					this.smoothedIntercept = null;
					Vec3d dynamicSpot = noRulesSlot != null
							? ArenaBallPredictionCache.computeDynamicSupportSpot(
									world, maid, table, this.maidSideSign, noRulesSlot[0], noRulesSlot[1], ball, activeMatch, groundY)
							: readySpot;
					keepHomeRangeUnlocked(maid, table, dynamicSpot, true);
					moveMaidSafely(maid, table, dynamicSpot, maidAxis, wAxis, groundY, effectiveMoveSpeed * 0.94F, detourPrefSide, true, false);
				}
			} else if (hasPartner) {
				// 双打同样基于 ArenaBallPredictionCache 锁定唯一主接球手，非主接球手立即让位，绝不双人同抢一球
				ArenaBallPredictionCache.Prediction pred = ArenaBallPredictionCache.getOrCompute(
						world, ball, table, this.maidSideSign, activeMatch, maid);
				boolean expectedLocked = isDoublesMatch && activeMatch != null && activeMatch.getDoublesExpectedHitterUuid() != null;
				boolean isStriker = expectedLocked ? myTurnToHit : (pred == null || maid.getUuid().equals(pred.primaryAssignee));
				Vec3d interceptPos = ((pred != null && pred.interceptPos != null)
						? pred.interceptPos
						: ArenaBallPredictionCache.predictInterceptForSpec(
								ball.getPos(), ballVel, ball.getSpin(), table, maidAxis, wAxis, groundY));
				if (teammate instanceof PlayerEntity) {
					PlayerEntity matePlayer = (PlayerEntity) teammate;
					int motionRev = ball.getMotionRevision();
					if (!ball.getUuid().equals(this.claimBallUuid) || motionRev != this.claimMotionRevision) {
						this.claimBallUuid = ball.getUuid();
						this.claimMotionRevision = motionRev;
						this.activePingPongClaim = null;
						this.partnerAwayTicks = 0;
					}
					long nowTick = world.getTime();
					double hitU = interceptPos.subtract(tableCenter).dotProduct(maidAxis);
					double hitRight = interceptPos.subtract(tableCenter).dotProduct(serverRight);
					double mateU = matePlayer.getPos().subtract(tableCenter).dotProduct(maidAxis);
					double mateRight = matePlayer.getPos().subtract(tableCenter).dotProduct(serverRight);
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
							&& (nowTick - mateState.lastPingPongWhiffTick) >= 0L
							&& (nowTick - mateState.lastPingPongWhiffTick) <= 10L
							&& !matePlayer.getUuid().equals(ball.getLastHitterUuid());
					boolean ballPastBehind = hitU > mateU + 0.65 && uBall > mateU + 0.35 && playerDist > 1.50;
					int estTicksLeft = Math.min(25, Math.max(0, (int) Math.round(interceptPos.distanceTo(ballPos) / Math.max(0.22, ballVel.length()))));
					double maidLaneSign = isRightLane ? 1.0 : -1.0;

					MaidDoublesClaim.ClaimDecision decision = PingPongDoublesHelper.decideClaim(
							isDoublesMatch, expectedLocked, myTurnToHit,
							playerDist, playerHorizSpeed, speedToward, playerMovingToward,
							this.partnerAwayTicks, playerWhiffed, ballPastBehind,
							maidDist, hitRight, maidLaneSign, estTicksLeft, this.activePingPongClaim);
					this.activePingPongClaim = decision.claim;
					this.partnerAwayTicks = decision.updatedAwayTicks;
					if (decision.claim == MaidDoublesClaim.TeamBallClaim.RESCUE_OVERRIDE) {
						this.reactionDelayTicks = 0;
					}
					isStriker = decision.canMaidChaseAndHit();
				}
				if (isStriker) {
					myTurnToHit = true;
					Vec3d rawIntercept = interceptPos.subtract(serverRight.multiply(PADDLE_HAND_BODY_OFFSET));
					if (this.smoothedIntercept == null || rawIntercept.squaredDistanceTo(this.smoothedIntercept) > 0.03) {
						this.smoothedIntercept = rawIntercept;
					}
					boolean allowRescue = isGiantTable && this.smoothedIntercept.y >= (tableCenter.y - 0.25);
					moveMaidSafely(maid, table, this.smoothedIntercept, maidAxis, wAxis, groundY, effectiveMoveSpeed, detourPrefSide, false, allowRescue);
				} else {
					myTurnToHit = false;
					this.smoothedIntercept = null;
					double ballRight = ballPos.subtract(tableCenter).dotProduct(serverRight);
					Vec3d waitSpot = computePingPongYieldWorldSpot(
							table, teammate, ballRight, isRightLane ? 1.0 : -1.0,
							maidAxis, serverRight, groundY, laneOffset);
					moveMaidSafely(maid, table, waitSpot, maidAxis, wAxis, groundY, Math.max(effectiveMoveSpeed, 0.56F), detourPrefSide, true, false);
				}
			} else {
				Vec3d rawIntercept = ArenaBallPredictionCache.predictInterceptForSpec(
						ball.getPos(), ballVel, ball.getSpin(), table, maidAxis, wAxis, groundY)
						.subtract(serverRight.multiply(PADDLE_HAND_BODY_OFFSET));
				// 接球追击阶段紧密追踪每次弹跳与旋转变化（仅过滤 <0.17 格的微抖，绝不滞后于短球/折线球）
				if (this.smoothedIntercept == null || rawIntercept.squaredDistanceTo(this.smoothedIntercept) > 0.03) {
					this.smoothedIntercept = rawIntercept;
				}
				boolean allowRescue = isGiantTable && this.smoothedIntercept.y >= (tableCenter.y - 0.25);
				moveMaidSafely(maid, table, this.smoothedIntercept, maidAxis, wAxis, groundY, effectiveMoveSpeed, detourPrefSide, false, allowRescue);
			}
		} else {
			this.smoothedIntercept = null;
			Vec3d waitSpot = readySpot;
			float waitSpeed = effectiveMoveSpeed * 0.90F;
			if (isNoRulesChaos && noRulesSlot != null) {
				waitSpot = ArenaBallPredictionCache.computeDynamicSupportSpot(
						world, maid, table, this.maidSideSign, noRulesSlot[0], noRulesSlot[1], ball, activeMatch, groundY);
				waitSpeed = effectiveMoveSpeed * 0.94F;
			}
			keepHomeRangeUnlocked(maid, table, waitSpot, isNoRulesChaos);
			if (!myTurnToHit && hasPartner) {
				// 双打让位机制：刚击球后或当前轮到队友击球时，主动退后并向非击球侧让开 >= 1.6 格通道
				double ballRight = ballPos.subtract(tableCenter).dotProduct(serverRight);
				Vec3d humanYield = teammate != null
						? computePingPongYieldWorldSpot(
								table, teammate, ballRight, isRightLane ? 1.0 : -1.0,
								maidAxis, serverRight, groundY, laneOffset)
						: null;
				if (humanYield != null) {
					waitSpot = humanYield;
				} else if (this.yieldCooldownTicks > 0 && this.yieldSpot != null) {
					waitSpot = this.yieldSpot;
				} else {
					double mateRight = laneOffset;
					double clearDir = Math.abs(ballRight) > 0.20 ? (ballRight >= 0.0 ? -1.0 : 1.0) : (mateRight >= 0.0 ? -1.0 : 1.0);
					waitSpot = groundPoint(tableCenter
							.add(maidAxis.multiply((table.halfAlong + 0.85) + 1.05))
							.add(serverRight.multiply(clearDir * (table.halfAcross + 0.10))), groundY);
				}
				waitSpeed = Math.max(effectiveMoveSpeed, 0.56F);
				if (teammate != null && maid.squaredDistanceTo(teammate) < (PingPongDoublesHelper.MIN_YIELD_SPACING * PingPongDoublesHelper.MIN_YIELD_SPACING)) {
					Vec3d away = maid.getPos().subtract(teammate.getPos());
					double awayHoriz = Math.hypot(away.x, away.z);
					if (awayHoriz > 1.0e-4 && maid.isOnGround()) {
						maid.addVelocity((away.x / awayHoriz) * 0.10, 0.0, (away.z / awayHoriz) * 0.10);
						maid.velocityModified = true;
					}
				}
			}
			moveMaidSafely(maid, table, waitSpot, maidAxis, wAxis, groundY, waitSpeed, detourPrefSide, true, false);
		}
		if (this.motionState.settled || horizDist(maid.getPos(), ballPos) < PingPongMaidProfile.MOTION_PROFILE.lookLockDist) {
			lookAtHorizontally(maid, tableCenter.add(oppDir.multiply(4.0)));
		} else {
			maid.getBrain().remember(MemoryModuleType.LOOK_TARGET, new EntityLookTarget(ball, false));
		}

		boolean alreadyHitByMaid = maid.getUuid().equals(currentHitter);
		// #5 严格要求来球必须在己方半台实际弹跳一次后再击球，杜绝未落台提前凌空拦击
		boolean bouncedOnMaidHalf = ball.getLastBounceSide() == this.maidSideSign;
		boolean shortBallOnTable = bouncedOnMaidHalf && uBall < (isGiantTable ? table.halfAlong * 0.72 : 1.85);
		boolean isServeReturnShot = activeMatch != null && activeMatch.getRallyHits() <= 1;

		Vec3d prevBallPos = ballPos.subtract(ballVel);
		Vec3d handPos = paddleHandPos(maid, oppDir, serverRight);
		double curHandDist = handPos.distanceTo(ballPos);
		double segHandDist = distToSegment(handPos, prevBallPos, ballPos);
		double reachDist = Math.min(curHandDist, segHandDist + 0.08);
		double behindBody = ballPos.subtract(maid.getPos()).dotProduct(maidAxis);
		boolean farBall = uBall > table.halfAlong + (isGiantTable ? 2.50 : 1.05);
		double effectiveReach;
		if (diff == MaidPingPongDifficulty.EASY) {
			effectiveReach = shortBallOnTable ? 1.18 : tp.hitReach;
		} else if (diff == MaidPingPongDifficulty.NORMAL) {
			effectiveReach = shortBallOnTable ? 1.62 : (farBall ? 1.68 : tp.hitReach);
		} else if (diff == MaidPingPongDifficulty.GODLIKE) {
			effectiveReach = shortBallOnTable ? 2.18 : (farBall ? 2.25 : tp.hitReach);
		} else if (diff == MaidPingPongDifficulty.LUNATIC) {
			effectiveReach = shortBallOnTable ? 2.00 : (farBall ? 2.08 : tp.hitReach);
		} else {
			effectiveReach = shortBallOnTable ? 1.84 : (farBall ? 1.90 : tp.hitReach);
		}
		if (giantPaddle || isGiantTable) {
			double bonus = giantPaddle ? (isGiantTable ? 2.25 : 0.70) : 1.75;
			effectiveReach += bonus;
			if (isGiantTable) {
				effectiveReach = Math.max(effectiveReach, 3.95);
			}
		}
		boolean urgentRescue = isServeReturnShot
				|| shortBallOnTable
				|| (ballPos.y <= tableCenter.y + (isGiantTable ? 0.48 : 0.18) && ballVel.y <= 0.0)
				|| uBall > table.halfAlong + (isGiantTable ? 4.20 : 1.50)
				|| Math.abs(wBall) > table.halfAcross * 0.78
				|| behindBody > 0.10;
		double diveBonus = (diff == MaidPingPongDifficulty.GODLIKE ? 0.50
				: (diff == MaidPingPongDifficulty.LUNATIC ? 0.40 : (diff == MaidPingPongDifficulty.HARD ? 0.25 : 0.10)));
		double hitReachLimit = urgentRescue ? (effectiveReach + diveBonus) : effectiveReach;
		double maxBehind = isGiantTable ? 2.50 : (urgentRescue ? 1.48 : 1.22);

		boolean canHitRally = !alreadyHitByMaid
				&& myTurnToHit
				&& !this.missedThisBall
				&& !ball.isAwaitingServe()
				&& bouncedOnMaidHalf
				&& behindBody <= maxBehind
				&& uBall >= (isGiantTable ? 0.50 : 0.25)
				&& uBall <= table.halfAlong + (diff == MaidPingPongDifficulty.EASY ? (isGiantTable ? 6.5 : 1.65) : (isGiantTable ? 19.50 : 5.90))
				&& ballPos.y >= tableCenter.y - 0.92
				&& ballPos.y <= tableCenter.y + (isGiantTable ? 5.80 : 2.15)
				&& reachDist <= hitReachLimit;

		// 来球临近前 6~10 tick 提前进入乒乓球正/反手蓄力引拍姿态，击球瞬间无缝接挥拍
		if (!canHitRally && incomingToMaid && !alreadyHitByMaid && !this.missedThisBall
				&& !ball.isAwaitingServe() && this.hitCooldownTicks <= 0 && !selfServeToss) {
			double speedNow = Math.max(0.18, ballVel.length());
			double ticksToReach = reachDist / speedNow;
			if ((bouncedOnMaidHalf || uBall > -(table.halfAlong * 0.25))
					&& ticksToReach >= 1.0 && ticksToReach <= 10.0
					&& reachDist <= (isGiantTable ? 12.0 : 5.5)) {
				PlayerHand previewHand = TableGeometry.detectAutoHand(world, maid, this.lastHand);
				StrokeType windupStroke = previewHand == PlayerHand.BACKHAND
						? StrokeType.PINGPONG_WINDUP_BACKHAND
						: StrokeType.PINGPONG_WINDUP_FOREHAND;
				long nowTime = world.getTime();
				if (this.lastWindupSentStroke != windupStroke || (nowTime - this.lastWindupSentTick) >= 5L) {
					com.whale.ballsports.core.net.ModNetworking.broadcastEntityAnim(
							world, maid, com.whale.ballsports.core.client.EntityAnimCache.SPORT_PINGPONG,
							previewHand, windupStroke, 0.72F, 12, 0);
					this.lastWindupSentStroke = windupStroke;
					this.lastWindupSentTick = nowTime;
				}
			}
		}

		if (canHitRally && this.reactionDelayTicks <= 0 && this.hitCooldownTicks <= 0) {
			double sweetSpot = SWEET_SPOT_REACH * (isGiantTable ? 2.45 : (giantPaddle ? 1.35 : 1.0));
			if (!urgentRescue && curHandDist > sweetSpot && shouldWaitForPingPongSweetSpot(
					maid, ball, ballPos, ballVel, table, maidAxis, handPos, curHandDist, hitReachLimit)) {
				PlayerHand previewHand = TableGeometry.detectAutoHand(world, maid, this.lastHand);
				StrokeType windupStroke = previewHand == PlayerHand.BACKHAND
						? StrokeType.PINGPONG_WINDUP_BACKHAND
						: StrokeType.PINGPONG_WINDUP_FOREHAND;
				long nowTime = world.getTime();
				if (this.lastWindupSentStroke != windupStroke || (nowTime - this.lastWindupSentTick) >= 5L) {
					com.whale.ballsports.core.net.ModNetworking.broadcastEntityAnim(
							world, maid, com.whale.ballsports.core.client.EntityAnimCache.SPORT_PINGPONG,
							previewHand, windupStroke, 0.78F, 12, 0);
					this.lastWindupSentStroke = windupStroke;
					this.lastWindupSentTick = nowTime;
				}
				return;
			}
			// 只要女仆跑进击球范围就一定真实挥拍击中球：正式比赛第 2 拍（接发）严禁高难随机失误；GODLIKE 仅极端边界杀球保留 2.5% 受迫极限失误
			double dynamicMiss = tp.missChance;
			if (Math.abs(wBall) > table.halfAcross * 0.57 && diff != MaidPingPongDifficulty.LUNATIC && diff != MaidPingPongDifficulty.GODLIKE) {
				dynamicMiss = Math.min(0.75, dynamicMiss * 1.45 + (diff == MaidPingPongDifficulty.EASY ? 0.14 : 0.03));
			}
			double inSpeed = ballVel.length() / Math.max(1.0, table.ballSpeedMultiplier() * 0.85);
			if (inSpeed > 0.76 && diff != MaidPingPongDifficulty.GODLIKE) {
				double speedBonus = diff == MaidPingPongDifficulty.EASY ? 0.35
						: (diff == MaidPingPongDifficulty.NORMAL ? 0.26
						: (diff == MaidPingPongDifficulty.HARD ? 0.12 : (inSpeed > 0.90 ? 0.04 : 0.0)));
				dynamicMiss = Math.min(0.90, dynamicMiss + speedBonus);
			} else if (diff == MaidPingPongDifficulty.GODLIKE && !isServeReturnShot
					&& inSpeed > 1.05 && Math.abs(wBall) > table.halfAcross * 0.80) {
				dynamicMiss = 0.025;
			}
			if (isServeReturnShot) {
				if (diff == MaidPingPongDifficulty.GODLIKE || diff == MaidPingPongDifficulty.LUNATIC || diff == MaidPingPongDifficulty.HARD) {
					dynamicMiss = 0.0;
				} else {
					dynamicMiss *= 0.45;
				}
			}
			ErrorKind hitError = ErrorKind.NONE;
			if (dynamicMiss > 0.0 && maid.getRandom().nextDouble() < dynamicMiss) {
				hitError = maid.getRandom().nextBoolean() ? ErrorKind.NET_FAULT : ErrorKind.OUT_OF_BOUNDS;
			}
			performHit(world, activeMatch, table, maid, ball, opponent, diff, maidAxis, wAxis, false, isDoublesMatch, hasPartner ? teammate : null, hitError);
			this.lastWindupSentStroke = null;
		}
		if (Math.abs(wBall) > (isGiantTable ? table.halfAcross + 5.5 : 5.0)) {
			moveMaidSafely(maid, table, readySpot, maidAxis, wAxis, groundY, effectiveMoveSpeed, detourPrefSide, true, false);
		}
	}

	private static boolean isFreePlayServeTurn(ServerWorld world, BlockPos tablePos, int sideSign,
											   EntityMaid maid, LivingEntity teammate) {
		int turn = ScoreboardMatchRegistry.freePlayServeTurn(world, tablePos);
		int serverSide = (turn == 0 || turn == 2) ? -1 : 1;
		int serverSlot = (turn < 2) ? 0 : 1;
		boolean iAmSlot0 = maid.getUuid().compareTo(teammate.getUuid()) < 0;
		return sideSign == serverSide && ((iAmSlot0 && serverSlot == 0) || (!iAmSlot0 && serverSlot == 1));
	}

	private boolean shouldAttemptServe(ServerWorld world, TableGeometry.TableSpec table, EntityMaid maid, LivingEntity opponent,
									   LivingEntity teammate, ScoreboardBlockEntity activeMatch,
									   Vec3d maidAxis, Vec3d wAxis, Vec3d serverRight, Vec3d readySpot,
									   boolean isDoublesMatch, boolean isRightLane, boolean doublesDiagonalServe) {
		Vec3d tableCenter = table.center;
		BlockPos tablePos = table.anchor;
		if (activeMatch != null && activeMatch.isParticipant(maid.getUuid())
				&& !maid.getUuid().equals(activeMatch.getCurrentServerUuid())) {
			return false;
		}
		if (opponent == null || isOnOrOverTable(maid, table, maidAxis, wAxis)) {
			return false;
		}
		if (!MaidPingPongCompat.hasPingPongBall(maid)) {
			return false;
		}
		double myU = maid.getPos().subtract(tableCenter).dotProduct(maidAxis);
		if (myU < table.halfAlong + 0.25) {
			return false;
		}
		if (doublesDiagonalServe) {
			double myRight = maid.getPos().subtract(tableCenter).dotProduct(serverRight);
			double minRight = table.isGiant ? 0.50 : 0.22;
			double maxReadyDist = table.isGiant ? 1.85 : 1.15;
			// 双打发球前需位于己方右半区准备点附近；保留合理寻路容差，避免方块中心对齐卡死或 Giant/Std 坐标混淆
			if (myRight < minRight || horizDist(maid.getPos(), readySpot) >= maxReadyDist) {
				return false;
			}
			if (teammate != null && (isOnOrOverTable(teammate, table, maidAxis, wAxis)
					|| (teammate instanceof EntityMaid
					&& teammate.getPos().subtract(tableCenter).dotProduct(maidAxis) < 0.0
					&& this.serveApproachTicks < 60))) {
				return false;
			}
			if (opponent instanceof EntityMaid
					&& this.serveApproachTicks < 60
					&& (isOnOrOverTable(opponent, table, maidAxis, wAxis)
					|| opponent.getPos().subtract(tableCenter).dotProduct(maidAxis) > -0.25)) {
				return false;
			}
		} else if (horizDist(maid.getPos(), readySpot) >= (table.isGiant ? 2.60 : 1.35)) {
			return false;
		}
		if (activeMatch != null && activeMatch.isParticipant(maid.getUuid())) {
			// 记分赛严格按官方发球轮换：仅轮到自己发球时才抛球
			return true;
		}
		if (!isDoublesMatch && teammate != null) {
			LivingEntity oppTeammate = findSameSideTeammate(world, null, tableCenter,
					table.alongX ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0),
					-this.maidSideSign, null);
			if (oppTeammate != null) {
				return isFreePlayServeTurn(world, tablePos, this.maidSideSign, maid, teammate);
			}
		}
		if (!isDoublesMatch && !isRightLane) {
			return false;
		}
		if (opponent instanceof PlayerEntity) {
			return MaidPingPongCompat.isPlayerHoldingAnyPaddle((PlayerEntity) opponent)
					&& opponent.getPos().distanceTo(tableCenter) < (table.isGiant ? 48.0 : 10.5);
		}
		if (opponent instanceof EntityMaid) {
			EntityMaid other = (EntityMaid) opponent;
			if (other.getPos().distanceTo(tableCenter) >= (table.isGiant ? 48.0 : 9.0)
					|| !MaidPingPongPaddleItem.isAnyMaidPaddle(other.getMainHandStack())) {
				return false;
			}
			// 对手女仆需先站到对面半场后再发球
			if (other.getPos().subtract(tableCenter).dotProduct(maidAxis) > -1.0) {
				return false;
			}
			if (!MaidPingPongCompat.hasPingPongBall(other)) {
				return true;
			}
			// 两只女仆都带球时：按 UUID 奇偶轮流发球，避免同时各自抛出一颗球
			boolean iAmFirst = maid.getUuid().compareTo(other.getUuid()) < 0;
			return (this.freePlayServeToggle % 2 == 0) == iAmFirst;
		}
		return false;
	}

	private void performHit(ServerWorld world, ScoreboardBlockEntity activeMatch, TableGeometry.TableSpec table,
							EntityMaid maid, PingPongBallEntity ball,
							LivingEntity opponent, MaidPingPongDifficulty diff,
							Vec3d maidAxis, Vec3d wAxis, boolean isServe,
							boolean doublesMatch, LivingEntity teammate, ErrorKind errorKind) {
		Vec3d tableCenter = table.center;
		boolean isGiantTable = table.isGiant;
		double speedMult = table.ballSpeedMultiplier();
		PlayerHand hand = TableGeometry.detectAutoHand(world, maid, this.lastHand);
		this.lastHand = hand;

		Vec3d ballOrigin = ball.getPos();
		Vec3d ballPos = ballOrigin.add(0.0, PingPongPhysics.BALL_RADIUS, 0.0);
		Vec3d oppDir = maidAxis.multiply(-1.0);
		Vec3d oppRight = oppDir.crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();
		double topspinIncoming = -ball.getSpin().dotProduct(new Vec3d(0.0, 1.0, 0.0).crossProduct(oppDir).normalize());
		double uBall = ballPos.subtract(tableCenter).dotProduct(maidAxis);

		PingPongMaidProfile.TierParams tp = PingPongMaidProfile.of(diff);
		double power = MathHelper.lerp(maid.getRandom().nextDouble(), tp.minPower, tp.maxPower);
		MaidPingPongData maidData = maid.getOrCreateData(MaidPingPongExtension.PINGPONG_DATA, MaidPingPongData.DEFAULT);
		MaidPingPongDrillMode drillMode = isServe ? MaidPingPongDrillMode.VERSUS : maidData.drillMode();
		// #3 发球多样性：0=近网短球下旋、1=急长底线奔球、2=大角度侧旋、3=追身球
		int serveStyle = isServe ? chooseServeStyle(maid, diff) : -1;
		boolean highTier = (diff == MaidPingPongDifficulty.HARD
				|| diff == MaidPingPongDifficulty.LUNATIC
				|| diff == MaidPingPongDifficulty.GODLIKE
				|| (isGiantTable && diff == MaidPingPongDifficulty.NORMAL));
		double smashMinU = (diff == MaidPingPongDifficulty.GODLIKE ? 0.45 : 1.10) * (isGiantTable ? 3.5 : 1.0);
		boolean smashWindow = errorKind == ErrorKind.NONE
				&& drillMode == MaidPingPongDrillMode.VERSUS
				&& !isServe && highTier
				&& this.smashMeter >= 0.999F
				&& uBall >= smashMinU
				&& ballPos.y >= tableCenter.y - (diff == MaidPingPongDifficulty.GODLIKE ? 0.10 : -0.02);
		double releaseChance = ballPos.y >= tableCenter.y + 0.20
				? (diff == MaidPingPongDifficulty.GODLIKE ? 0.98 : 0.92)
				: (diff == MaidPingPongDifficulty.GODLIKE ? 0.90 : (diff == MaidPingPongDifficulty.LUNATIC ? 0.65 : 0.55));
		boolean maidSmash = errorKind == ErrorKind.NONE && smashWindow && maid.getRandom().nextDouble() < releaseChance;
		double ballHeightAboveTable = ballPos.y - tableCenter.y;
		StrokeType stroke = chooseStroke(maid, table, diff, hand, topspinIncoming, uBall, ballHeightAboveTable, isServe, serveStyle);
		if (drillMode == MaidPingPongDrillMode.BACKSPIN) {
			stroke = uBall > (isGiantTable ? table.halfAlong * 0.62 : 1.55)
					? (hand == PlayerHand.BACKHAND ? StrokeType.CHOP_BACKHAND : StrokeType.CHOP_FOREHAND)
					: (hand == PlayerHand.BACKHAND ? StrokeType.PUSH_BACKHAND : StrokeType.PUSH_FOREHAND);
		} else if (drillMode == MaidPingPongDrillMode.TOPSPIN || drillMode == MaidPingPongDrillMode.ALTERNATING) {
			stroke = hand == PlayerHand.BACKHAND ? StrokeType.LOOP_BACKHAND : StrokeType.LOOP_FOREHAND;
		}
		if (maidSmash && (stroke.isPush() || stroke.isChop())) {
			stroke = ballHeightAboveTable >= (isGiantTable ? 0.55 : 0.24)
					? (hand == PlayerHand.BACKHAND ? StrokeType.LOOP_BACKHAND : StrokeType.LOOP_FOREHAND)
					: (hand == PlayerHand.BACKHAND ? StrokeType.DRIVE_BACKHAND : StrokeType.DRIVE_FOREHAND);
		}

		Vec3d targetPoint;
		if (errorKind == ErrorKind.NET_FAULT) {
			double netW = (maid.getRandom().nextDouble() * 2.0 - 1.0) * (table.halfAcross * 0.62);
			targetPoint = tableCenter.add(oppRight.multiply(netW));
		} else if (errorKind == ErrorKind.OUT_OF_BOUNDS) {
			double scale = isGiantTable ? 3.2 : 1.0;
			boolean outLong = maid.getRandom().nextBoolean();
			double outU = outLong
					? (table.halfAlong + (0.65 + maid.getRandom().nextDouble() * 0.85) * scale)
					: (table.halfAlong * (0.55 + maid.getRandom().nextDouble() * 0.40));
			double outW = outLong
					? ((maid.getRandom().nextDouble() * 2.0 - 1.0) * (table.halfAcross * 0.72))
					: ((maid.getRandom().nextBoolean() ? 1.0 : -1.0) * (table.halfAcross + (0.48 + maid.getRandom().nextDouble() * 0.65) * scale));
			targetPoint = tableCenter.add(oppDir.multiply(outU)).add(oppRight.multiply(outW));
		} else {
			targetPoint = chooseOpponentTarget(world, activeMatch, maid, table, opponent, diff, stroke,
					oppDir, oppRight, isServe, serveStyle, doublesMatch, smashWindow);
			if (drillMode == MaidPingPongDrillMode.ALTERNATING) {
				this.drillCornerSide = -this.drillCornerSide;
				targetPoint = tableCenter.add(oppDir.multiply(table.halfAlong * 0.58))
						.add(oppRight.multiply(this.drillCornerSide * (table.halfAcross * 0.63)));
			} else if (drillMode == MaidPingPongDrillMode.BACKSPIN || drillMode == MaidPingPongDrillMode.TOPSPIN) {
				targetPoint = tableCenter.add(oppDir.multiply(table.halfAlong * (drillMode == MaidPingPongDrillMode.BACKSPIN ? 0.46 : 0.62)))
						.add(oppRight.multiply((maid.getRandom().nextDouble() * 2.0 - 1.0) * (table.halfAcross * 0.19)));
			}
		}
		Vec3d toTargetHoriz = new Vec3d(targetPoint.x - ballOrigin.x, 0.0, targetPoint.z - ballOrigin.z);
		Vec3d forward = toTargetHoriz.lengthSquared() > 1.0e-6 ? toTargetHoriz.normalize() : oppDir;
		StrokeType.Basis basis = StrokeType.Basis.of(forward);

		double tiltHint = isServe
				? (serveStyle == 0 ? -0.35 : (serveStyle == 3 ? -0.15 : 0.12))
				: (stroke.isLoop() ? 0.38 : (stroke.isChop() ? -0.38 : (stroke.isPush() ? -0.18 : 0.10)));
		double tiltOffset = -tiltHint * PingPongBallEntity.PLAYER_TILT_MAX_DEGREES;
		double sideTilt = isServe && (serveStyle == 2 || serveStyle == 3)
				? ((serveStyle == 2 ? 1.0 : -1.0) * (this.serveVariantCounter % 2 == 0 ? 1.0 : -1.0) * Math.max(0.65, tp.maxSideTilt))
				: MathHelper.clamp((maid.getRandom().nextDouble() * 2.0 - 1.0) * tp.maxSideTilt, -1.0, 1.0);
		Vec3d normal = stroke.worldNormal(basis, tiltOffset);
		double sideDeg = sideTilt * PingPongBallEntity.SWING_SIDE_MAX_DEGREES * 0.55 + (hand == PlayerHand.FOREHAND ? 3.5 : -3.5);
		Vec3d swing = stroke.worldSwing(basis, sideDeg);
		PingPongContact.Result contact = PingPongContact.hit(
				ball.getPhysicsVelocity(), ball.getSpin(),
				PingPongPhysics.BALL_RADIUS, PingPongPhysics.MASS, PingPongPhysics.INERTIA,
				normal, swing, stroke.swingSpeed, power, stroke.surface);
		Vec3d spin = PingPongBallEntity.adjustStrokeSpin(stroke, contact.spin(), basis, tiltHint, power);
		if (isServe) {
			// 发球限制上旋上限以免第一跳后前冲飞出台，保留鲜明的 4 种发球旋转差异
			Vec3d topspinAxis = new Vec3d(0.0, 1.0, 0.0).crossProduct(basis.forward()).normalize();
			double curTop = spin.dotProduct(topspinAxis);
			if (curTop > 0.85) {
				spin = PingPongPhysics.clampSpin(spin.add(topspinAxis.multiply(-(curTop - 0.85))));
			}
			if (serveStyle == 0) {
				double bs = diff == MaidPingPongDifficulty.GODLIKE ? 2.45
						: (diff == MaidPingPongDifficulty.LUNATIC ? 1.45 : 1.05);
				double curBack = -curTop;
				spin = PingPongPhysics.clampSpin(spin.add(topspinAxis.multiply(-Math.max(0.0, bs - curBack))));
			} else if (serveStyle == 2) {
				double sideSpin = (sideTilt >= 0.0 ? 1.0 : -1.0) * (diff == MaidPingPongDifficulty.GODLIKE ? 2.65
						: (diff == MaidPingPongDifficulty.LUNATIC ? 1.65 : 1.15));
				spin = PingPongPhysics.clampSpin(spin.add(0.0, sideSpin, 0.0));
			} else if (serveStyle == 3) {
				double sideSpin = (sideTilt >= 0.0 ? 1.0 : -1.0) * (diff == MaidPingPongDifficulty.GODLIKE ? 2.05 : 1.05);
				spin = PingPongPhysics.clampSpin(spin.add(0.0, sideSpin, 0.0));
			}
		} else if (!maidSmash) {
			Vec3d topspinAxis = new Vec3d(0.0, 1.0, 0.0).crossProduct(basis.forward()).normalize();
			double curTop = spin.dotProduct(topspinAxis);
			if (stroke.isLoop()) {
				double wantTop = diff == MaidPingPongDifficulty.GODLIKE ? 5.2 : 3.6;
				if (curTop < wantTop) {
					spin = PingPongPhysics.clampSpin(spin.add(topspinAxis.multiply(wantTop - curTop)));
				}
			} else if (stroke.isChop()) {
				double wantBack = diff == MaidPingPongDifficulty.GODLIKE ? 2.8 : 2.1;
				if (curTop > -wantBack) {
					spin = PingPongPhysics.clampSpin(spin.add(topspinAxis.multiply(-wantBack - curTop)));
				}
			} else if (stroke.isPush()) {
				double wantBack = 1.3;
				if (curTop > -wantBack) {
					spin = PingPongPhysics.clampSpin(spin.add(topspinAxis.multiply(-wantBack - curTop)));
				}
			} else {
				// 攻球 DRIVE：轻量上旋保证高速平击落台
				double wantTop = diff == MaidPingPongDifficulty.GODLIKE ? 2.2 : 1.2;
				if (curTop < wantTop) {
					spin = PingPongPhysics.clampSpin(spin.add(topspinAxis.multiply(wantTop - curTop)));
				}
			}
			if (tp.maxSideTilt > 0.15) {
				double sideSpinBonus = sideTilt * (diff == MaidPingPongDifficulty.GODLIKE ? 1.95 : 1.15) * tp.maxSideTilt;
				spin = PingPongPhysics.clampSpin(spin.add(0.0, sideSpinBonus, 0.0));
			}
		}

		// finishBallHit 会沿实际 3D 速度方向前推 PADDLE_HIT_NUDGE 并抬高 PADDLE_HIT_LIFT
		Vec3d postNudgeOrigin = ballOrigin.add(forward.multiply(PingPongBallEntity.PADDLE_HIT_NUDGE))
				.add(0.0, PingPongBallEntity.PADDLE_HIT_LIFT, 0.0);
		double outsideTable = table.distanceOutside(maid.getPos());
		double farScale = outsideTable <= 1.5 ? 1.0 : (1.0 + MathHelper.clamp((outsideTable - 1.5) * (isGiantTable ? 0.075 : 0.135), 0.0, 0.75));
		double baseCap = (diff == MaidPingPongDifficulty.GODLIKE ? 0.98 : 0.64) * speedMult;
		double farMaxCap = outsideTable <= 1.5 ? baseCap : (baseCap + MathHelper.clamp((outsideTable - 1.5) * 0.145, 0.0, 0.65) * speedMult);

		boolean staminaActive = activeMatch != null && activeMatch.isStaminaEnabled()
				&& activeMatch.isParticipant(maid.getUuid());
		float curStamina = staminaActive ? ScoreboardMatchRegistry.getStamina(maid.getUuid())
				: com.whale.ballsports.core.match.MatchStamina.MAX_STAMINA;
		double rallyStamScale = staminaActive
				? com.whale.ballsports.core.match.MatchStamina.shotSpeedMultiplier(curStamina)
				: 1.0;
		double smashStamScale = staminaActive
				? Math.min(com.whale.ballsports.core.match.MatchStamina.shotSpeedMultiplier(curStamina),
				com.whale.ballsports.core.match.MatchStamina.smashPowerMultiplier(curStamina))
				: 1.0;

		Vec3d solvedVelocity = null;
		// 困难档必杀上限固定为 0.975（求解前先计入体力与尺度衰减，求解后绝不再二次乘倍率）
		double smashMult = isGiantTable ? 2.35 : 1.0;
		double smashCap = (diff == MaidPingPongDifficulty.HARD
				? tp.smashSpeedCap * smashMult
				: Math.max(tp.smashSpeedCap * smashMult, farMaxCap)) * smashStamScale;
		if (errorKind == ErrorKind.NET_FAULT) {
			solvedVelocity = solveNetFaultShot(ballOrigin, table, oppDir, oppRight, targetPoint, forward, spin);
		} else if (errorKind == ErrorKind.OUT_OF_BOUNDS) {
			solvedVelocity = solveOutOfBoundsShot(ballOrigin, table, oppDir, oppRight, targetPoint, forward, spin);
		} else if (isServe) {
			double baseServeSpeed = ((serveStyle == 0) ? 0.38
					: (serveStyle == 1 ? 0.44 : 0.41)) * (isGiantTable ? 3.10 : 1.0) * rallyStamScale;
			double serveNoise = (doublesMatch || isGiantTable || diff == MaidPingPongDifficulty.HARD
					|| diff == MaidPingPongDifficulty.LUNATIC || diff == MaidPingPongDifficulty.GODLIKE) ? 0.0 : tp.aimNoise;
			solvedVelocity = solveTwoBounceServe(ballOrigin, table, oppDir, oppRight,
					targetPoint, forward, spin, baseServeSpeed, serveNoise, maid, doublesMatch);
			if (solvedVelocity.dotProduct(oppDir) <= 0.08) {
				double uForward = Math.max(0.18, Math.abs(solvedVelocity.dotProduct(oppDir)));
				double wSide = solvedVelocity.dotProduct(oppRight);
				solvedVelocity = new Vec3d(
						oppDir.x * uForward + oppRight.x * wSide,
						Math.max(solvedVelocity.y, 0.14),
						oppDir.z * uForward + oppRight.z * wSide);
			}
		} else if (maidSmash) {
			// #2 女仆必杀技能：先固定强上旋参数与侧旋，再在对齐物理的 3D 求解器内按固定落点与平顺速度阶梯解出必定过网落台的精确初速
			Vec3d topspinAxis = new Vec3d(0.0, 1.0, 0.0).crossProduct(basis.forward()).normalize();
			double curTop = spin.dotProduct(topspinAxis);
			double minTop = diff == MaidPingPongDifficulty.GODLIKE ? PingPongPhysics.MAX_SPIN : 4.8;
			if (curTop < minTop) {
				spin = PingPongPhysics.clampSpin(spin.add(topspinAxis.multiply(minTop - curTop)));
			}
			double targetU = targetPoint.subtract(tableCenter).dotProduct(oppDir);
			double targetW = targetPoint.subtract(tableCenter).dotProduct(oppRight);
			double safeMaxU = table.halfAlong - (isGiantTable ? 1.15 : 0.32);
			double safeMaxW = table.halfAcross - (isGiantTable ? 0.90 : 0.24);
			targetU = MathHelper.clamp(targetU, isGiantTable ? 3.5 : 0.65, safeMaxU);
			targetW = MathHelper.clamp(targetW, -safeMaxW, safeMaxW);
			double smashMinFloor = Math.min(smashCap, (isGiantTable ? 1.15 : 0.36) * smashStamScale);
			solvedVelocity = PingPongBallEntity.solveGuaranteed3DSmashForTarget(
					ballOrigin, table, oppDir, oppRight, targetU, targetW, spin, smashCap, smashMinFloor);
			if (solvedVelocity == null) {
				double rescueMinSpd = (isGiantTable ? 0.92 : 0.32) * smashStamScale;
				solvedVelocity = solveBallisticShot(postNudgeOrigin, table, oppDir, oppRight,
						targetPoint, forward, spin, Math.min(smashCap, 0.85 * speedMult * smashStamScale),
						rescueMinSpd, Math.max(smashCap, farMaxCap), stroke, 0.0, maid);
			}
		} else {
			double minSpd = (diff == MaidPingPongDifficulty.GODLIKE ? 0.68 : 0.38)
					* (outsideTable > 1.5 ? Math.min(1.45, farScale) : 1.0) * speedMult * rallyStamScale;
			if (activeMatch != null && activeMatch.getRallyHits() <= 1 && uBall < (isGiantTable ? table.halfAlong * 0.55 : 1.45)) {
				minSpd = Math.min(minSpd, 0.44 * speedMult * rallyStamScale);
			}
			double maxSpd = (diff == MaidPingPongDifficulty.EASY ? 0.43
					: (diff == MaidPingPongDifficulty.NORMAL ? 0.50
					: (diff == MaidPingPongDifficulty.HARD ? 0.58
					: (diff == MaidPingPongDifficulty.LUNATIC ? 0.64 : 0.98)))) * farScale * speedMult * rallyStamScale;
			double rawSpeed = (0.39 + 0.10 * power) * tp.ballSpeedMultiplier * farScale * speedMult * rallyStamScale;
			if (stroke.isPush()) {
				rawSpeed *= (uBall < (isGiantTable ? table.halfAlong * 0.52 : 1.3) ? 0.78 : 0.88);
				minSpd = (uBall < (isGiantTable ? table.halfAlong * 0.52 : 1.3) ? 0.29 : 0.35) * speedMult * rallyStamScale;
			} else if (stroke.isChop()) {
				rawSpeed *= 0.86;
			} else if (stroke.isDrive()) {
				rawSpeed *= 1.05;
			}
			double desiredSpeed = MathHelper.clamp(rawSpeed, minSpd, Math.min(farMaxCap * rallyStamScale, maxSpd));
			solvedVelocity = solveBallisticShot(postNudgeOrigin, table, oppDir, oppRight,
					targetPoint, forward, spin, desiredSpeed, minSpd, farMaxCap * rallyStamScale,
					stroke, isGiantTable ? 0.0 : tp.aimNoise, maid);
		}

		snapFacingToward(maid, targetPoint);
		// 修复 Bug 1：必杀球统一播主动进攻/拉冲动作，严禁把必杀伪装成 CHOP 导致女仆看上去永远在削球
		StrokeType animStroke = maidSmash
				? (stroke.isLoop()
				? (hand == PlayerHand.BACKHAND ? StrokeType.LOOP_BACKHAND : StrokeType.LOOP_FOREHAND)
				: (hand == PlayerHand.BACKHAND ? StrokeType.DRIVE_BACKHAND : StrokeType.DRIVE_FOREHAND))
				: stroke;
		com.whale.ballsports.core.net.ModNetworking.broadcastEntityAnim(
				world, maid, com.whale.ballsports.core.client.EntityAnimCache.SPORT_PINGPONG,
				hand, animStroke, (float) power, maidSmash ? 11 : 10, 0);
		boolean hitOk = maidSmash
				? ball.hitBySolvedSmash(maid, solvedVelocity, spin, forward, 1.0)
				: ball.hitWithSolvedMotion(maid, solvedVelocity, spin, forward, power);
		if (hitOk) {
			this.hitCooldownTicks = diff == MaidPingPongDifficulty.GODLIKE ? 4 : 6;
			if (maidSmash) {
				this.smashMeter = 0.0F;
				world.spawnParticles(net.minecraft.particle.ParticleTypes.FLAME,
						ball.getX(), ball.getY() + PingPongPhysics.BALL_RADIUS, ball.getZ(),
						10, 0.12, 0.12, 0.12, 0.04);
				world.playSound(null, maid.getX(), maid.getY(), maid.getZ(),
						SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.PLAYERS, 0.55F, 1.65F);
				world.playSound(null, ball.getX(), ball.getY(), ball.getZ(),
						SoundEvents.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 0.9F, 1.45F);
			} else if (!isServe) {
				// 加入大幅每拍随机充能系数，避免女仆对打时同回合整齐满能并同时释放必杀；逆天难度充能显著加速
				float baseGain = diff == MaidPingPongDifficulty.GODLIKE
						? (0.58F + 0.34F * (float) power)
						: (0.12F + 0.28F * (float) power);
				if (isGiantTable) {
					baseGain *= 2.4F;
				}
				float jitter = diff == MaidPingPongDifficulty.GODLIKE
						? (0.65F + 0.80F * maid.getRandom().nextFloat())
						: (0.45F + 1.15F * maid.getRandom().nextFloat());
				this.smashMeter = Math.min(1.0F, this.smashMeter + baseGain * jitter);
			} else {
				float serveSeed = diff == MaidPingPongDifficulty.GODLIKE
						? (0.35F + 0.35F * maid.getRandom().nextFloat())
						: (0.18F * maid.getRandom().nextFloat());
				this.smashMeter = Math.min(1.0F, this.smashMeter + serveSeed);
			}
			if (!isServe && teammate != null) {
				// 双打让位：击球后立刻选择远离队友与中心航道的外侧退防点让位
				double mateRight = teammate.getPos().subtract(tableCenter).dotProduct(oppRight);
				double yieldDir = mateRight >= 0.0 ? -1.0 : 1.0;
				double groundY = tableCenter.y - table.topY;
				this.yieldSpot = groundPoint(tableCenter
						.add(maidAxis.multiply((table.halfAlong + 0.85) + 1.05))
						.add(oppRight.multiply(yieldDir * (table.halfAcross + 0.12))), groundY);
				this.yieldCooldownTicks = 45;
			}
		}
	}

	/**
	 * 女仆必杀出球的**速度上限**（格/tick）。
	 *
	 * <p>【为什么困难档要单独降】用户要求「困难模式女仆的必杀模式球速降低一些」。
	 * 必杀求解器的候选速度档是 {@code {1.52, 1.40, 1.28, ...}}，在这个上限之内从上往下试，
	 * 所以上限就是实际球速的天花板：原来困难档为 1.30，现降到 75% 即 0.975，
	 * 与「疯狂 1.55 / 逆天 1.85」形成更明显的节奏区分。</p>
	 *
	 * <p>注意这个值同时作为求解器的速度地板传入（见 {@code hitBySmash} 的 minSmashSpeed），
	 * 否则求解器内部会把它抬回玩家必杀的地板 1.55，改了毫无反应。</p>
	 */
	private static double smashSpeedCap(MaidPingPongDifficulty diff) {
		return PingPongMaidProfile.of(diff).smashSpeedCap;
	}

	private int chooseServeStyle(EntityMaid maid, MaidPingPongDifficulty diff) {
		if (diff == MaidPingPongDifficulty.EASY) {
			return this.serveVariantCounter % 2;
		}
		if (diff == MaidPingPongDifficulty.GODLIKE) {
			// 逆天难度发球多样化：4 种发球旋转与线路加权随机切换，避免同套路机械循环
			double[] weights = {1.0, 1.0, 1.0, 1.0};
			if (this.lastGodlikeServeStyle >= 0 && this.lastGodlikeServeStyle < 4) {
				weights[this.lastGodlikeServeStyle] *= 0.20;
			}
			double sum = weights[0] + weights[1] + weights[2] + weights[3];
			double r = maid.getRandom().nextDouble() * sum;
			double acc = 0.0;
			for (int i = 0; i < 4; i++) {
				acc += weights[i];
				if (r <= acc) {
					this.lastGodlikeServeStyle = i;
					return i;
				}
			}
			this.lastGodlikeServeStyle = 0;
			return 0;
		}
		// #4 确定性 4 种发球方式轮换：0=近网短下旋, 1=急长底线奔球, 2=大角度外拐侧旋, 3=逆向追身突袭球
		return this.serveVariantCounter % 4;
	}

	private Vec3d chooseOpponentTarget(ServerWorld world, ScoreboardBlockEntity activeMatch,
									   EntityMaid maid, TableGeometry.TableSpec table, LivingEntity opponent, MaidPingPongDifficulty diff,
									   StrokeType stroke, Vec3d oppDir, Vec3d oppRight,
									   boolean isServe, int serveStyle, boolean doublesMatch, boolean allowSmash) {
		Vec3d tableCenter = table.center;
		if (table.isGiant) {
			double minU = isServe ? 4.50 : 4.00;
			double maxU = table.halfAlong - 1.15;
			double maxW = table.halfAcross - 0.95;
			double u;
			double w;
			if (isServe) {
				u = serveStyle == 0
						? MathHelper.lerp(maid.getRandom().nextDouble(), 4.50, 7.50)
						: MathHelper.lerp(maid.getRandom().nextDouble(), 8.50, maxU);
				w = (maid.getRandom().nextDouble() * 2.0 - 1.0) * (maxW * 0.85);
				if (doublesMatch) {
					w = -MathHelper.clamp(Math.abs(w) < maxW * 0.25 ? maxW * 0.48 : Math.abs(w), maxW * 0.22, maxW);
				}
			} else {
				// 大乱斗节奏多样化：60% 大角度猛攻斜线/两角，32% 底线深区追身，8% 适度调动中前场（触发帅气跃台救球而不致频繁死短球）
				double roll = maid.getRandom().nextDouble();
				if (roll < 0.60) {
					u = MathHelper.lerp(maid.getRandom().nextDouble(), table.halfAlong * 0.60, maxU);
					double sign = maid.getRandom().nextBoolean() ? 1.0 : -1.0;
					w = sign * MathHelper.lerp(maid.getRandom().nextDouble(), maxW * 0.55, maxW);
				} else if (roll < 0.92) {
					u = MathHelper.lerp(maid.getRandom().nextDouble(), table.halfAlong * 0.70, maxU);
					w = (maid.getRandom().nextDouble() * 2.0 - 1.0) * (maxW * 0.65);
				} else {
					u = MathHelper.lerp(maid.getRandom().nextDouble(), 5.50, Math.max(6.80, table.halfAlong * 0.56));
					w = (maid.getRandom().nextDouble() * 2.0 - 1.0) * (maxW * 0.80);
				}
			}
			u = MathHelper.clamp(u, minU, maxU);
			w = MathHelper.clamp(w, -maxW, maxW);
			return tableCenter.add(oppDir.multiply(u)).add(oppRight.multiply(w));
		}

		double minU = 0.50;
		double maxU = table.halfAlong - 0.34;
		double maxW = table.halfAcross - 0.30;

		double u;
		double w;
		if (isServe) {
			switch (serveStyle) {
				case 0: // 近网短发球
					u = MathHelper.lerp(maid.getRandom().nextDouble(), 0.52, 0.92);
					w = (maid.getRandom().nextDouble() * 2.0 - 1.0) * 0.65;
					break;
				case 2: // 大角度侧旋调动边角
					u = MathHelper.lerp(maid.getRandom().nextDouble(), 0.85, 1.55);
					w = (maid.getRandom().nextBoolean() ? 1.0 : -1.0) * MathHelper.lerp(maid.getRandom().nextDouble(), 0.72, maxW);
					break;
				case 3: // 追身发球
					u = MathHelper.lerp(maid.getRandom().nextDouble(), 1.25, 1.85);
					w = opponent != null
							? MathHelper.clamp(opponent.getPos().subtract(tableCenter).dotProduct(oppRight)
							+ (maid.getRandom().nextDouble() * 2.0 - 1.0) * 0.18, -maxW, maxW)
							: 0.0;
					break;
				case 1:
				default: // 急长底线或常规中台落点
					u = diff == MaidPingPongDifficulty.EASY
							? MathHelper.lerp(maid.getRandom().nextDouble(), 0.95, 1.55)
							: MathHelper.lerp(maid.getRandom().nextDouble(), 1.50, 2.05);
					w = (maid.getRandom().nextDouble() * 2.0 - 1.0) * (diff == MaidPingPongDifficulty.EASY ? 0.32 : 0.75);
					break;
			}
			if (doublesMatch) {
				// 国际乒联双打发球：必须斜线落入对方右半区（发球方视角左侧，即 oppRight <= 0）
				w = -MathHelper.clamp(Math.abs(w) < 0.30 ? 0.68 : Math.abs(w), 0.30, maxW);
			}
		} else if (diff == MaidPingPongDifficulty.EASY) {
			u = MathHelper.lerp(maid.getRandom().nextDouble(), 1.00, 1.70);
			w = (maid.getRandom().nextDouble() * 2.0 - 1.0) * 0.38;
		} else if (diff == MaidPingPongDifficulty.NORMAL) {
			u = stroke.isPush()
					? MathHelper.lerp(maid.getRandom().nextDouble(), 0.75, 1.40)
					: MathHelper.lerp(maid.getRandom().nextDouble(), 1.00, 1.90);
			w = (maid.getRandom().nextDouble() * 2.0 - 1.0) * 0.72;
		} else if (diff == MaidPingPongDifficulty.GODLIKE) {
			List<OppSnapshot> opps = MaidTacticsSupport.scanOpponents(
					world, tableCenter, oppDir, oppRight, this.maidSideSign, activeMatch, opponent, this.oppPrevPos);
			double[] uw = PingPongGodlikeTactics.choosePingPongAttack(
					table, opps, stroke.isPush(), allowSmash, this.lastGodlikeTargetU, this.lastGodlikeTargetW,
					this.godlikeMemory, maid.getRandom());
			u = uw[0];
			w = uw[1];
			this.lastGodlikeTargetU = u;
			this.lastGodlikeTargetW = w;
			double shadeFactor = Math.abs(w) < 0.25 ? 0.0 : (0.55 + maid.getRandom().nextDouble() * 0.50);
			this.lastHitRecoveryShade = (w >= 0.0 ? 1.0 : -1.0) * 0.34 * shadeFactor;
		} else {
			u = stroke.isPush()
					? MathHelper.lerp(maid.getRandom().nextDouble(), minU, 1.05)
					: MathHelper.lerp(maid.getRandom().nextDouble(), 1.25, maxU);
			double cornerMag = diff == MaidPingPongDifficulty.LUNATIC
					? MathHelper.lerp(maid.getRandom().nextDouble(), 0.65, maxW)
					: MathHelper.lerp(maid.getRandom().nextDouble(), 0.45, maxW - 0.14);
			if (opponent != null) {
				double oppRightCoord = opponent.getPos().subtract(tableCenter).dotProduct(oppRight);
				double dir = oppRightCoord >= 0.0 ? -1.0 : 1.0;
				if (maid.getRandom().nextDouble() < 0.25) {
					dir = -dir;
				}
				w = dir * cornerMag;
			} else {
				w = (maid.getRandom().nextBoolean() ? 1.0 : -1.0) * cornerMag;
			}
		}

		u = MathHelper.clamp(u, minU, maxU);
		w = MathHelper.clamp(w, -maxW, maxW);
		return tableCenter.add(oppDir.multiply(u)).add(oppRight.multiply(w));
	}

	private static final double[] SERVE_SPEED_SCALES = {1.00, 0.94, 1.06, 0.88, 1.12, 0.82};

	private Vec3d solveTwoBounceServe(Vec3d preNudgeOrigin, TableGeometry.TableSpec table, Vec3d oppDir, Vec3d oppRight,
										Vec3d targetPoint, Vec3d forward, Vec3d spin,
										double desiredSpeed, double aimNoise, EntityMaid maid, boolean doublesMatch) {
		double randJitter = maid != null ? (maid.getRandom().nextDouble() * 2.0 - 1.0) : 0.0;
		return solveTwoBounceServePure(preNudgeOrigin, table, oppDir, oppRight,
				targetPoint, forward, spin, desiredSpeed, aimNoise, randJitter, doublesMatch);
	}

	/** 纯物理双打/单打两跳发球初速求解器（同步供离线物理仿真复验）。 */
	public static Vec3d solveTwoBounceServePure(Vec3d preNudgeOrigin, TableGeometry.TableSpec table, Vec3d oppDir, Vec3d oppRight,
												  Vec3d targetPoint, Vec3d forward, Vec3d spin,
												  double desiredSpeed, double aimNoise, double randJitter, boolean doublesMatch) {
		Vec3d tableCenter = table.center;
		double tableTopY = tableCenter.y;
		double netTopY = tableTopY + table.netHeight;
		double targetU = targetPoint.subtract(tableCenter).dotProduct(oppDir);
		double targetW = targetPoint.subtract(tableCenter).dotProduct(oppRight);
		double safeHalfU = table.halfAlong - (table.isGiant ? 0.90 : 0.36);
		double safeHalfW = table.halfAcross - (table.isGiant ? 0.85 : 0.28);
		double serveMult = table.isGiant ? 3.10 : 1.0;

		Vec3d bestVel = null;
		double bestScore = Double.MAX_VALUE;

		for (double scale : SERVE_SPEED_SCALES) {
			double speed = MathHelper.clamp(desiredSpeed * scale, 0.34 * serveMult, 0.48 * serveMult);
			for (double deg = -34.0; deg <= -2.0; deg += 0.5) {
				double rad = Math.toRadians(deg);
				Vec3d initDir = new Vec3d(
						forward.x * Math.cos(rad),
						Math.sin(rad),
						forward.z * Math.cos(rad));
				Vec3d initVel = initDir.multiply(speed);
				Vec3d realOrigin = preNudgeOrigin.add(initDir.multiply(PingPongBallEntity.PADDLE_HIT_NUDGE))
						.add(0.0, PingPongBallEntity.PADDLE_HIT_LIFT, 0.0);
				Vec3d land = simulateServeTwoBounces(realOrigin, initVel, spin, table, oppDir, oppRight,
						tableTopY, netTopY, safeHalfU, safeHalfW, doublesMatch);
				if (land == null) {
					continue;
				}
				double bounce1U = land.z;
				double land2U = land.x;
				double land2W = land.y;
				double du = land2U - targetU;
				double dw = land2W - targetW;
				double b1Pref = (bounce1U + (table.isGiant ? table.halfAlong * 0.54 : 1.35)) * 0.20;
				double score = du * du + dw * dw + b1Pref * b1Pref;
				if (score < bestScore) {
					bestScore = score;
					bestVel = initVel;
				}
			}
			if (bestVel != null && bestScore < (table.isGiant ? 0.50 : 0.04)) {
				break;
			}
		}

		if (bestVel != null) {
			if (aimNoise > 0.01) {
				double jitterDeg = randJitter * (aimNoise * 2.5);
				double rad = Math.toRadians(jitterDeg);
				double nx = bestVel.x * Math.cos(rad) - bestVel.z * Math.sin(rad);
				double nz = bestVel.x * Math.sin(rad) + bestVel.z * Math.cos(rad);
				return new Vec3d(nx, bestVel.y, nz);
			}
			return bestVel;
		}
		// 扩展兜底搜解：扩大仰角(-40°~+6°)与发球速度范围，避免落入未验算的固定盲发导致擦网下网
		for (double spd = 0.26 * serveMult; spd <= 0.56 * serveMult; spd += 0.03 * serveMult) {
			for (double deg = -40.0; deg <= 6.0; deg += 1.0) {
				double rad = Math.toRadians(deg);
				Vec3d initDir = new Vec3d(forward.x * Math.cos(rad), Math.sin(rad), forward.z * Math.cos(rad));
				Vec3d initVel = initDir.multiply(spd);
				Vec3d realOrigin = preNudgeOrigin.add(initDir.multiply(PingPongBallEntity.PADDLE_HIT_NUDGE))
						.add(0.0, PingPongBallEntity.PADDLE_HIT_LIFT, 0.0);
				Vec3d land = simulateServeTwoBounces(realOrigin, initVel, spin, table, oppDir, oppRight,
						tableTopY, netTopY, safeHalfU, safeHalfW, doublesMatch);
				if (land != null) {
					return initVel;
				}
			}
		}
		if (doublesMatch) {
			// 双打兜底（支持标准 3x5 与巨型 19x31）：按球台比例扫保守斜线目标点与缩放后速度，杜绝 Giant 错夹死无解
			double altMinU = table.isGiant ? 4.50 : 0.75;
			double altMaxU = table.isGiant ? Math.max(8.50, table.halfAlong * 0.72) : 1.65;
			double clampedAltU = MathHelper.clamp(targetU, altMinU, altMaxU);
			for (double fracW : new double[]{-0.45, -0.30, -0.18, -0.62}) {
				Vec3d altTarget = tableCenter.add(oppDir.multiply(clampedAltU))
						.add(oppRight.multiply(fracW * table.halfAcross));
				Vec3d altFlat = new Vec3d(altTarget.x - preNudgeOrigin.x, 0.0, altTarget.z - preNudgeOrigin.z);
				if (altFlat.lengthSquared() < 1.0e-6) {
					continue;
				}
				Vec3d altFwd = altFlat.normalize();
				for (double speed : SERVE_SPEED_SCALES) {
					double spd = MathHelper.clamp(0.41 * serveMult * speed, 0.28 * serveMult, 0.56 * serveMult);
					for (double deg = -38.0; deg <= 4.0; deg += 0.5) {
						double rad = Math.toRadians(deg);
						Vec3d initDir = new Vec3d(altFwd.x * Math.cos(rad), Math.sin(rad), altFwd.z * Math.cos(rad));
						Vec3d initVel = initDir.multiply(spd);
						Vec3d realOrigin = preNudgeOrigin.add(initDir.multiply(PingPongBallEntity.PADDLE_HIT_NUDGE))
								.add(0.0, PingPongBallEntity.PADDLE_HIT_LIFT, 0.0);
						Vec3d land = simulateServeTwoBounces(realOrigin, initVel, spin, table, oppDir, oppRight,
								tableTopY, netTopY, safeHalfU, safeHalfW, true);
						if (land != null) {
							return initVel;
						}
					}
				}
			}
		}

		double fallbackSpeed = 0.41 * serveMult;
		double fallbackRad = Math.toRadians(-18.0);
		return new Vec3d(
				forward.x * Math.cos(fallbackRad) * fallbackSpeed,
				Math.sin(fallbackRad) * fallbackSpeed,
				forward.z * Math.cos(fallbackRad) * fallbackSpeed);
	}

	public static Vec3d simulateServeTwoBounces(Vec3d startOrigin, Vec3d startVel, Vec3d startSpin,
												TableGeometry.TableSpec table, Vec3d oppDir, Vec3d oppRight,
												double tableTopY, double netTopY,
												double safeHalfU, double safeHalfW, boolean doublesMatch) {
		Vec3d tableCenter = table.center;
		PingPongPhysics.PhysicsScale scale = table.physicsScale();
		Vec3d p = startOrigin;
		Vec3d v = startVel;
		Vec3d s = startSpin;
		Vec3d up = new Vec3d(0.0, 1.0, 0.0);
		boolean bouncedOwn = false;
		double bounce1U = Double.NaN;
		boolean crossedNet = false;
		int maxTicks = table.isGiant ? 220 : 160;
		double ownMaxU = table.isGiant ? -1.80 : -0.35;
		double oppMinU = table.isGiant ? 3.00 : 0.30;
		double netClear = table.isGiant ? 0.16 : 0.075;

		for (int t = 0; t < maxTicks; t++) {
			Vec3d prev = p;
			Vec3d acc = new Vec3d(0.0, -scale.gravity(), 0.0)
					.add(PingPongPhysics.magnusAcceleration(v, s, scale));
			v = PingPongPhysics.applyAirDrag(v.add(acc), scale);
			s = PingPongPhysics.decaySpin(s, scale);
			p = p.add(v);

			double prevU = prev.subtract(tableCenter).dotProduct(oppDir);
			double curU = p.subtract(tableCenter).dotProduct(oppDir);

			if (bouncedOwn && !crossedNet && curU >= -0.22) {
				double denom = curU - prevU;
				double frac = Math.abs(denom) > 1.0e-6 ? MathHelper.clamp(-prevU / denom, 0.0, 1.0) : 1.0;
				double yAtNet = MathHelper.lerp(frac, prev.y, p.y);
				if (yAtNet <= netTopY + netClear) {
					return null;
				}
				if (curU >= 0.22) {
					crossedNet = true;
				}
			}

			if (p.y <= tableTopY && v.y < 0.0) {
				double denomY = prev.y - p.y;
				double frac = Math.abs(denomY) > 1.0e-6 ? MathHelper.clamp((prev.y - tableTopY) / denomY, 0.0, 1.0) : 1.0;
				Vec3d hitPos = prev.lerp(p, frac);
				double hitU = hitPos.subtract(tableCenter).dotProduct(oppDir);
				double hitW = hitPos.subtract(tableCenter).dotProduct(oppRight);
				if (!bouncedOwn) {
					if (hitU < -safeHalfU || hitU > ownMaxU || Math.abs(hitW) > safeHalfW) {
						return null;
					}
					if (doublesMatch && hitW < -0.05) {
						return null;
					}
					bouncedOwn = true;
					bounce1U = hitU;
					PingPongPhysics.BounceResult bounce = PingPongPhysics.bounce(v, s, up, PingPongPhysics.Surface.TABLE, scale);
					v = bounce.velocity();
					s = bounce.spin();
					p = new Vec3d(hitPos.x, tableTopY + 0.002, hitPos.z);
					continue;
				} else {
					if (!crossedNet || hitU < oppMinU || hitU > safeHalfU || Math.abs(hitW) > safeHalfW) {
						return null;
					}
					if (doublesMatch && hitW > 0.05) {
						return null;
					}
					return new Vec3d(hitU, hitW, bounce1U);
				}
			}

			if (p.y < tableTopY - (table.isGiant ? 3.5 : 1.5) || curU > table.halfAlong + (table.isGiant ? 4.5 : 1.0)) {
				return null;
			}
		}
		return null;
	}

	/**
	 * 速度候选倍率。**末尾这串慢速档是「近台球打出台」的根治关键**：
	 * 原来只到 0.58×，而夹紧下限又写死 {@code min(minSpeedFloor, 0.30)}——
	 * 于是近网短球（球离网 < 1 格）只能找到「最慢 0.29~0.50 格/tick」的解，
	 * 这个速度从台内打出去必定飞过对方端线，求解器直接无解 → 掉进兜底盲打 → 出台。
	 * 现在补到 0.14×，让「轻搓一板」这种物理上唯一可行的解有机会被搜到。
	 */
	private static final double[] SPEED_FALLBACK_SCALES = {1.00, 1.12, 1.24, 1.38, 0.92, 0.84, 0.76, 0.68, 0.58,
			0.48, 0.40, 0.33, 0.27, 0.22, 0.17, 0.14};

	/** 普通回合求解允许的最低出球速度（格/tick）。低于它球几乎走不动，但近台短球必须用得上。 */
	private static final double SEARCH_MIN_SPEED = 0.13;

	/** 近网短球的仰角搜索上限：低球贴着网过去需要 45°~70°，46° 刚好不够。 */
	private static final double SEARCH_MAX_DEG_CLOSE = 72.0;

	/** 常规仰角搜索上限（非近网）。 */
	private static final double SEARCH_MAX_DEG = 46.0;

	/** 球在女仆半台、离网小于这个距离就算「近台球」，走加强搜索。 */
	private static final double CLOSE_BALL_U = 1.35;

	private Vec3d solveBallisticShot(Vec3d ballPos, TableGeometry.TableSpec table, Vec3d oppDir, Vec3d oppRight,
									 Vec3d targetPoint, Vec3d forward, Vec3d spin,
									 double desiredSpeed, double minSpeedFloor, double maxSpeedCap,
									 StrokeType stroke, double aimNoise, EntityMaid maid) {
		double randJitter = maid != null ? (maid.getRandom().nextDouble() * 2.0 - 1.0) : 0.0;
		return solveBallisticShotPure(ballPos, table, oppDir, oppRight, targetPoint, forward, spin,
				desiredSpeed, minSpeedFloor, maxSpeedCap, stroke, aimNoise, randJitter);
	}

	/** 纯物理回合击球初速求解器（同步供离线端到端仿真调用）。 */
	public static Vec3d solveBallisticShotPure(Vec3d ballPos, TableGeometry.TableSpec table, Vec3d oppDir, Vec3d oppRight,
											   Vec3d targetPoint, Vec3d forward, Vec3d spin,
											   double desiredSpeed, double minSpeedFloor, double maxSpeedCap,
											   StrokeType stroke, double aimNoise, double randJitter) {
		Vec3d tableCenter = table.center;
		double speedMult = table.ballSpeedMultiplier();
		double tableTopY = tableCenter.y;
		double netTopY = tableTopY + table.netHeight;
		double targetU = targetPoint.subtract(tableCenter).dotProduct(oppDir);
		double targetW = targetPoint.subtract(tableCenter).dotProduct(oppRight);
		double safeHalfU = table.halfAlong - (table.isGiant ? 0.70 : 0.14);
		double safeHalfW = table.halfAcross - (table.isGiant ? 0.70 : 0.14);
		double minValidLandU = table.isGiant ? Math.max(3.80, table.halfAlong * 0.25) : 0.20;

		Vec3d bestVel = null;
		double bestErr = Double.MAX_VALUE;
		boolean smashMode = (minSpeedFloor / speedMult) > 0.75;
		double startDeg = smashMode ? -18.0 : (table.isGiant ? (stroke.isLoop() ? -2.0 : 1.5) : (stroke.isLoop() ? 1.0 : 4.5));
		// 球在女仆这侧离网多近（负数是女仆半台侧；取绝对值即离网距离）
		double ballToNet = -ballPos.subtract(tableCenter).dotProduct(oppDir);
		boolean closeToNet = ballToNet < (table.isGiant ? table.halfAlong * 0.54 : CLOSE_BALL_U);
		double searchFloor = smashMode ? Math.min(minSpeedFloor, 0.30 * speedMult) : (SEARCH_MIN_SPEED * speedMult);
		double searchMaxDeg = smashMode ? SEARCH_MAX_DEG : (closeToNet ? SEARCH_MAX_DEG_CLOSE : SEARCH_MAX_DEG);

		double minNetClear = smashMode ? (table.isGiant ? 0.15 : 0.075) : (table.isGiant ? 0.21 : 0.105);
		for (int pass = 0; pass < 2; pass++) {
			double reqNetClear = pass == 0 ? minNetClear : (table.isGiant ? 0.14 : 0.075);
			for (double scale : SPEED_FALLBACK_SCALES) {
				double speed = MathHelper.clamp(desiredSpeed * scale, searchFloor, maxSpeedCap);
				for (double deg = startDeg; deg <= searchMaxDeg; deg += 0.5) {
					double rad = Math.toRadians(deg);
					Vec3d initVel = new Vec3d(
							forward.x * Math.cos(rad) * speed,
							Math.sin(rad) * speed,
							forward.z * Math.cos(rad) * speed);
					Vec3d land = simulate3DLanding(ballPos, initVel, spin, table, oppDir, oppRight, tableTopY, netTopY, reqNetClear);
					if (land == null) {
						continue;
					}
					double landU = land.x;
					double landW = land.y;
					if (landU >= minValidLandU && landU <= safeHalfU && Math.abs(landW) <= safeHalfW) {
						double du = landU - targetU;
						double dw = landW - targetW;
						double err = du * du + dw * dw;
						if (err < bestErr) {
							bestErr = err;
							bestVel = initVel;
						}
					}
				}
				if (bestVel != null && scale == 1.00) {
					break;
				}
			}
			if (bestVel != null || minNetClear <= (table.isGiant ? 0.10 : 0.05)) {
				break;
			}
		}

		if (bestVel != null) {
			if (aimNoise > 0.01) {
				double jitterDeg = randJitter * (aimNoise * 4.5);
				double rad = Math.toRadians(jitterDeg);
				double nx = bestVel.x * Math.cos(rad) - bestVel.z * Math.sin(rad);
				double nz = bestVel.x * Math.sin(rad) + bestVel.z * Math.cos(rad);
				return new Vec3d(nx, bestVel.y, nz);
			}
			return bestVel;
		}
		if (smashMode) {
			double rescueHi = (table.isGiant ? 0.72 : 0.56) * speedMult;
			double rescueLo = 0.34 * speedMult;
			double rescueStep = 0.06 * speedMult;
			for (double rescueSpd = rescueHi; rescueSpd >= rescueLo; rescueSpd -= rescueStep) {
				for (double deg = -28.0; deg <= 48.0; deg += 1.0) {
					double rad = Math.toRadians(deg);
					Vec3d initVel = new Vec3d(forward.x * Math.cos(rad) * rescueSpd, Math.sin(rad) * rescueSpd, forward.z * Math.cos(rad) * rescueSpd);
					Vec3d land = simulate3DLanding(ballPos, initVel, spin, table, oppDir, oppRight, tableTopY, netTopY, 0.05);
					if (land != null && land.x >= minValidLandU && land.x <= safeHalfU && Math.abs(land.y) <= safeHalfW) {
						return initVel;
					}
				}
			}
		}

		Vec3d safeDir = targetPoint.subtract(ballPos);
		Vec3d safeHoriz = new Vec3d(safeDir.x, 0.0, safeDir.z);
		if (safeHoriz.lengthSquared() < 1.0e-6) {
			safeHoriz = oppDir;
		} else {
			safeHoriz = safeHoriz.normalize();
		}
		Vec3d guaranteed = solveGuaranteedRallyShot(ballPos, table, oppDir, oppRight, targetU, targetW,
				forward, spin, tableTopY, netTopY, MathHelper.clamp(targetU, minValidLandU, safeHalfU), safeHalfU, safeHalfW,
				minValidLandU, startDeg, Math.max(searchMaxDeg, 72.0), maxSpeedCap);
		if (guaranteed != null) {
			return guaranteed;
		}
		// 二次保底：以台内安全中心区为基线方向带侧旋偏角补偿再解一次，彻底杜绝因大侧旋出界跌入 0.22 盲打自杀
		Vec3d centerSafeTarget = tableCenter.add(oppDir.multiply(MathHelper.clamp(targetU, minValidLandU, safeHalfU)))
				.add(oppRight.multiply(MathHelper.clamp(targetW * 0.25, -safeHalfW * 0.4, safeHalfW * 0.4)));
		Vec3d centerDelta = new Vec3d(centerSafeTarget.x - ballPos.x, 0.0, centerSafeTarget.z - ballPos.z);
		Vec3d centerFwd = centerDelta.lengthSquared() > 1.0e-6 ? centerDelta.normalize() : safeHoriz;
		guaranteed = solveGuaranteedRallyShot(ballPos, table, oppDir, oppRight, targetU, 0.0,
				centerFwd, spin, tableTopY, netTopY, MathHelper.clamp(targetU, minValidLandU, safeHalfU), safeHalfU, safeHalfW,
				minValidLandU, -8.0, 72.0, Math.max(maxSpeedCap, 1.15 * speedMult));
		if (guaranteed != null) {
			return guaranteed;
		}

		double fallbackSpeed = 0.44 * speedMult;
		double fallbackRad = Math.toRadians(24.0);
		return new Vec3d(
				centerFwd.x * Math.cos(fallbackRad) * fallbackSpeed,
				Math.sin(fallbackRad) * fallbackSpeed,
				centerFwd.z * Math.cos(fallbackRad) * fallbackSpeed);
	}

	private static final double[] RALLY_YAW_OFFSETS_DEG = {0.0, -5.0, 5.0, -10.0, 10.0, -16.0, 16.0, -24.0, 24.0};

	private static Vec3d solveGuaranteedRallyShot(Vec3d ballPos, TableGeometry.TableSpec table, Vec3d oppDir, Vec3d oppRight,
												  double targetU, double targetW, Vec3d forward, Vec3d spin,
												  double tableTopY, double netTopY, double aimU,
												  double safeHalfU, double safeHalfW, double minValidLandU,
												  double startDeg, double maxDeg, double maxSpeedCap) {
		Vec3d bestVel = null;
		double bestErr = Double.MAX_VALUE;
		double speedMult = table.ballSpeedMultiplier();
		double speedStart = SEARCH_MIN_SPEED * speedMult;
		double speedEnd = Math.max(1.08 * speedMult, maxSpeedCap);
		double speedStep = 0.03 * speedMult;
		for (int yi = 0; yi < RALLY_YAW_OFFSETS_DEG.length; yi++) {
			double yawRad = Math.toRadians(RALLY_YAW_OFFSETS_DEG[yi]);
			double cosY = Math.cos(yawRad);
			double sinY = Math.sin(yawRad);
			Vec3d dirHoriz = new Vec3d(
					forward.x * cosY - forward.z * sinY,
					0.0,
					forward.x * sinY + forward.z * cosY);
			for (double speed = speedStart; speed <= speedEnd; speed += speedStep) {
				for (double deg = startDeg; deg <= maxDeg; deg += 1.5) {
					double rad = Math.toRadians(deg);
					Vec3d initVel = new Vec3d(
							dirHoriz.x * Math.cos(rad) * speed,
							Math.sin(rad) * speed,
							dirHoriz.z * Math.cos(rad) * speed);
					Vec3d land = simulate3DLanding(ballPos, initVel, spin, table, oppDir, oppRight,
							tableTopY, netTopY, table.isGiant ? 0.15 : 0.085);
					if (land == null) {
						continue;
					}
					if (land.x < minValidLandU || land.x > safeHalfU || Math.abs(land.y) > safeHalfW) {
						continue;
					}
					double du = land.x - aimU;
					double dw = land.y - targetW * 0.5;
					double err = du * du + dw * dw;
					if (err < bestErr) {
						bestErr = err;
						bestVel = initVel;
					}
					if (yi == 0 && Math.abs(du) <= (table.isGiant ? 1.25 : 0.30)) {
						return initVel;
					}
				}
				if (bestVel != null) {
					return bestVel;
				}
			}
		}
		return bestVel;
	}

	private static Vec3d simulate3DLanding(Vec3d startPos, Vec3d startVel, Vec3d startSpin,
										   TableGeometry.TableSpec table, Vec3d oppDir, Vec3d oppRight,
										   double tableTopY, double netTopY, double minNetClearance) {
		Vec3d tableCenter = table.center;
		PingPongPhysics.PhysicsScale scale = table.physicsScale();
		Vec3d p = startPos;
		Vec3d v = startVel;
		Vec3d s = startSpin;
		double maxApexY = Math.max(startPos.y + (table.isGiant ? 2.8 : 0.65), tableTopY + (table.isGiant ? 6.8 : 1.95));
		double netSweepHalfU = table.isGiant ? 0.38 : 0.16;
		boolean crossedNet = p.subtract(tableCenter).dotProduct(oppDir) > netSweepHalfU + 0.02;
		int maxTicks = table.isGiant ? 220 : 160;
		for (int t = 0; t < maxTicks; t++) {
			Vec3d prev = p;
			s = PingPongPhysics.decaySpin(s, scale);
			Vec3d acc = new Vec3d(0.0, -scale.gravity(), 0.0)
					.add(PingPongPhysics.magnusAcceleration(v, s, scale));
			v = PingPongPhysics.applyAirDrag(v.add(acc), scale);
			p = p.add(v);
			if (p.y > maxApexY) {
				return null;
			}

			double prevU = prev.subtract(tableCenter).dotProduct(oppDir);
			double curU = p.subtract(tableCenter).dotProduct(oppDir);
			double curW = p.subtract(tableCenter).dotProduct(oppRight);
			double ownClear = table.isGiant ? 0.12 : 0.03;
			if (curU < -netSweepHalfU
					&& curU >= -(table.halfAlong + 0.10)
					&& Math.abs(curW) <= table.halfAcross + 0.10
					&& p.y <= tableTopY + ownClear) {
				return null;
			}
			if (!crossedNet && curU >= -netSweepHalfU) {
				double denom = curU - prevU;
				double[] sampleU = new double[]{-netSweepHalfU, 0.0, netSweepHalfU};
				for (int si = 0; si < sampleU.length; si++) {
					double su = sampleU[si];
					if (su < Math.min(prevU, curU) - 1.0e-6 || su > Math.max(prevU, curU) + 1.0e-6) {
						continue;
					}
					double frac = Math.abs(denom) > 1.0e-6 ? MathHelper.clamp((su - prevU) / denom, 0.0, 1.0) : 1.0;
					double yAtNet = MathHelper.lerp(frac, prev.y, p.y);
					if (yAtNet <= netTopY + minNetClearance) {
						return null;
					}
				}
				if (curU >= netSweepHalfU) {
					crossedNet = true;
				}
			}
			if (crossedNet && p.y <= tableTopY && v.y < 0.0) {
				double denomY = prev.y - p.y;
				double frac = Math.abs(denomY) > 1.0e-6 ? MathHelper.clamp((prev.y - tableTopY) / denomY, 0.0, 1.0) : 1.0;
				Vec3d hitPos = prev.lerp(p, frac);
				double landU = hitPos.subtract(tableCenter).dotProduct(oppDir);
				double landW = hitPos.subtract(tableCenter).dotProduct(oppRight);
				return new Vec3d(landU, landW, 0.0);
			}
			if (p.y < tableTopY - (table.isGiant ? 3.5 : 1.5) || curU > table.halfAlong + (table.isGiant ? 4.5 : 1.0)) {
				return null;
			}
		}
		return null;
	}

	public static Vec3d paddleHandPos(EntityMaid maid, Vec3d oppDir, Vec3d serverRight) {
		return maid.getPos().add(
				oppDir.x * 0.26 + serverRight.x * PADDLE_HAND_BODY_OFFSET,
				1.08,
				oppDir.z * 0.26 + serverRight.z * PADDLE_HAND_BODY_OFFSET);
	}

	private static boolean shouldWaitForPingPongSweetSpot(EntityMaid maid, PingPongBallEntity ball,
														  Vec3d ballPos, Vec3d ballVel,
														  TableGeometry.TableSpec table, Vec3d maidAxis,
														  Vec3d curHandPos, double curDist, double effectiveReach) {
		PingPongPhysics.PhysicsScale scale = table.physicsScale();
		Vec3d acc = new Vec3d(0.0, -scale.gravity(), 0.0)
				.add(PingPongPhysics.magnusAcceleration(ballVel, ball.getSpin(), scale));
		Vec3d nextVel = PingPongPhysics.applyAirDrag(ballVel.add(acc), scale);
		Vec3d nextPos = ballPos.add(nextVel);
		double nextU = nextPos.subtract(table.center).dotProduct(maidAxis);
		if (nextPos.y <= table.center.y - 0.55 || nextU < 0.35 || nextU > table.halfAlong + (table.isGiant ? 18.0 : 5.2)) {
			return false;
		}
		// 严防因过度等待让球跌破进攻高度或近台慢球发生二次弹跳失分
		if (ballPos.y <= table.center.y + (table.isGiant ? 0.55 : 0.22)
				&& (ballVel.y <= 0.0 || nextU < (table.isGiant ? table.halfAlong * 0.50 : 1.55))) {
			return false;
		}
		if (nextVel.y <= 0.0 && nextPos.y <= table.center.y + (table.isGiant ? 0.35 : 0.16)
				&& nextU <= table.halfAlong + 0.25) {
			return false;
		}
		// 严防在己方半台发生第二次弹跳失分：若下一 tick 即将向下落触己方台面，立即击球
		if (nextPos.y <= table.center.y + 0.08 && nextVel.y < 0.0 && nextU <= table.halfAlong + 0.15) {
			return false;
		}
		Vec3d maidVel = maid.getVelocity();
		Vec3d nextHandPos = curHandPos.add(maidVel.x, 0.0, maidVel.z);
		double nextDist = nextHandPos.distanceTo(nextPos);
		return nextDist < curDist - 0.04 && nextDist <= effectiveReach - 0.08;
	}

	/** 失误专用下网球求解器：在真实物理模拟下瞄准球网中下部碰撞反弹落于己方半台。 */
	private static Vec3d solveNetFaultShot(Vec3d preNudgeOrigin, TableGeometry.TableSpec table,
										   Vec3d oppDir, Vec3d oppRight, Vec3d netTarget,
										   Vec3d forward, Vec3d spin) {
		Vec3d tableCenter = table.center;
		double speedMult = table.ballSpeedMultiplier();
		double tableTopY = tableCenter.y;
		double netTopY = tableTopY + table.netHeight;
		double idealY = tableTopY + table.netHeight * 0.48;
		PingPongPhysics.PhysicsScale scale = table.physicsScale();

		Vec3d bestVel = null;
		double bestErr = Double.MAX_VALUE;
		for (double spd = 0.22 * speedMult; spd <= 0.56 * speedMult; spd += 0.04 * speedMult) {
			for (double deg = -20.0; deg <= 22.0; deg += 2.0) {
				double rad = Math.toRadians(deg);
				Vec3d initDir = new Vec3d(forward.x * Math.cos(rad), Math.sin(rad), forward.z * Math.cos(rad));
				Vec3d initVel = initDir.multiply(spd);
				Vec3d p = preNudgeOrigin.add(initDir.multiply(PingPongBallEntity.PADDLE_HIT_NUDGE))
						.add(0.0, PingPongBallEntity.PADDLE_HIT_LIFT, 0.0);
				Vec3d v = initVel;
				Vec3d s = spin;
				for (int t = 0; t < 80; t++) {
					Vec3d prev = p;
					Vec3d acc = new Vec3d(0.0, -scale.gravity(), 0.0)
							.add(PingPongPhysics.magnusAcceleration(v, s, scale));
					v = PingPongPhysics.applyAirDrag(v.add(acc), scale);
					s = PingPongPhysics.decaySpin(s, scale);
					p = p.add(v);
					if (p.y <= tableTopY) {
						break;
					}
					double prevU = prev.subtract(tableCenter).dotProduct(oppDir);
					double curU = p.subtract(tableCenter).dotProduct(oppDir);
					if (curU >= 0.0 && prevU < 0.0) {
						double denom = curU - prevU;
						double frac = Math.abs(denom) > 1.0e-6 ? MathHelper.clamp(-prevU / denom, 0.0, 1.0) : 1.0;
						double yAtNet = MathHelper.lerp(frac, prev.y, p.y);
						if (yAtNet >= tableTopY + 0.015 && yAtNet <= netTopY - 0.02) {
							double err = Math.abs(yAtNet - idealY) + Math.abs(spd - 0.34 * speedMult) * 0.25;
							if (err < bestErr) {
								bestErr = err;
								bestVel = initVel;
							}
						}
						break;
					}
				}
			}
		}
		if (bestVel != null) {
			return bestVel;
		}
		Vec3d aimNet = netTarget.add(0.0, idealY - netTarget.y, 0.0);
		Vec3d dir = aimNet.subtract(preNudgeOrigin);
		Vec3d unit = dir.lengthSquared() > 1.0e-6 ? dir.normalize() : oppDir;
		return unit.multiply(0.36 * speedMult);
	}

	/** 失误专用出界球求解器：保证越过球网且不落入对方有效台面，真实飞出端线或侧边线外。 */
	private static Vec3d solveOutOfBoundsShot(Vec3d preNudgeOrigin, TableGeometry.TableSpec table,
											  Vec3d oppDir, Vec3d oppRight, Vec3d targetPoint,
											  Vec3d forward, Vec3d spin) {
		Vec3d tableCenter = table.center;
		double speedMult = table.ballSpeedMultiplier();
		double tableTopY = tableCenter.y;
		double netTopY = tableTopY + table.netHeight;
		double targetU = targetPoint.subtract(tableCenter).dotProduct(oppDir);
		double targetW = targetPoint.subtract(tableCenter).dotProduct(oppRight);
		double netClear = table.isGiant ? 0.14 : 0.06;
		PingPongPhysics.PhysicsScale scale = table.physicsScale();

		Vec3d bestVel = null;
		double bestErr = Double.MAX_VALUE;
		for (double spd = 0.44 * speedMult; spd <= 0.96 * speedMult; spd += 0.06 * speedMult) {
			for (double deg = -2.0; deg <= 34.0; deg += 2.0) {
				double rad = Math.toRadians(deg);
				Vec3d initDir = new Vec3d(forward.x * Math.cos(rad), Math.sin(rad), forward.z * Math.cos(rad));
				Vec3d initVel = initDir.multiply(spd);
				Vec3d p = preNudgeOrigin.add(initDir.multiply(PingPongBallEntity.PADDLE_HIT_NUDGE))
						.add(0.0, PingPongBallEntity.PADDLE_HIT_LIFT, 0.0);
				Vec3d v = initVel;
				Vec3d s = spin;
				boolean crossedNet = p.subtract(tableCenter).dotProduct(oppDir) > 0.20;
				boolean validOut = false;
				double landU = 0.0;
				double landW = 0.0;
				for (int t = 0; t < 160; t++) {
					Vec3d prev = p;
					Vec3d acc = new Vec3d(0.0, -scale.gravity(), 0.0)
							.add(PingPongPhysics.magnusAcceleration(v, s, scale));
					v = PingPongPhysics.applyAirDrag(v.add(acc), scale);
					s = PingPongPhysics.decaySpin(s, scale);
					p = p.add(v);
					double prevU = prev.subtract(tableCenter).dotProduct(oppDir);
					double curU = p.subtract(tableCenter).dotProduct(oppDir);
					if (!crossedNet && curU >= -0.20) {
						double denom = curU - prevU;
						double frac = Math.abs(denom) > 1.0e-6 ? MathHelper.clamp(-prevU / denom, 0.0, 1.0) : 1.0;
						double yAtNet = MathHelper.lerp(frac, prev.y, p.y);
						if (yAtNet <= netTopY + netClear) {
							break;
						}
						if (curU >= 0.20) {
							crossedNet = true;
						}
					}
					double curW = p.subtract(tableCenter).dotProduct(oppRight);
					if (crossedNet && curU > table.halfAlong + (table.isGiant ? 1.2 : 0.30) && p.y >= tableTopY - 0.15) {
						validOut = true;
						landU = curU;
						landW = curW;
						break;
					}
					if (crossedNet && p.y <= tableTopY && v.y < 0.0) {
						if (Math.abs(curW) > table.halfAcross + (table.isGiant ? 0.9 : 0.25) || curU > table.halfAlong + 0.20) {
							validOut = true;
							landU = curU;
							landW = curW;
						}
						break;
					}
					if (p.y < tableTopY - (table.isGiant ? 3.5 : 1.5)) {
						break;
					}
				}
				if (validOut) {
					double du = landU - targetU;
					double dw = landW - targetW;
					double err = du * du + dw * dw;
					if (err < bestErr) {
						bestErr = err;
						bestVel = initVel;
					}
				}
			}
		}
		if (bestVel != null) {
			return bestVel;
		}
		double fbRad = Math.toRadians(18.0);
		double fbSpd = 0.64 * speedMult;
		return new Vec3d(forward.x * Math.cos(fbRad) * fbSpd, Math.sin(fbRad) * fbSpd, forward.z * Math.cos(fbRad) * fbSpd);
	}

	private StrokeType chooseStroke(EntityMaid maid, TableGeometry.TableSpec table, MaidPingPongDifficulty diff, PlayerHand hand,
									double incomingTopspin, double uBall, double ballHeightAboveTable,
									boolean isServe, int serveStyle) {
		return chooseStrokeCore(diff, hand, incomingTopspin, uBall, ballHeightAboveTable,
				table.halfAlong, table.isGiant, isServe, serveStyle, maid.getRandom());
	}

	/** 供运行时与离线球路分布验收共用的纯决策核心（高球/半高球/中近台主动攻拉，削球约 10%~25%，短球搓推）。 */
	public static StrokeType chooseStrokeCore(MaidPingPongDifficulty diff, PlayerHand hand,
											  double incomingTopspin, double uBall, double ballHeightAboveTable,
											  double halfAlong, boolean isGiant, boolean isServe, int serveStyle,
											  net.minecraft.util.math.random.Random rng) {
		boolean bh = (hand == PlayerHand.BACKHAND);
		double farU = halfAlong + (isGiant ? 2.50 : 1.55);
		double shortU = isGiant ? halfAlong * 0.48 : 1.25;
		double highBallThresh = isGiant ? 0.45 : 0.20;
		double halfHighThresh = isGiant ? 0.22 : 0.08;
		if (isServe) {
			if (serveStyle == 0) {
				return bh ? StrokeType.PUSH_BACKHAND : StrokeType.PUSH_FOREHAND;
			}
			if (diff == MaidPingPongDifficulty.NORMAL && serveStyle == 3 && rng.nextBoolean()) {
				return bh ? StrokeType.PUSH_BACKHAND : StrokeType.PUSH_FOREHAND;
			}
			return bh ? StrokeType.DRIVE_BACKHAND : StrokeType.DRIVE_FOREHAND;
		}

		double roll = rng.nextDouble();
		// 高球 / 半高球机会球：果断正/反手暴冲攻球或重弧圈（绝不无脑削高球）
		if (ballHeightAboveTable >= highBallThresh) {
			if (diff == MaidPingPongDifficulty.EASY) {
				return roll < 0.85 ? (bh ? StrokeType.DRIVE_BACKHAND : StrokeType.DRIVE_FOREHAND)
						: (bh ? StrokeType.LOOP_BACKHAND : StrokeType.LOOP_FOREHAND);
			}
			double driveShare = (diff == MaidPingPongDifficulty.NORMAL) ? 0.56 : 0.46;
			return roll < driveShare
					? (bh ? StrokeType.DRIVE_BACKHAND : StrokeType.DRIVE_FOREHAND)
					: (bh ? StrokeType.LOOP_BACKHAND : StrokeType.LOOP_FOREHAND);
		}

		// 远台防守反击：高弧圈反拉为主 + 快带攻球 + 适量远台放削
		if (uBall > farU) {
			if (diff == MaidPingPongDifficulty.EASY) {
				return roll < 0.78 ? (bh ? StrokeType.DRIVE_BACKHAND : StrokeType.DRIVE_FOREHAND)
						: (bh ? StrokeType.CHOP_BACKHAND : StrokeType.CHOP_FOREHAND);
			}
			double chopProb = incomingTopspin > 1.2 ? 0.25 : 0.18;
			if (roll < chopProb) {
				return bh ? StrokeType.CHOP_BACKHAND : StrokeType.CHOP_FOREHAND;
			}
			if (roll < chopProb + 0.28) {
				return bh ? StrokeType.DRIVE_BACKHAND : StrokeType.DRIVE_FOREHAND;
			}
			return bh ? StrokeType.LOOP_BACKHAND : StrokeType.LOOP_FOREHAND;
		}

		// 台内偏短低球：搓推摆短与抢拉半高结合
		if (uBall < shortU && ballHeightAboveTable < highBallThresh) {
			double pushProb = diff == MaidPingPongDifficulty.EASY ? 0.42
					: (diff == MaidPingPongDifficulty.NORMAL ? 0.48
					: (diff == MaidPingPongDifficulty.GODLIKE ? 0.24 : 0.34));
			if (roll < pushProb) {
				return bh ? StrokeType.PUSH_BACKHAND : StrokeType.PUSH_FOREHAND;
			}
		}

		if (diff == MaidPingPongDifficulty.EASY) {
			if (roll < 0.15) {
				return bh ? StrokeType.CHOP_BACKHAND : StrokeType.CHOP_FOREHAND;
			}
			if (roll < 0.30) {
				return bh ? StrokeType.LOOP_BACKHAND : StrokeType.LOOP_FOREHAND;
			}
			return bh ? StrokeType.DRIVE_BACKHAND : StrokeType.DRIVE_FOREHAND;
		}
		if (diff == MaidPingPongDifficulty.NORMAL) {
			double chopProb = incomingTopspin > 1.0 ? 0.20 : 0.14;
			if (roll < chopProb) {
				return bh ? StrokeType.CHOP_BACKHAND : StrokeType.CHOP_FOREHAND;
			}
			if (roll < chopProb + 0.34) {
				return bh ? StrokeType.LOOP_BACKHAND : StrokeType.LOOP_FOREHAND;
			}
			return bh ? StrokeType.DRIVE_BACKHAND : StrokeType.DRIVE_FOREHAND;
		}

		// HARD / LUNATIC / GODLIKE：中近台主动快攻 + 强上旋弧圈为主轴，削球控制于 14%~22% 作为节奏变化
		double chopProb = (incomingTopspin > 1.3 && ballHeightAboveTable < halfHighThresh) ? 0.24 : 0.17;
		if (roll < chopProb) {
			return bh ? StrokeType.CHOP_BACKHAND : StrokeType.CHOP_FOREHAND;
		}
		double loopShare = (diff == MaidPingPongDifficulty.GODLIKE ? 0.52 : 0.48);
		if (roll < chopProb + loopShare) {
			return bh ? StrokeType.LOOP_BACKHAND : StrokeType.LOOP_FOREHAND;
		}
		return bh ? StrokeType.DRIVE_BACKHAND : StrokeType.DRIVE_FOREHAND;
	}

	private boolean isOnOrOverTable(LivingEntity entity, TableGeometry.TableSpec table, Vec3d maidAxis, Vec3d wAxis) {
		Vec3d rel = entity.getPos().subtract(table.center);
		double u = rel.dotProduct(maidAxis);
		double w = rel.dotProduct(wAxis);
		return Math.abs(u) < table.halfAlong + 0.30
				&& Math.abs(w) < table.halfAcross + 0.30;
	}

	/** 纯几何绕台换边路径规划结果（[waypointU, waypointW, overrideStopDist]），供运行时与离线仿真共用。 */
	public static double[] computePerimeterSwitchWaypoint(double curU, double curW,
														  double safeU, double safeW,
														  double halfAlong, double halfAcross,
														  boolean isRightLane, boolean hasPartner,
														  double preferredDetourSide) {
		double minCorridorW = halfAcross + 1.45;
		double corridorGateW = halfAcross + 0.88;
		double endGateU = halfAlong + 0.65;
		if (curU < endGateU) {
			double railSign;
			if (Math.abs(curW) > 0.35) {
				railSign = curW >= 0.0 ? 1.0 : -1.0;
			} else if (hasPartner) {
				railSign = isRightLane ? 1.0 : -1.0;
			} else {
				railSign = preferredDetourSide >= 0.0 ? 1.0 : -1.0;
			}
			double corridorW = railSign * minCorridorW;
			if (Math.abs(curW) < corridorGateW) {
				// 阶段 1：先从己侧端线后横向拉出至安全边线外侧走廊（|w| >= halfAcross + 1.35）
				double holdU = Math.min(curU, -(halfAlong + 0.90));
				return new double[]{holdU, corridorW, PingPongMaidProfile.SIDE_SWITCH_WAYPOINT_STOP_DIST};
			}
			// 阶段 2：沿球台外侧通道直行越过中网及对侧端线外（+1.25 确保停靠阈值 0.42 刹停后仍严格越过 endGateU +0.65）
			double forwardU = Math.max(halfAlong + 1.25, safeU);
			return new double[]{forwardU, corridorW, PingPongMaidProfile.SIDE_SWITCH_WAYPOINT_STOP_DIST};
		}
		return new double[]{safeU, safeW, -1.0};
	}

	private void moveForSideSwitchOrRally(EntityMaid maid, TableGeometry.TableSpec table, Vec3d desiredTarget,
										  Vec3d maidAxis, Vec3d wAxis, double groundY, float speed,
										  double preferredDetourSide, boolean isRightLane, boolean hasPartner,
										  boolean idleMode, boolean allowOnTableRescue, ScoreboardBlockEntity activeMatch) {
		moveForSideSwitchOrRally(maid, table, desiredTarget, maidAxis, wAxis, groundY, speed,
				preferredDetourSide, isRightLane, hasPartner, idleMode, allowOnTableRescue, activeMatch, -1.0);
	}

	private void moveForSideSwitchOrRally(EntityMaid maid, TableGeometry.TableSpec table, Vec3d desiredTarget,
										  Vec3d maidAxis, Vec3d wAxis, double groundY, float speed,
										  double preferredDetourSide, boolean isRightLane, boolean hasPartner,
										  boolean idleMode, boolean allowOnTableRescue, ScoreboardBlockEntity activeMatch,
										  double overrideStopDist) {
		double curU = maid.getPos().subtract(table.center).dotProduct(maidAxis);
		if (curU < table.halfAlong + 0.25) {
			this.sideSwitchWaitTicks++;
			int timeoutTicks = table.isGiant ? 180 : 120;
			boolean countdownEnding = activeMatch != null && activeMatch.isIntermission()
					&& activeMatch.getIntermissionTicksRemaining() <= 10;
			if (countdownEnding || this.sideSwitchWaitTicks > timeoutTicks) {
				Vec3d targetRel = desiredTarget.subtract(table.center);
				double safeU = MathHelper.clamp(targetRel.dotProduct(maidAxis),
						table.halfAlong + (table.isGiant ? 0.75 : 0.65),
						table.halfAlong + (table.isGiant ? 20.00 : 5.60));
				double safeW = MathHelper.clamp(targetRel.dotProduct(wAxis),
						-(table.halfAcross + (table.isGiant ? 12.00 : 1.50)),
						table.halfAcross + (table.isGiant ? 12.00 : 1.50));
				Vec3d snapSpot = groundPoint(table.center.add(maidAxis.multiply(safeU)).add(wAxis.multiply(safeW)), groundY);
				maid.refreshPositionAndAngles(snapSpot.x, snapSpot.y, snapSpot.z, maid.getYaw(), maid.getPitch());
				this.motionState.reset();
				MaidMotionController.forceBrakeAndStopNav(maid, true);
				this.sideSwitchWaitTicks = 0;
				return;
			}
		} else {
			this.sideSwitchWaitTicks = 0;
		}
		moveMaidSafelyCore(maid, table, desiredTarget, maidAxis, wAxis, groundY, speed,
				preferredDetourSide, isRightLane, hasPartner, idleMode, allowOnTableRescue, overrideStopDist);
	}

	private void moveMaidSafely(EntityMaid maid, TableGeometry.TableSpec table, Vec3d desiredTarget,
								Vec3d maidAxis, Vec3d wAxis, double groundY, float speed,
								double preferredDetourSide, boolean idleMode, boolean allowOnTableRescue) {
		moveMaidSafelyCore(maid, table, desiredTarget, maidAxis, wAxis, groundY, speed,
				preferredDetourSide, true, false, idleMode, allowOnTableRescue, -1.0);
	}

	private void moveMaidSafelyCore(EntityMaid maid, TableGeometry.TableSpec table, Vec3d desiredTarget,
									Vec3d maidAxis, Vec3d wAxis, double groundY, float speed,
									double preferredDetourSide, boolean isRightLane, boolean hasPartner,
									boolean idleMode, boolean allowOnTableRescue, double overrideStopDist) {
		Vec3d tableCenter = table.center;
		double endMin = table.halfAlong + (table.isGiant ? 0.55 : 0.36);
		double endMax = table.halfAlong + (table.isGiant ? 20.00 : 5.60);
		double sideClearance = table.halfAcross + (table.isGiant ? 0.55 : 0.42);
		double sideEdgeMax = table.halfAcross + (table.isGiant ? 12.00 : 1.50);

		Vec3d maidRel = maid.getPos().subtract(tableCenter);
		double curU = maidRel.dotProduct(maidAxis);
		double curW = maidRel.dotProduct(wAxis);

		Vec3d targetRel = desiredTarget.subtract(tableCenter);
		double rawTargetU = targetRel.dotProduct(maidAxis);
		double rawTargetW = targetRel.dotProduct(wAxis);

		double safeU;
		double safeW;
		boolean rescueOnOwnHalf = allowOnTableRescue && table.isGiant && rawTargetU > 0.35;
		if (rescueOnOwnHalf) {
			safeU = MathHelper.clamp(rawTargetU, 1.25, endMax);
			safeW = MathHelper.clamp(rawTargetW, -sideEdgeMax, sideEdgeMax);
		} else if (Math.abs(rawTargetW) >= sideClearance - 0.05) {
			safeU = MathHelper.clamp(rawTargetU, table.isGiant ? 2.0 : 0.85, endMax);
			safeW = MathHelper.clamp(rawTargetW, -sideEdgeMax, sideEdgeMax);
		} else {
			safeU = MathHelper.clamp(rawTargetU, endMin, endMax);
			safeW = MathHelper.clamp(rawTargetW, -sideEdgeMax, sideEdgeMax);
		}
		boolean destInsideTable = safeU < table.halfAlong + 0.30 && Math.abs(safeW) < table.halfAcross + 0.30;
		double destY = (rescueOnOwnHalf && destInsideTable) ? tableCenter.y : groundY;
		Vec3d safeDest = groundPoint(tableCenter.add(maidAxis.multiply(safeU)).add(wAxis.multiply(safeW)), destY);

		if (Math.abs(curU) < table.halfAlong + 0.30
				&& Math.abs(curW) < table.halfAcross + 0.30
				&& (!rescueOnOwnHalf || curU < 0.65)) {
			this.motionState.settled = false;
			if (maid.getY() >= tableCenter.y - 0.15) {
				Vec3d pushOut = curU >= 0.0
						? maidAxis.multiply(0.18)
						: wAxis.multiply(curW >= 0.0 ? 0.18 : -0.18);
				maid.addVelocity(pushOut.x, 0.0, pushOut.z);
				maid.velocityModified = true;
			}
			double escapeU = curU >= -0.4 ? endMin + 0.75 : MathHelper.clamp(curU, -table.halfAlong, table.halfAlong);
			double escapeW = curU >= -0.4 ? safeW : ((curW >= 0.0 ? 1.0 : -1.0) * (table.halfAcross + 1.05));
			Vec3d escapePoint = groundPoint(tableCenter.add(maidAxis.multiply(escapeU)).add(wAxis.multiply(escapeW)), groundY);
			MaidMotionController.driveTo(maid, escapePoint, Math.max(speed, 0.90F), true, true,
					this.motionState, PingPongMaidProfile.MOTION_PROFILE);
			return;
		}

		// 若持救球许可并需从台下跃上 1 格高球台台面，在临近台缘时自动起跳登台
		if (rescueOnOwnHalf && destInsideTable
				&& maid.getY() < tableCenter.y - 0.25
				&& curU < table.halfAlong + 2.40
				&& Math.abs(curW) < table.halfAcross + 2.40
				&& maid.isOnGround()) {
			double jx = safeDest.x - maid.getX();
			double jz = safeDest.z - maid.getZ();
			double jlen = Math.hypot(jx, jz);
			double hPush = jlen > 1.0e-4 ? 0.24 : 0.0;
			maid.setVelocity(jlen > 1.0e-4 ? (jx / jlen) * hPush : 0.0, 0.45, jlen > 1.0e-4 ? (jz / jlen) * hPush : 0.0);
			maid.velocityModified = true;
		}

		if (curU < table.halfAlong + 0.65 && (curU < 0.65 || Math.abs(curW) >= table.halfAcross + 0.95)) {
			double[] wp = computePerimeterSwitchWaypoint(curU, curW, safeU, safeW,
					table.halfAlong, table.halfAcross, isRightLane, hasPartner, preferredDetourSide);
			Vec3d detour = groundPoint(tableCenter.add(maidAxis.multiply(wp[0])).add(wAxis.multiply(wp[1])), groundY);
			float switchSpd = Math.max(speed, table.isGiant ? 1.28F : 0.72F);
			MaidMotionController.driveTo(maid, detour, switchSpd, false, false,
					this.motionState, PingPongMaidProfile.MOTION_PROFILE, wp[2]);
			return;
		}

		boolean heightClose = Math.abs(maid.getY() - safeDest.y) < 0.9;
		if (!heightClose && rescueOnOwnHalf) {
			MaidMotionController.driveTo(maid, safeDest, speed, true, true, this.motionState, PingPongMaidProfile.MOTION_PROFILE);
			return;
		}
		float effective = idleMode ? Math.min(speed, 0.95F) : speed;
		boolean crossesTable = !rescueOnOwnHalf && curU < table.halfAlong + 0.20 && safeU < table.halfAlong + 0.20
				&& (curW * safeW < 0.0);
		if (this.motionState.frozenTarget != null && horizDist(this.motionState.frozenTarget, safeDest) > 0.85) {
			this.motionState.settled = false;
			this.motionState.frozenTarget = safeDest;
		}
		MaidMotionController.driveTo(maid, safeDest, effective, !idleMode, crossesTable,
				this.motionState, PingPongMaidProfile.MOTION_PROFILE, overrideStopDist);

		if (!idleMode && !this.motionState.settled) {
			double dx = safeDest.x - maid.getX();
			double dz = safeDest.z - maid.getZ();
			double dist = Math.hypot(dx, dz);
			boolean safeOutsideTable = curU >= table.halfAlong + 0.18
					|| Math.abs(curW) >= table.halfAcross + 0.25;
			boolean safeRescueDash = rescueOnOwnHalf && curU >= 1.15;
			if (dist >= PingPongMaidProfile.MOTION_PROFILE.decayMidDist && (safeOutsideTable || safeRescueDash) && maid.isOnGround()) {
				double maxDash = table.isGiant ? 0.36 : 0.125;
				double dash = Math.min(maxDash, Math.min(dist * 0.11, 0.045 + 0.095 * speed));
				maid.addVelocity((dx / dist) * dash, 0.0, (dz / dist) * dash);
				maid.velocityModified = true;
			}
		}
	}

	private static double distToSegment(Vec3d point, Vec3d segStart, Vec3d segEnd) {
		Vec3d ab = segEnd.subtract(segStart);
		double lenSq = ab.lengthSquared();
		if (lenSq < 1.0e-8) {
			return point.distanceTo(segEnd);
		}
		double t = MathHelper.clamp(point.subtract(segStart).dotProduct(ab) / lenSq, 0.0, 1.0);
		return point.distanceTo(segStart.add(ab.multiply(t)));
	}

	private static Vec3d computePingPongYieldWorldSpot(TableGeometry.TableSpec table, LivingEntity teammate,
													   double ballRight, double maidLaneSign,
													   Vec3d maidAxis, Vec3d serverRight, double groundY, double fallbackLane) {
		Vec3d rel = teammate.getPos().subtract(table.center);
		double mateU = rel.dotProduct(maidAxis);
		double mateW = rel.dotProduct(serverRight);
		double[] local = PingPongDoublesHelper.computeYieldSpot(
				mateU, mateW, ballRight, maidLaneSign, table.halfAlong, table.halfAcross);
		return groundPoint(table.center
				.add(maidAxis.multiply(local[0]))
				.add(serverRight.multiply(local[1])), groundY);
	}

	private static LivingEntity findSameSideTeammate(ServerWorld world, EntityMaid maid, Vec3d tableCenter,
													 Vec3d uAxis, int sideSign, ScoreboardBlockEntity activeMatch) {
		if (activeMatch != null && !activeMatch.isDoublesMode()) {
			return null;
		}
		if (activeMatch != null && activeMatch.isDoublesMode() && maid != null && activeMatch.isParticipant(maid.getUuid())) {
			UUID partnerId = activeMatch.getPartnerUuid(maid.getUuid());
			if (partnerId != null) {
				Entity e = world.getEntity(partnerId);
				if (e instanceof LivingEntity && e.isAlive()) {
					return (LivingEntity) e;
				}
			}
		}
		Box search = Box.of(tableCenter, 16.0, 6.0, 16.0);
		for (EntityMaid other : world.getEntitiesByClass(EntityMaid.class, search,
				e -> e != maid && e.isAlive()
						&& MaidPingPongPaddleItem.isAnyMaidPaddle(e.getMainHandStack())
						&& isMaidInPingPongTask(e))) {
			double otherU = other.getPos().subtract(tableCenter).dotProduct(uAxis);
			if ((sideSign >= 0 && otherU > 0.25) || (sideSign < 0 && otherU < -0.25)) {
				return other;
			}
		}
		for (PlayerEntity p : world.getEntitiesByClass(PlayerEntity.class, search,
				pl -> !pl.isSpectator() && pl.isAlive() && MaidPingPongCompat.isPlayerHoldingAnyPaddle(pl))) {
			double pU = p.getPos().subtract(tableCenter).dotProduct(uAxis);
			if ((sideSign >= 0 && pU > TableGeometry.TABLE_HALF_ALONG - 0.10)
					|| (sideSign < 0 && pU < -(TableGeometry.TABLE_HALF_ALONG - 0.10))) {
				return p;
			}
		}
		return null;
	}

	private LivingEntity findOpponent(ServerWorld world, EntityMaid maid, TableGeometry.TableSpec table, Vec3d uAxis,
									  ScoreboardBlockEntity activeMatch) {
		Vec3d tableCenter = table.center;
		if (activeMatch != null && activeMatch.isParticipant(maid.getUuid())) {
			if (activeMatch.isNoRulesMode()) {
				int mySide = activeMatch.assignedSideSign(maid.getUuid());
				if (mySide != 0) {
					List<UUID> oppIds = activeMatch.getNoRulesTeamCopy(-mySide);
					for (int i = 0; i < oppIds.size(); i++) {
						Entity target = world.getEntity(oppIds.get(i));
						if (target instanceof LivingEntity && target.isAlive()) {
							return (LivingEntity) target;
						}
					}
				}
			} else {
				UUID otherId;
				if (activeMatch.isDoublesMode()) {
					boolean onA = maid.getUuid().equals(activeMatch.getParticipantA())
							|| maid.getUuid().equals(activeMatch.getParticipantA2());
					otherId = onA ? activeMatch.getParticipantB() : activeMatch.getParticipantA();
				} else {
					otherId = maid.getUuid().equals(activeMatch.getParticipantA())
							? activeMatch.getParticipantB()
							: activeMatch.getParticipantA();
				}
				if (otherId != null) {
					Entity target = world.getEntity(otherId);
					if (target instanceof LivingEntity && target.isAlive()) {
						return (LivingEntity) target;
					}
				}
			}
		}

		double span = table.isGiant ? 136.0 : 22.0;
		Box search = Box.of(tableCenter, span, 14.0, span);
		List<EntityMaid> otherMaids = world.getEntitiesByClass(EntityMaid.class, search,
				other -> other != maid && other.isAlive()
						&& MaidPingPongPaddleItem.isAnyMaidPaddle(other.getMainHandStack())
						&& isMaidInPingPongTask(other));
		EntityMaid bestMaid = null;
		double bestMaidDist = Double.MAX_VALUE;
		for (EntityMaid other : otherMaids) {
			double d = other.getPos().squaredDistanceTo(tableCenter);
			if (d < bestMaidDist) {
				bestMaidDist = d;
				bestMaid = other;
			}
		}

		List<PlayerEntity> players = world.getEntitiesByClass(PlayerEntity.class, search,
				p -> !p.isSpectator() && p.isAlive());
		PlayerEntity bestPlayer = null;
		double bestPlayerDist = Double.MAX_VALUE;
		for (PlayerEntity p : players) {
			double d = p.getPos().squaredDistanceTo(tableCenter);
			if (MaidPingPongCompat.isPlayerHoldingAnyPaddle(p)) {
				d *= 0.35;
			}
			if (maid.getOwnerUuid() != null && maid.getOwnerUuid().equals(p.getUuid())) {
				d *= 0.8;
			}
			if (d < bestPlayerDist) {
				bestPlayerDist = d;
				bestPlayer = p;
			}
		}

		// 如果球台旁已有另一名手持女仆拍打球的女仆且距离更近（或玩家不在端线对战位置），优先女仆间对战
		double maidMaxSq = table.isGiant ? (80.0 * 80.0) : 36.0;
		if (bestMaid != null && bestMaidDist <= maidMaxSq) {
			if (bestPlayer == null || !MaidPingPongCompat.isPlayerHoldingAnyPaddle(bestPlayer)) {
				return bestMaid;
			}
			double pU = Math.abs(bestPlayer.getPos().subtract(tableCenter).dotProduct(uAxis));
			if (pU < (table.halfAlong - 0.4) || bestPlayer.getPos().squaredDistanceTo(tableCenter) > (table.isGiant ? (80.0 * 80.0) : 42.0)) {
				return bestMaid;
			}
		}
		return bestPlayer != null ? bestPlayer : bestMaid;
	}

	private static boolean isMaidInPingPongTask(EntityMaid maid) {
		return maid.getTask() != null && MaidBallSportsTask.UID.equals(maid.getTask().getUid());
	}

	private PingPongBallEntity findActiveBall(ServerWorld world, TableGeometry.TableSpec table) {
		double span = table.isGiant ? 136.0 : 24.0;
		Box search = Box.of(table.center, span, table.isGiant ? 96.0 : 48.0, span);
		List<PingPongBallEntity> balls = world.getEntitiesByClass(PingPongBallEntity.class, search, b -> !b.isRemoved());
		PingPongBallEntity best = null;
		double bestDist = Double.MAX_VALUE;
		for (PingPongBallEntity b : balls) {
			double d = b.getPos().squaredDistanceTo(table.center);
			if (d < bestDist) {
				bestDist = d;
				best = b;
			}
		}
		return best;
	}

	private static Vec3d groundPoint(Vec3d pos, double groundY) {
		return new Vec3d(pos.x, groundY, pos.z);
	}

	private static double horizDist(Vec3d a, Vec3d b) {
		return Math.hypot(a.x - b.x, a.z - b.z);
	}

	private void lookAtHorizontally(EntityMaid maid, Vec3d pos) {
		MaidMotionController.lockLookHorizontally(maid, pos);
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
}
