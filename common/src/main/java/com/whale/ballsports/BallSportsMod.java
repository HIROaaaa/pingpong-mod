package com.whale.ballsports;

import com.whale.ballsports.core.match.MatchStamina;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.core.match.ScoreboardMatchRegistry;
import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.core.registry.ModEntities;
import com.whale.ballsports.core.registry.ModItemGroups;
import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.sport.badminton.item.BadmintonRacketItem;
import com.whale.ballsports.sport.pingpong.item.PingPongPaddleItem;
import com.whale.ballsports.core.net.ModNetworking;
import com.whale.ballsports.core.platform.BallSportsServices;
import com.whale.ballsports.core.server.PaddlePoseTracker;
import com.whale.ballsports.core.util.PlayerHand;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * 乒乓球 Mod 跨加载器通用主入口（Fabric / Forge / NeoForge 共用）。
 */
public final class BallSportsMod {
	public static final String MOD_ID = "ballsports";
	public static final Logger LOGGER = LoggerFactory.getLogger("BallSports");

	private static boolean initialized;

	private BallSportsMod() {
	}

	/** 从当前加载器元数据动态读取版本号，用于 `/ballsports diag` 排查。 */
	public static String version() {
		return BallSportsServices.PLATFORM.modVersion();
	}

	/** 统一构造 Identifier，避免到处写字符串。 */
	public static Identifier id(String path) {
		return new Identifier(MOD_ID, path);
	}

	/** 由各加载器主入口调用一次，顺序触发注册、网络、事件与可选联动。 */
	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;

		ModItems.register();
		ModBlocks.register();
		ModItemGroups.register();
		ModEntities.register();
		ModNetworking.registerCommon();
		com.whale.ballsports.core.match.BallSportsMatchConfig.load();
		BallSportsServices.PLATFORM.registerCommonSetup(() -> {
			net.minecraft.block.cauldron.CauldronBehavior.WATER_CAULDRON_BEHAVIOR.put(
					ModItems.PINGPONG_PADDLE,
					net.minecraft.block.cauldron.CauldronBehavior.CLEAN_DYEABLE_ITEM);
			net.minecraft.block.cauldron.CauldronBehavior.WATER_CAULDRON_BEHAVIOR.put(
					ModItems.BADMINTON_RACKET,
					net.minecraft.block.cauldron.CauldronBehavior.CLEAN_DYEABLE_ITEM);
		});
		registerServerEvents();
		com.whale.ballsports.core.server.BallSportsCommands.register();
		if (BallSportsServices.PLATFORM.isModLoaded("touhou_little_maid")) {
			BallSportsServices.PLATFORM.initOptionalMaidCommon();
		}

		LOGGER.info("[ballsports] 方庭球韵 Rhythm of the Racket {} ({}) 已加载：服务端权威物理（乒乓球 & 羽毛球）",
				version(), BallSportsServices.PLATFORM.loaderName());
	}

	/** 玩家进出服务器、挖块拦截与持拍移速加成。 */
	private static void registerServerEvents() {
		BallSportsServices.PLATFORM.registerMatchBallAntiDupeHooks();

		BallSportsServices.PLATFORM.registerServerPlayerJoin(joined -> {
			ScoreboardMatchRegistry.reclaimAllInvalidPlayerMatchBalls(joined);
			ModNetworking.sendMatchConfigToPlayer(joined);
			for (ServerPlayerEntity other : BallSportsServices.PLATFORM.trackingPlayers(joined)) {
				PaddlePoseTracker.State state = PaddlePoseTracker.get(other);
				ModNetworking.sendPaddlePose(joined, other, state);
			}
			ModNetworking.sendPaddlePose(joined, joined, PaddlePoseTracker.get(joined));
		});

		BallSportsServices.PLATFORM.registerServerPlayerDisconnect((server, player) -> {
			PaddlePoseTracker.forget(player.getUuid());
			com.whale.ballsports.core.match.ScoreboardMatchRegistry.notifyPlayerDisconnect(server, player);
		});

		// 手持球拍时禁止破坏方块（服务端权威兜底）
		BallSportsServices.PLATFORM.registerPlayerBlockBreakBefore(
				(world, player, pos, state, blockEntity) ->
						!PingPongPaddleItem.isHoldingAnyPaddle(player) && !BadmintonRacketItem.isHoldingAnyRacket(player));

		// 手里没拿球拍时把姿态复位；更新持拍移速加成、记分牌间歇倒计时与权威比赛体力条
		BallSportsServices.PLATFORM.registerEndServerTick(server -> {
			ScoreboardMatchRegistry.tickServer(server);
			boolean validateMatchBallsThisTick = (server.getTicks() % 10) == 0;
			for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
				if (validateMatchBallsThisTick) {
					ScoreboardMatchRegistry.reclaimAllInvalidPlayerMatchBalls(player);
				}
				PaddlePoseTracker.State state = PaddlePoseTracker.get(player);
				boolean holdingPingPong = player.getMainHandStack().getItem() instanceof PingPongPaddleItem;
				boolean holdingBadminton = player.getMainHandStack().getItem() instanceof BadmintonRacketItem;
				boolean holdingMain = holdingPingPong || holdingBadminton;
				updatePaddleSpeedModifier(player, holdingPingPong ? state.paddleSpeedLevel : 0);
				updateBadmintonSpeedEffect(player, state, holdingBadminton);

				if (state.pendingBadmintonServeTicks > 0) {
					state.pendingBadmintonServeTicks--;
					if (state.pendingBadmintonServeTicks == 0) {
						completePendingPlayerBadmintonServe(player, state);
					}
				}

				// 比赛体力推进与跳跃软惩罚（换边间歇期间免耗体并顺畅恢复，其余比赛时段正常按真实位移耗体）
				ScoreboardBlockEntity activeMatch = ScoreboardMatchRegistry.findActiveMatchForParticipant(player.getWorld(), player.getUuid());
				boolean staminaActiveNow = activeMatch != null && activeMatch.isStaminaEnabled();
				boolean inIntermission = activeMatch != null && activeMatch.isIntermission();
				state.staminaActive = staminaActiveNow;
				double curX = player.getX();
				double curZ = player.getZ();
				double horizDelta = 0.0D;
				if (state.hasPrevStaminaPos) {
					double d = Math.hypot(curX - state.prevStaminaX, curZ - state.prevStaminaZ);
					horizDelta = d <= 4.0D ? d : 0.0D;
				}
				state.prevStaminaX = curX;
				state.prevStaminaZ = curZ;
				state.hasPrevStaminaPos = true;

				if (staminaActiveNow) {
					state.stamina = ScoreboardMatchRegistry.getStamina(player.getUuid());
					boolean onGroundNow = player.isOnGround();
					long worldNow = player.getWorld().getTime();
					boolean swingingNow = state.isSwinging(worldNow) || state.pendingBadmintonServeTicks > 0;
					if (inIntermission) {
						state.wasOnGround = onGroundNow;
						state.staminaRecoverDelayTicks = 0;
						state.stamina = MatchStamina.recover(state.stamina, MatchStamina.IDLE_RECOVER_PER_TICK);
					} else {
						float drainMul = MatchStamina.drainMultiplier(activeMatch.getStaminaDrainPercent());
						if (state.wasOnGround && !onGroundNow && player.getVelocity().y > 0.10) {
							state.stamina = MatchStamina.drain(state.stamina, MatchStamina.JUMP_DRAIN * drainMul);
							state.staminaRecoverDelayTicks = MatchStamina.IDLE_RECOVER_DELAY_TICKS;
							double jumpScale = MatchStamina.jumpVelocityScale(state.stamina);
							if (jumpScale < 0.999) {
								net.minecraft.util.math.Vec3d v = player.getVelocity();
								player.setVelocity(v.x, v.y * jumpScale, v.z);
								player.velocityModified = true;
							}
						}
						state.wasOnGround = onGroundNow;
						if (player.isSprinting()) {
							state.stamina = MatchStamina.drain(state.stamina, MatchStamina.SPRINT_DRAIN_PER_TICK * drainMul);
							state.staminaRecoverDelayTicks = MatchStamina.IDLE_RECOVER_DELAY_TICKS;
						} else if (onGroundNow && horizDelta > MatchStamina.WALK_MOVE_DEADZONE) {
							state.stamina = MatchStamina.drain(state.stamina, MatchStamina.WALK_DRAIN_PER_TICK * drainMul);
							state.staminaRecoverDelayTicks = MatchStamina.IDLE_RECOVER_DELAY_TICKS;
						} else if (horizDelta <= MatchStamina.WALK_MOVE_DEADZONE && !swingingNow) {
							if (state.staminaRecoverDelayTicks > 0) {
								state.staminaRecoverDelayTicks--;
							} else {
								state.stamina = MatchStamina.recover(state.stamina, MatchStamina.IDLE_RECOVER_PER_TICK);
							}
						} else if (swingingNow) {
							state.staminaRecoverDelayTicks = Math.max(state.staminaRecoverDelayTicks, 4);
						}
					}
					ScoreboardMatchRegistry.setStamina((net.minecraft.server.world.ServerWorld) player.getWorld(), player.getUuid(), state.stamina);
					if (state.stamina <= MatchStamina.EXHAUSTED_THRESHOLD && player.isSprinting()) {
						player.setSprinting(false);
					}
				} else {
					state.stamina = MatchStamina.MAX_STAMINA;
					state.staminaRecoverDelayTicks = 0;
					state.wasOnGround = player.isOnGround();
				}

				if (state.lastSyncedStaminaActive != state.staminaActive
						|| Math.abs(state.lastSyncedStamina - state.stamina) >= 1.25F) {
					state.lastSyncedStaminaActive = state.staminaActive;
					state.lastSyncedStamina = state.stamina;
					PaddlePoseTracker.broadcast(server, player, true);
				}

				if (state.swingUntil > 0L && state.swingUntil <= player.getWorld().getTime()) {
					state.swingUntil = 0L;
					state.swingPower = 0.0F;
				}
				if (holdingMain) {
					continue;
				}
				if (state.hand == PlayerHand.FOREHAND
						&& state.tilt == 0.0F && state.sideTilt == 0.0F
						&& state.swingUntil <= player.getWorld().getTime()) {
					continue;
				}
				state.hand = PlayerHand.FOREHAND;
				state.tilt = 0.0F;
				state.sideTilt = 0.0F;
				state.swingUntil = 0L;
				state.swingPower = 0.0F;
				state.pendingBadmintonServeTicks = 0;
				PaddlePoseTracker.broadcast(server, player, true);
			}
		});
	}

	private static final UUID PADDLE_SPEED_MODIFIER_UUID = UUID.fromString("7d3f8e9a-41b2-4e85-9a21-6c45b0123401");

	private static void updatePaddleSpeedModifier(ServerPlayerEntity player, int level) {
		EntityAttributeInstance attr = player.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED);
		if (attr == null) {
			return;
		}
		int clamped = Math.max(0, Math.min(4, level));
		double targetAmount = clamped * 0.20;
		EntityAttributeModifier existing = attr.getModifier(PADDLE_SPEED_MODIFIER_UUID);
		if (clamped == 0) {
			if (existing != null) {
				attr.removeModifier(PADDLE_SPEED_MODIFIER_UUID);
			}
			return;
		}
		if (existing != null && Math.abs(existing.getValue() - targetAmount) < 1.0e-6) {
			return;
		}
		if (existing != null) {
			attr.removeModifier(PADDLE_SPEED_MODIFIER_UUID);
		}
		attr.addTemporaryModifier(new EntityAttributeModifier(
				PADDLE_SPEED_MODIFIER_UUID,
				"PingPong paddle speed",
				targetAmount,
				EntityAttributeModifier.Operation.MULTIPLY_TOTAL));
	}

	private static void updateBadmintonSpeedEffect(ServerPlayerEntity player, PaddlePoseTracker.State state, boolean holdingBadminton) {
		net.minecraft.entity.effect.StatusEffectInstance existing =
				player.getStatusEffect(net.minecraft.entity.effect.StatusEffects.SPEED);
		boolean shouldHave = holdingBadminton && state.badmintonSpeedLevel >= 1;
		if (shouldHave) {
			int amp = Math.max(0, Math.min(9, state.badmintonSpeedLevel - 1));
			boolean externalStronger = existing != null && existing.getDuration() > 25
					&& (existing.getAmplifier() > amp || existing.shouldShowParticles());
			if (!externalStronger && (existing == null || existing.getAmplifier() != amp || existing.getDuration() <= 10)) {
				player.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(
						net.minecraft.entity.effect.StatusEffects.SPEED, 20, amp, false, false, true));
				state.appliedBadmintonSpeed = true;
			}
		} else if (state.appliedBadmintonSpeed) {
			if (existing != null && existing.getDuration() <= 22 && !existing.shouldShowParticles()) {
				player.removeStatusEffect(net.minecraft.entity.effect.StatusEffects.SPEED);
			}
			state.appliedBadmintonSpeed = false;
		}
	}

	private static void completePendingPlayerBadmintonServe(ServerPlayerEntity player, PaddlePoseTracker.State state) {
		if (player.isRemoved() || player.isSpectator()) {
			return;
		}
		if (!(player.getMainHandStack().getItem() instanceof BadmintonRacketItem)) {
			return;
		}
		net.minecraft.item.ItemStack offhand = player.getOffHandStack();
		if (!offhand.isOf(com.whale.ballsports.core.registry.ModItems.SHUTTLECOCK)) {
			return;
		}
		boolean isMatchBall = com.whale.ballsports.core.match.MatchBallHelper.isMatchBall(offhand);
		net.minecraft.util.math.BlockPos itemBoardPos = com.whale.ballsports.core.match.MatchBallHelper.getBoardPos(offhand);
		java.util.UUID itemSession = com.whale.ballsports.core.match.MatchBallHelper.getSessionUuid(offhand);
		if (isMatchBall && !com.whale.ballsports.core.match.MatchBallHelper.isValidHeldMatchBall(player.getWorld(), player, offhand)) {
			offhand.setCount(0);
			return;
		}
		net.minecraft.world.World world = player.getWorld();
		if (com.whale.ballsports.sport.badminton.item.ShuttlecockItem.hasLiveRallyShuttleNear(world, player.getPos())) {
			return;
		}
		com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry.CourtSpec spec =
				com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry.findCourtSpec(world, player.getPos());
		net.minecraft.util.math.Vec3d ref = spec != null ? spec.center : player.getPos();
		if (!ScoreboardMatchRegistry.checkServeAllowed(player, ref)) {
			return;
		}
		ScoreboardBlockEntity board = ScoreboardMatchRegistry.findActiveMatchNear(world, ref);
		if (board != null && com.whale.ballsports.sport.badminton.item.ShuttlecockItem.hasActiveMatchShuttle(
				world, spec, player.getPos())) {
			return;
		}
		if (isMatchBall || !player.getAbilities().creativeMode) {
			offhand.decrement(1);
		}
		double stamMul = state.staminaActive ? MatchStamina.shotSpeedMultiplier(state.stamina) : 1.0;
		double yawRad = Math.toRadians(player.getYaw());
		double hx = -Math.sin(yawRad);
		double hz = Math.cos(yawRad);
		double rx = -hz;
		double rz = hx;
		boolean bh = state.pendingBadmintonServeBackhand;
		net.minecraft.util.math.Vec3d launchOrigin = new net.minecraft.util.math.Vec3d(
				player.getX() + hx * (bh ? 0.50 : 0.45) + rx * (bh ? 0.0 : 0.25),
				player.getY() + (bh ? 1.05 : 0.92),
				player.getZ() + hz * (bh ? 0.50 : 0.45) + rz * (bh ? 0.0 : 0.25));
		net.minecraft.util.math.Vec3d vel = com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry
				.solvePlayerUnderhandServe(world, launchOrigin, player.getPos(),
						player.getYaw(), bh, state.pendingBadmintonServeUseCharge,
						state.pendingBadmintonServePower, state.pendingBadmintonServeTier, stamMul);
		int side = spec != null ? spec.sideSignOf(player.getPos()) : 0;
		if (side == 0 && board != null) {
			side = board.assignedSideSign(player.getUuid());
		}
		com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity shuttle =
				com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity.launchUnderhandServe(
						world, player, vel, bh, false,
						itemBoardPos != null ? itemBoardPos : (board != null ? board.getPos() : null), side);
		if (isMatchBall && shuttle != null) {
			shuttle.setMatchBallInfo(true,
					itemBoardPos != null ? itemBoardPos : (board != null ? board.getPos() : null),
					itemSession);
		}
		if (state.staminaActive) {
			double tierPwr = state.pendingBadmintonServeUseCharge
					? state.pendingBadmintonServePower
					: com.whale.ballsports.sport.badminton.physics.BadmintonPhysics.powerForTier(state.pendingBadmintonServeTier);
			float drainMul = board != null
					? MatchStamina.drainMultiplier(board.getStaminaDrainPercent())
					: ScoreboardMatchRegistry.getStaminaDrainMultiplier(world, player.getUuid());
			state.stamina = MatchStamina.drain(state.stamina,
					MatchStamina.badmintonHitCost(tierPwr, false, false) * 0.6F * drainMul);
		}
	}
}
