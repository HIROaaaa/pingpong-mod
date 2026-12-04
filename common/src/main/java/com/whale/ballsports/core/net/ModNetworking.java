package com.whale.ballsports.core.net;

import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.core.match.MatchStamina;
import com.whale.ballsports.core.match.ScoreboardMatchRegistry;
import com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity;
import com.whale.ballsports.sport.badminton.item.BadmintonRacketItem;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import com.whale.ballsports.sport.pingpong.entity.PingPongBallEntity;
import com.whale.ballsports.sport.pingpong.item.PingPongPaddleItem;
import com.whale.ballsports.core.platform.BallSportsServices;
import com.whale.ballsports.core.server.PaddlePoseTracker;
import com.whale.ballsports.core.util.ArmPose;
import com.whale.ballsports.core.util.PlayerHand;
import com.whale.ballsports.core.util.StrokeType;
import com.whale.ballsports.sport.pingpong.physics.TableGeometry;
import net.minecraft.entity.Entity;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 网络层（1.20.1 Fabric 经典 Identifier + PacketByteBuf 通道）。
 *
 * <pre>
 * 上行 C2S  paddle_action ：玩家的持拍交互
 *            0 = POSE  拍形/手型变了（滚轮、切正反手）
 *            1 = SWING 松手挥拍，带蓄力力度 → 服务端做命中判定与物理出球
 *            2 = CHARGE 按下左键开始蓄力（服务端留作将来做音效/动作提示）
 *            3 = BALL_CAM 跟球视角开/关
 * 下行 S2C  paddle_pose ：服务端广播某玩家的权威持拍状态（第三人称渲染 / 自己对齐）
 * 下行 S2C  ball_motion ：击球瞬间广播球的新速度与自旋
 * </pre>
 *
 * 所有游戏逻辑都只在服务端执行（server.execute 里），客户端永远不能直接改球的状态。
 */
public final class ModNetworking {

	public static final Identifier ACTION_CHANNEL = BallSportsMod.id("paddle_action");
	public static final Identifier POSE_CHANNEL = BallSportsMod.id("paddle_pose");
	public static final Identifier MOTION_CHANNEL = BallSportsMod.id("ball_motion");
	public static final Identifier SHUTTLE_MOTION_CHANNEL = BallSportsMod.id("shuttle_motion");
	public static final Identifier BADMINTON_SWING_CHANNEL = BallSportsMod.id("badminton_swing");
	public static final Identifier BADMINTON_SERVE_CHANNEL = BallSportsMod.id("badminton_serve");
	public static final Identifier SCOREBOARD_ACTION_CHANNEL = BallSportsMod.id("scoreboard_action");
	public static final Identifier SCOREBOARD_RULE_CHANNEL = BallSportsMod.id("scoreboard_rule");
	public static final Identifier MATCH_CONFIG_SYNC_CHANNEL = BallSportsMod.id("match_config_sync");
	public static final Identifier SETTINGS_CHANNEL = BallSportsMod.id("player_settings");
	public static final Identifier ENTITY_ANIM_CHANNEL = BallSportsMod.id("entity_anim");

	/** 动作 ID */
	public static final byte ACTION_POSE = 0;
	public static final byte ACTION_SWING = 1;
	public static final byte ACTION_CHARGE = 2;
	public static final byte ACTION_HAND_MODE = 3;
	public static final byte ACTION_SMASH_ACTIVATE = 4;
	public static final byte ACTION_BADMINTON_STATE = 5;

	private static final int PINGPONG_SWING_TICKS = 6;
	private static final int BADMINTON_SERVE_ANIM_TICKS = 11;
	private static final int BADMINTON_CLEAR_ANIM_TICKS = 9;
	private static final int BADMINTON_SMASH_ANIM_TICKS = 10;
	private static final int BADMINTON_SCOOP_ANIM_TICKS = 7;

	/** 核心精准命中半径（格） */
	private static final double CORE_HIT_DISTANCE = 1.20;
	/** 宽松概率命中最大半径（格） */
	private static final double HIT_REACH = 2.15;
	/** 台内短球时的精准与最大击球半径（格） */
	private static final double IN_TABLE_CORE_DISTANCE = 1.95;
	private static final double IN_TABLE_HIT_REACH = 2.60;
	/** 同一个玩家两次挥拍之间的最小间隔（tick），防连点刷包 */
	private static final int SWING_COOLDOWN_TICKS = 2;

	/** 记录每个玩家上次挥拍的游戏时间，用于限流 */
	private static final Map<UUID, Long> LAST_SWING = new HashMap<>();

	private ModNetworking() {
	}

	// ==================================================================
	// 注册
	// ==================================================================

	/** 两端共用：注册服务端接收器。 */
	public static void registerCommon() {
		BallSportsServices.PLATFORM.registerC2S(ACTION_CHANNEL, (server, player, buf) -> {
			byte action = buf.readByte();
			float a = buf.readFloat();
			float b = buf.readFloat();
			byte handId = buf.readByte();
			server.execute(() -> handleAction(player, action, a, b, handId));
		});

		BallSportsServices.PLATFORM.registerC2S(SCOREBOARD_ACTION_CHANNEL, (server, player, buf) -> {
			BlockPos pos = buf.readBlockPos();
			int action = buf.readVarInt();
			server.execute(() -> {
				if (player.getWorld().isChunkLoaded(pos)
						&& player.squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 144.0) {
					net.minecraft.block.entity.BlockEntity be = player.getWorld().getBlockEntity(pos);
					if (be instanceof com.whale.ballsports.core.match.ScoreboardBlockEntity) {
						((com.whale.ballsports.core.match.ScoreboardBlockEntity) be).handleGuiAction(player, action);
					}
				}
			});
		});

		BallSportsServices.PLATFORM.registerC2S(SCOREBOARD_RULE_CHANNEL, (server, player, buf) -> {
			BlockPos pos = buf.readBlockPos();
			String ruleId = buf.readString(64);
			boolean isStep = buf.readBoolean();
			int valueOrDir = buf.readVarInt();
			server.execute(() -> {
				if (player.getWorld().isChunkLoaded(pos)
						&& player.squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 144.0) {
					net.minecraft.block.entity.BlockEntity be = player.getWorld().getBlockEntity(pos);
					if (be instanceof com.whale.ballsports.core.match.ScoreboardBlockEntity) {
						com.whale.ballsports.core.match.ScoreboardBlockEntity board =
								(com.whale.ballsports.core.match.ScoreboardBlockEntity) be;
						if (isStep) {
							board.stepRuleOption(ruleId, valueOrDir);
						} else {
							board.applyRuleOptionInt(ruleId, valueOrDir);
						}
					}
				}
			});
		});

		BallSportsServices.PLATFORM.registerC2S(MATCH_CONFIG_SYNC_CHANNEL, (server, player, buf) -> {
			int sportId = buf.readVarInt();
			String ruleId = buf.readString(64);
			boolean isStep = buf.readBoolean();
			int valueOrDir = buf.readVarInt();
			server.execute(() -> {
				com.whale.ballsports.core.match.SportType sport =
						com.whale.ballsports.core.match.SportType.byId(sportId);
				if (server.isSingleplayer() || player.hasPermissionLevel(2)) {
					if (isStep) {
						com.whale.ballsports.core.match.BallSportsMatchConfig.stepDefaultRule(sport, ruleId, valueOrDir);
					} else {
						com.whale.ballsports.core.match.BallSportsMatchConfig.setDefaultRuleInt(sport, ruleId, valueOrDir);
					}
					ScoreboardMatchRegistry.propagateGlobalConfigToWaitingBoards(sport);
					broadcastMatchConfigSync(server);
				} else {
					sendMatchConfigToPlayer(player);
					player.sendMessage(net.minecraft.text.Text.translatable("message.ballsports.config.no_permission")
							.formatted(net.minecraft.util.Formatting.RED), true);
				}
			});
		});

		BallSportsServices.PLATFORM.registerC2S(SETTINGS_CHANNEL, (server, player, buf) -> {
			boolean serveMode = buf.readBoolean();
			boolean prefAutoHand = buf.readBoolean();
			boolean prefAutoTilt = buf.readBoolean();
			boolean prefAutoSide = buf.readBoolean();
			boolean prefAutoPower = buf.readBoolean();
			int paddleSpeedLevel = Math.max(0, Math.min(4, buf.readVarInt()));
			boolean showStaminaHud = !buf.isReadable() || buf.readBoolean();
			int badmintonSpeedLevel = buf.isReadable() ? Math.max(0, Math.min(10, buf.readVarInt())) : 2;
			server.execute(() -> {
				PaddlePoseTracker.State state = PaddlePoseTracker.get(player);
				state.serveMode = serveMode;
				state.prefAutoHand = prefAutoHand;
				state.prefAutoTilt = prefAutoTilt;
				state.prefAutoSide = prefAutoSide;
				state.prefAutoPower = prefAutoPower;
				state.paddleSpeedLevel = paddleSpeedLevel;
				state.showStaminaHud = showStaminaHud;
				state.badmintonSpeedLevel = badmintonSpeedLevel;
			});
		});

		BallSportsServices.PLATFORM.registerC2S(BADMINTON_SWING_CHANNEL, (server, player, buf) -> {
			float power = buf.readFloat();
			boolean rightButton = buf.readBoolean();
			boolean airborne = buf.readBoolean();
			server.execute(() -> handleBadmintonSwing(player, power, rightButton, airborne));
		});

		BallSportsServices.PLATFORM.registerC2S(BADMINTON_SERVE_CHANNEL, (server, player, buf) -> {
			boolean backhandStyle = !buf.isReadable() || buf.readBoolean();
			boolean useChargePower = buf.isReadable() && buf.readBoolean();
			float chargePower = buf.isReadable() ? buf.readFloat() : 0.5F;
			int fallbackTier = buf.isReadable() ? buf.readVarInt() : 5;
			server.execute(() -> handleBadmintonServe(player, backhandStyle, useChargePower, chargePower, fallbackTier));
		});
	}

	public static void sendScoreboardAction(BlockPos pos, int action) {
		BallSportsServices.PLATFORM.sendToServer(SCOREBOARD_ACTION_CHANNEL, buf -> {
			buf.writeBlockPos(pos);
			buf.writeVarInt(action);
		});
	}

	public static void sendScoreboardRule(BlockPos pos, String ruleId, boolean isStep, int valueOrDir) {
		BallSportsServices.PLATFORM.sendToServer(SCOREBOARD_RULE_CHANNEL, buf -> {
			buf.writeBlockPos(pos);
			buf.writeString(ruleId, 64);
			buf.writeBoolean(isStep);
			buf.writeVarInt(valueOrDir);
		});
	}

	public static void sendGlobalMatchRule(String ruleId, boolean isStep, int valueOrDir) {
		sendGlobalMatchRule(com.whale.ballsports.core.match.SportType.PINGPONG, ruleId, isStep, valueOrDir);
	}

	public static void sendGlobalMatchRule(com.whale.ballsports.core.match.SportType sport,
											 String ruleId, boolean isStep, int valueOrDir) {
		int sportId = sport != null ? sport.id : com.whale.ballsports.core.match.SportType.PINGPONG.id;
		BallSportsServices.PLATFORM.sendToServer(MATCH_CONFIG_SYNC_CHANNEL, buf -> {
			buf.writeVarInt(sportId);
			buf.writeString(ruleId, 64);
			buf.writeBoolean(isStep);
			buf.writeVarInt(valueOrDir);
		});
	}

	public static void sendMatchConfigToPlayer(ServerPlayerEntity player) {
		if (!BallSportsServices.PLATFORM.canSendToPlayer(player, MATCH_CONFIG_SYNC_CHANNEL)) {
			return;
		}
		BallSportsServices.PLATFORM.sendToPlayer(player, MATCH_CONFIG_SYNC_CHANNEL,
				com.whale.ballsports.core.match.BallSportsMatchConfig::writeAllToBuf);
	}

	public static void broadcastMatchConfigSync(net.minecraft.server.MinecraftServer server) {
		if (server == null) {
			return;
		}
		for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
			sendMatchConfigToPlayer(p);
		}
	}

	/** 客户端：注册 S2C 接收器。 */
	public static void registerClient() {
		BallSportsServices.client().registerS2C(POSE_CHANNEL, buf -> {
			UUID uuid = buf.readUuid();
			float tilt = buf.readFloat();
			float sideTilt = buf.readFloat();
			byte handId = buf.readByte();
			float swingPower = buf.readFloat();
			boolean autoHand = buf.readBoolean();
			byte strokeId = buf.readByte();
			float smashMeter = buf.readFloat();
			boolean smashActive = buf.readBoolean();
			float stamina = buf.isReadable() ? buf.readFloat() : MatchStamina.MAX_STAMINA;
			boolean staminaActive = buf.isReadable() && buf.readBoolean();
			byte badmintonHoldState = buf.isReadable() ? buf.readByte() : 0;
			boolean badmintonServeBackhand = !buf.isReadable() || buf.readBoolean();
			float badmintonHoldCharge = buf.isReadable() ? buf.readFloat() : 0.0F;
			int swingDurationTicks = buf.isReadable() ? buf.readVarInt() : PINGPONG_SWING_TICKS;
			net.minecraft.client.MinecraftClient.getInstance().execute(() ->
					applyPose(uuid, tilt, sideTilt, PlayerHand.byId(handId), swingPower, autoHand,
							StrokeType.byId(strokeId), smashMeter, smashActive, stamina, staminaActive,
							badmintonHoldState, badmintonServeBackhand, badmintonHoldCharge, swingDurationTicks));
		});

		BallSportsServices.client().registerS2C(MOTION_CHANNEL, buf -> {
			int entityId = buf.readVarInt();
			double px = buf.readDouble();
			double py = buf.readDouble();
			double pz = buf.readDouble();
			double vx = buf.readDouble();
			double vy = buf.readDouble();
			double vz = buf.readDouble();
			float sx = buf.readFloat();
			float sy = buf.readFloat();
			float sz = buf.readFloat();
			boolean smashShot = buf.readBoolean();
			int revision = buf.readVarInt();
			net.minecraft.client.MinecraftClient.getInstance().execute(() ->
					applyMotion(entityId, px, py, pz, vx, vy, vz, sx, sy, sz, smashShot, revision));
		});

		BallSportsServices.client().registerS2C(SHUTTLE_MOTION_CHANNEL, buf -> {
			int entityId = buf.readVarInt();
			double px = buf.readDouble();
			double py = buf.readDouble();
			double pz = buf.readDouble();
			double vx = buf.readDouble();
			double vy = buf.readDouble();
			double vz = buf.readDouble();
			boolean smashShot = buf.readBoolean();
			int revision = buf.readVarInt();
			net.minecraft.client.MinecraftClient.getInstance().execute(() ->
					applyShuttleMotion(entityId, px, py, pz, vx, vy, vz, smashShot, revision));
		});

		BallSportsServices.client().registerS2C(ENTITY_ANIM_CHANNEL, buf -> {
			int entityId = buf.readVarInt();
			byte sportType = buf.readByte();
			byte handId = buf.readByte();
			byte strokeId = buf.readByte();
			float power = buf.readFloat();
			int swingDurationTicks = buf.readVarInt();
			int celebrationTicks = buf.readVarInt();
			net.minecraft.client.MinecraftClient.getInstance().execute(() ->
					com.whale.ballsports.core.client.EntityAnimCache.applyPacket(
							entityId, sportType, handId, strokeId, power, swingDurationTicks, celebrationTicks));
		});

		BallSportsServices.client().registerS2C(MATCH_CONFIG_SYNC_CHANNEL, buf -> {
			byte[] payload = new byte[buf.readableBytes()];
			buf.readBytes(payload);
			net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
			mc.execute(() -> {
				PacketByteBuf copy = new PacketByteBuf(io.netty.buffer.Unpooled.wrappedBuffer(payload));
				try {
					com.whale.ballsports.core.match.BallSportsMatchConfig.readAllFromBuf(copy);
				} finally {
					copy.release();
				}
				if (mc.currentScreen instanceof com.whale.ballsports.core.client.SportSettingsScreen) {
					((com.whale.ballsports.core.client.SportSettingsScreen) mc.currentScreen).refreshFromSync();
				}
			});
		});
	}

	/** 广播非玩家实体（女仆）的挥拍或胜利庆祝动作给周围跟踪客户端。 */
	public static void broadcastEntityAnim(ServerWorld world, Entity actor, byte sportType,
										   PlayerHand hand, StrokeType stroke, float power,
										   int swingDurationTicks, int celebrationTicks) {
		if (world == null || actor == null) {
			return;
		}
		final int entityId = actor.getId();
		final byte hId = (byte) (hand != null ? hand.ordinal() : 0);
		final byte sId = (byte) (stroke != null ? stroke.ordinal() : 0);
		java.util.Set<ServerPlayerEntity> receivers = new java.util.HashSet<ServerPlayerEntity>(
				BallSportsServices.PLATFORM.trackingPlayers(actor));
		for (ServerPlayerEntity p : world.getPlayers()) {
			if (p.squaredDistanceTo(actor) <= 112.0 * 112.0) {
				receivers.add(p);
			}
		}
		for (ServerPlayerEntity p : receivers) {
			BallSportsServices.PLATFORM.sendToPlayer(p, ENTITY_ANIM_CHANNEL, buf -> {
				buf.writeVarInt(entityId);
				buf.writeByte(sportType);
				buf.writeByte(hId);
				buf.writeByte(sId);
				buf.writeFloat(power);
				buf.writeVarInt(swingDurationTicks);
				buf.writeVarInt(celebrationTicks);
			});
		}
	}

	// ==================================================================
	// 客户端 → 服务端
	// ==================================================================

	/** 拍形/手型变了（滚轮调节、切正反手、切槽位读档）。 */
	public static void sendPose(double tilt, double sideTilt, PlayerHand hand) {
		BallSportsServices.PLATFORM.sendToServer(ACTION_CHANNEL, buf -> {
			buf.writeByte(ACTION_POSE);
			buf.writeFloat((float) tilt);
			buf.writeFloat((float) sideTilt);
			buf.writeByte((byte) hand.ordinal());
		});
	}

	/** 左键松手：一次挥拍，带上蓄力力度 0~1（需求 1）。 */
	public static void sendSwing(double power) {
		sendSwing(power, false);
	}

	/**
	 * 松手挥拍。
	 *
	 * @param power       蓄力力度 0~1
	 * @param rightButton true = 右键（搓球/削球），false = 左键（攻球/弧圈）
	 */
	public static void sendSwing(double power, boolean rightButton) {
		sendSwing(power, rightButton, 0);
	}

	/**
	 * 松手挥拍。
	 *
	 * @param power       蓄力力度 0~1
	 * @param rightButton true = 右键（搓球/削球），false = 左键（攻球/弧圈）
	 * @param strafeDir   -1 = 按住 A（向左变线），+1 = 按住 D（向右变线），0 = 无横向变线按键
	 */
	public static void sendSwing(double power, boolean rightButton, int strafeDir) {
		final int handId = ballSportsClientHand();
		final int packed = (handId & 0x7F) | (rightButton ? 0x80 : 0);
		BallSportsServices.PLATFORM.sendToServer(ACTION_CHANNEL, buf -> {
			buf.writeByte(ACTION_SWING);
			buf.writeFloat((float) power);
			buf.writeFloat((float) strafeDir);
			buf.writeByte((byte) packed);
		});
	}

	/** 左键按下：开始蓄力（服务端目前只记状态，留给动作/音效提示）。 */
	public static void sendChargeStart() {
		final int handId = ballSportsClientHand();
		BallSportsServices.PLATFORM.sendToServer(ACTION_CHANNEL, buf -> {
			buf.writeByte(ACTION_CHARGE);
			buf.writeFloat(0.0F);
			buf.writeFloat(0.0F);
			buf.writeByte((byte) handId);
		});
	}

	/** 自动/手动正反手模式开关。 */
	public static void sendHandMode(boolean autoHand) {
		final int handId = ballSportsClientHand();
		BallSportsServices.PLATFORM.sendToServer(ACTION_CHANNEL, buf -> {
			buf.writeByte(ACTION_HAND_MODE);
			buf.writeFloat(autoHand ? 1.0F : 0.0F);
			buf.writeFloat(0.0F);
			buf.writeByte((byte) handId);
		});
	}

	/** 激活必杀模式。 */
	public static void sendSmashActivate() {
		final int handId = ballSportsClientHand();
		BallSportsServices.PLATFORM.sendToServer(ACTION_CHANNEL, buf -> {
			buf.writeByte(ACTION_SMASH_ACTIVATE);
			buf.writeFloat(0.0F);
			buf.writeFloat(0.0F);
			buf.writeByte((byte) handId);
		});
	}

	/** 同步客户端设置菜单选项到服务端。 */
	public static void sendPlayerSettings(boolean serveMode, boolean autoHand, boolean autoTilt,
										  boolean autoSide, boolean autoPower, int paddleSpeedLevel,
										  boolean showStaminaHud, int badmintonSpeedLevel) {
		final int clampedSpeed = Math.max(0, Math.min(4, paddleSpeedLevel));
		final int clampedBadmintonSpeed = Math.max(0, Math.min(10, badmintonSpeedLevel));
		BallSportsServices.PLATFORM.sendToServer(SETTINGS_CHANNEL, buf -> {
			buf.writeBoolean(serveMode);
			buf.writeBoolean(autoHand);
			buf.writeBoolean(autoTilt);
			buf.writeBoolean(autoSide);
			buf.writeBoolean(autoPower);
			buf.writeVarInt(clampedSpeed);
			buf.writeBoolean(showStaminaHud);
			buf.writeVarInt(clampedBadmintonSpeed);
		});
	}

	/** 客户端同步羽毛球持拍待发就绪、正反手发球式与右键/左键蓄力状态给服务端及周围玩家。 */
	public static void sendBadmintonPose(byte holdState, boolean backhandServe, float chargeRatio) {
		final float clampedCharge = MathHelper.clamp(chargeRatio, 0.0F, 1.0F);
		BallSportsServices.PLATFORM.sendToServer(ACTION_CHANNEL, buf -> {
			buf.writeByte(ACTION_BADMINTON_STATE);
			buf.writeFloat(clampedCharge);
			buf.writeFloat(backhandServe ? 1.0F : 0.0F);
			buf.writeByte(holdState);
		});
	}

	/** 客户端发送羽毛球挥拍（短按档位/长按蓄力 + 左右键 + 空中跳杀）。 */
	public static void sendBadmintonSwing(double power, boolean rightButton, boolean airborne) {
		BallSportsServices.PLATFORM.sendToServer(BADMINTON_SWING_CHANNEL, buf -> {
			buf.writeFloat((float) power);
			buf.writeBoolean(rightButton);
			buf.writeBoolean(airborne);
		});
	}

	/** 客户端发送羽毛球双模式发球（反手/正手 + 连续蓄力或回落档位）。 */
	public static void sendBadmintonServe(boolean backhandStyle, boolean useChargePower,
										  float chargePower, int fallbackTier) {
		final float clampedPower = MathHelper.clamp(chargePower, 0.05F, 1.0F);
		final int clampedTier = MathHelper.clamp(fallbackTier, 1, 9);
		BallSportsServices.PLATFORM.sendToServer(BADMINTON_SERVE_CHANNEL, buf -> {
			buf.writeBoolean(backhandStyle);
			buf.writeBoolean(useChargePower);
			buf.writeFloat(clampedPower);
			buf.writeVarInt(clampedTier);
		});
	}

	/** 小工具：取当前客户端手型序号（避免在发送方法里散落客户端状态引用）。 */
	private static int ballSportsClientHand() {
		return com.whale.ballsports.core.client.BallSportsClientState.hand().ordinal();
	}

	// ==================================================================
	// 服务端 → 客户端
	// ==================================================================

	/** 服务端：把一个玩家的持拍状态发给指定接收者。 */
	public static void sendPaddlePose(ServerPlayerEntity receiver, ServerPlayerEntity owner,
									  PaddlePoseTracker.State state) {
		if (!BallSportsServices.PLATFORM.canSendToPlayer(receiver, POSE_CHANNEL)) {
			return;
		}
		BallSportsServices.PLATFORM.sendToPlayer(receiver, POSE_CHANNEL, buf -> {
			buf.writeUuid(owner.getUuid());
			buf.writeFloat(state.tilt);
			buf.writeFloat(state.sideTilt);
			buf.writeByte((byte) state.hand.ordinal());
			buf.writeFloat(state.swingPower);
			buf.writeBoolean(state.autoHand);
			buf.writeByte((byte) state.lastStroke.ordinal());
			buf.writeFloat(state.smashMeter);
			buf.writeBoolean(state.smashActive);
			buf.writeFloat(state.stamina);
			buf.writeBoolean(state.staminaActive);
			buf.writeByte(state.badmintonHoldState);
			buf.writeBoolean(state.badmintonServeBackhand);
			buf.writeFloat(state.badmintonHoldCharge);
			buf.writeVarInt(state.swingDurationTicks);
		});
	}

	/** 服务端：把羽毛球的最新位置 / 速度 / 扣杀标记与修订号推给所有能看到它的玩家。 */
	public static void broadcastShuttleMotion(ShuttlecockEntity shuttle) {
		if (!(shuttle.getWorld() instanceof ServerWorld)) {
			return;
		}
		final ServerWorld serverWorld = (ServerWorld) shuttle.getWorld();
		final int shuttleId = shuttle.getId();
		final Vec3d pos = shuttle.getPos();
		final Vec3d vel = shuttle.getPhysicsVelocity();
		final boolean smashShot = shuttle.isSmashShot();
		final int revision = shuttle.getMotionRevision();

		java.util.Set<ServerPlayerEntity> receivers = new java.util.HashSet<>(
				BallSportsServices.PLATFORM.trackingPlayers(shuttle));
		UUID owner = shuttle.getOwnerUuid();
		if (owner != null) {
			ServerPlayerEntity ownerPlayer = serverWorld.getServer().getPlayerManager().getPlayer(owner);
			if (ownerPlayer != null) {
				receivers.add(ownerPlayer);
			}
		}

		for (ServerPlayerEntity player : receivers) {
			BallSportsServices.PLATFORM.sendToPlayer(player, SHUTTLE_MOTION_CHANNEL, buf -> {
				buf.writeVarInt(shuttleId);
				buf.writeDouble(pos.x);
				buf.writeDouble(pos.y);
				buf.writeDouble(pos.z);
				buf.writeDouble(vel.x);
				buf.writeDouble(vel.y);
				buf.writeDouble(vel.z);
				buf.writeBoolean(smashShot);
				buf.writeVarInt(revision);
			});
		}
	}

	public static void broadcastShuttleMotionIfPeriodic(ShuttlecockEntity shuttle) {
		if (!(shuttle.getWorld() instanceof ServerWorld) || shuttle.isPointEnded() || shuttle.isReturning()) {
			return;
		}
		if (shuttle.age % MOTION_RESYNC_TICKS != 0) {
			return;
		}
		broadcastShuttleMotion(shuttle);
	}

	/** 服务端：把球的最新位置 / 速度 / 自旋 / 必杀标记与修订号原子推给所有能看到它的玩家。 */
	public static void broadcastBallMotion(PingPongBallEntity ball) {
		if (!(ball.getWorld() instanceof ServerWorld)) {
			return;
		}
		final ServerWorld serverWorld = (ServerWorld) ball.getWorld();
		final int ballId = ball.getId();
		final Vec3d pos = ball.getPos();
		final Vec3d velocity = ball.getVelocity();
		final Vec3d spin = ball.getSpin();
		final boolean smashShot = ball.isSmashShot();
		final int revision = ball.getMotionRevision();

		java.util.Set<ServerPlayerEntity> receivers = new java.util.HashSet<>(
				BallSportsServices.PLATFORM.trackingPlayers(ball));
		UUID owner = ball.getOwnerUuid();
		if (owner != null) {
			ServerPlayerEntity ownerPlayer = serverWorld.getServer().getPlayerManager().getPlayer(owner);
			if (ownerPlayer != null) {
				receivers.add(ownerPlayer);
			}
		}

		for (ServerPlayerEntity player : receivers) {
			BallSportsServices.PLATFORM.sendToPlayer(player, MOTION_CHANNEL, buf -> {
				buf.writeVarInt(ballId);
				buf.writeDouble(pos.x);
				buf.writeDouble(pos.y);
				buf.writeDouble(pos.z);
				buf.writeDouble(velocity.x);
				buf.writeDouble(velocity.y);
				buf.writeDouble(velocity.z);
				buf.writeFloat((float) spin.x);
				buf.writeFloat((float) spin.y);
				buf.writeFloat((float) spin.z);
				buf.writeBoolean(smashShot);
				buf.writeVarInt(revision);
			});
		}
	}

	/**
	 * 服务端每 tick 的「按需同步」：只在球的自旋够大、而且离上次同步够久时才发。
	 *
	 * 【为什么要这个】原来只在**击球那一瞬间**发一次 ball_motion，于是客户端两次包之间
	 * 只能靠原版位置包插值 —— 那里面没有马格努斯加速度，屏幕上就是一条直线，
	 * 只有击球那一下"动一下"（用户原话：「侧旋只有击球的那一下能向侧面动一下」）。
	 * 现在自旋球每 {@link #MOTION_RESYNC_TICKS} tick 补一次权威速度与自旋，
	 * 客户端的预测积分就不会漂太久；自旋很小时完全不发包，几乎不增加带宽。
	 */
	public static void syncBallMotionIfNeeded(PingPongBallEntity ball) {
		if (!(ball.getWorld() instanceof ServerWorld)) {
			return;
		}
		if (ball.isPointEnded() || ball.isReturning()) {
			return;
		}
		Vec3d spin = ball.getSpin();
		if (spin.lengthSquared() < MOTION_SYNC_MIN_SPIN_SQ) {
			return;
		}
		if (ball.age % MOTION_RESYNC_TICKS != 0) {
			return;
		}
		broadcastBallMotion(ball);
	}

	/** 自旋大于这个值时才开始按需补包（半速自旋就够明显了） */
	private static final double MOTION_SYNC_MIN_SPIN_SQ = 0.25;
	/** 补包间隔（tick）：2 tick 一次 ≈ 每秒 10 个包，一局里最多也就几十个球 */
	private static final int MOTION_RESYNC_TICKS = 2;

	// ==================================================================
	// 服务端逻辑
	// ==================================================================

	private static void handleAction(ServerPlayerEntity player, byte action, float a, float b, byte handId) {
		if (player.isRemoved() || player.isSpectator()) {
			return;
		}
		PaddlePoseTracker.State state = PaddlePoseTracker.get(player);

		// 【Java 8 兼容】传统 switch 语句（原来是箭头式 case，Java 14+）
		switch (action) {
			case ACTION_POSE:
				// 校验：必须真的拿着球拍（客户端可以伪造包，服务端说了算）
				if (!(player.getMainHandStack().getItem() instanceof PingPongPaddleItem)) {
					return;
				}
				state.hand = PlayerHand.byId(handId);
				state.tilt = clampPose(a);
				state.sideTilt = clampPose(b);
				state.swingPower = 0.0F;
				PaddlePoseTracker.broadcast(player.getServer(), player, true);
				break;
			case ACTION_SWING:
				swing(player, a, Math.round(b), handId, state);
				break;
			case ACTION_CHARGE:
				state.swingPower = 0.0F;
				break;
			case ACTION_HAND_MODE:
				state.autoHand = a > 0.5F;
				PaddlePoseTracker.broadcast(player.getServer(), player, true);
				break;
			case ACTION_SMASH_ACTIVATE:
				if (state.smashMeter >= 0.999F && !state.smashActive) {
					state.smashActive = true;
					player.getWorld().playSound(null, player.getX(), player.getY(), player.getZ(),
							net.minecraft.sound.SoundEvents.ENTITY_PLAYER_LEVELUP,
							net.minecraft.sound.SoundCategory.PLAYERS, 0.55F, 1.65F);
					PaddlePoseTracker.broadcast(player.getServer(), player, true);
				}
				break;
			case ACTION_BADMINTON_STATE:
				boolean holdingBadminton = player.getMainHandStack().getItem() instanceof BadmintonRacketItem;
				byte nextHold = holdingBadminton ? (byte) Math.max(0, Math.min(4, handId)) : 0;
				state.badmintonHoldState = nextHold;
				state.badmintonServeBackhand = b > 0.5F;
				state.badmintonHoldCharge = nextHold == 0 ? 0.0F : Math.max(0.0F, Math.min(1.0F, a));
				state.swingPower = 0.0F;
				PaddlePoseTracker.broadcast(player.getServer(), player, false);
				break;
			default:
				break;
		}
	}

	/** 处理一次挥拍：校验 → 找球 → 算物理 → 播放动画。 */
	private static void swing(ServerPlayerEntity player, float charge, int strafeDir, byte handId,
							  PaddlePoseTracker.State state) {
		// 校验 1：必须真的拿着球拍
		if (!(player.getMainHandStack().getItem() instanceof PingPongPaddleItem)) {
			return;
		}
		// 校验 2：挥拍频率限流
		long now = player.getWorld().getTime();
		Long last = LAST_SWING.get(player.getUuid());
		if (last != null && now - last < SWING_COOLDOWN_TICKS) {
			return;
		}
		LAST_SWING.put(player.getUuid(), now);

		com.whale.ballsports.core.match.ScoreboardBlockEntity matchBoard =
				com.whale.ballsports.core.match.ScoreboardMatchRegistry.findActiveMatchNear(player.getWorld(), player.getPos());
		boolean restricted = matchBoard != null && matchBoard.isParticipant(player.getUuid());
		boolean effAutoHand = state.autoHand && state.prefAutoHand && (!restricted || matchBoard.isAllowAutoHand());
		boolean effAutoTilt = state.autoHand && state.prefAutoTilt && (!restricted || matchBoard.isAllowAutoTilt());
		boolean effAutoSide = state.autoHand && state.prefAutoSide && (!restricted || matchBoard.isAllowAutoSide());
		boolean effAutoPower = state.autoHand && state.prefAutoPower && (!restricted || matchBoard.isAllowAutoPower());

		PlayerHand hand = PlayerHand.byId(handId & 0x7F);
		if (effAutoHand) {
			hand = TableGeometry.detectAutoHand(player.getWorld(), player, hand);
			state.hand = hand;
		} else if (hand != state.hand) {
			hand = state.hand;
		}

		// 哪个键 = 哪一类击球（需求 17/20b）：
		//   左键：蓄力大 → 拉弧圈；否则 → 攻球
		//   右键：蓄力 ≥ 57% → 削球；否则 → 搓球
		boolean rightButton = (handId & 0x80) != 0;
		float power = clampPose(charge);
		StrokeType stroke = StrokeType.select(hand == PlayerHand.BACKHAND, rightButton, power);

		// 击球点：**跟着动作里球拍的实际位置**（用户第 4 条反馈：「点位要跟着动画里球拍的位置更改，
		// 不要固定在一个地方」）。
		//
		// 【为什么不再用固定偏移】以前判定点是 TableGeometry.paddlePoint 的一组写死偏移
		// （前 0.55 / 侧 ±0.38 / 上 0.45），而动画早就把手臂摆到别处了 —— 于是"看到的拍子"
		// 与"判定的拍子"分家，玩家会觉得"明明够到了却没打到"。
		// 现在判定点由 util/ArmPose 按「击球类型 + 力度 + 手型」算出手臂姿态后再取球拍中心，
		// 与客户端摆动画用的是**同一个函数**，两边天然对齐。
		//
		// 判定相位取「**击球中段**」而不是"蓄力结束那一刻"。
		//
		// 【2026-09-22 用户报「感觉击球点有点问题或者是太小了，根本打不到球」】
		// 原来传的是 (windup = power*0.35, forward = 0.65 + 0.35*power)：那套参数描述的是
		// **蓄力刚结束、还没挥出去**的姿态。用 tools/paddle_point_check.js 对照：
		// 蓄满力时球拍在身前 +0.25 格（正手）/ +0.42（反手），而真正挥出去时在 +0.70/+0.73 ——
		// 判定点比"玩家看到的拍子"落后约 0.3 格，1.15 格容差下就是"明明碰到却没打到"。
		// 现在固定用 (0.2, 0.8)：对应球拍已经挥到身前的击球时刻，与客户端动画的中段对齐。
		Vec3d eyePos = player.getEyePos();
		Vec3d look = player.getRotationVec(1.0F);
		Vec3d outward = TableGeometry.outward(player.getWorld(), player.getPos());
		Vec3d toward = outward.lengthSquared() < 1.0e-8 ? new Vec3d(look.x, 0.0, look.z).normalize() : outward.multiply(-1.0);
		boolean playerInTable = TableGeometry.inTable(player.getWorld(), player.getPos());
		ArmPose.Angles paddlePose = ArmPose.anglesFor(stroke, hand == PlayerHand.FOREHAND,
				0.2, 0.8, 0.0);
		Vec3d paddlePos = ArmPose.paddleWorld(eyePos, look, outward, paddlePose,
				hand == PlayerHand.FOREHAND);
		Vec3d inTableReachPos = paddlePos.add(toward.multiply(0.55));
		Vec3d chestCenter = player.getPos().add(0.0, player.getStandingEyeHeight() * 0.72, 0.0);
		Vec3d waistCenter = player.getPos().add(0.0, player.getStandingEyeHeight() * 0.44, 0.0);

		Box searchBox = Box.from(paddlePos).expand(IN_TABLE_HIT_REACH + 0.8);
		PingPongBallEntity target = null;
		double bestHitDist = Double.MAX_VALUE;
		double targetCoreLimit = CORE_HIT_DISTANCE;
		double targetReachLimit = HIT_REACH;
		Vec3d faceNormal = paddlePos.subtract(eyePos);
		if (faceNormal.lengthSquared() > 1.0e-6) {
			faceNormal = faceNormal.normalize();
		} else {
			faceNormal = look;
		}
		net.minecraft.util.math.BlockPos nearTable = TableGeometry.findTable(player.getWorld(), player.getPos());
		Vec3d tableCenter = nearTable != null ? TableGeometry.centerOf(player.getWorld(), nearTable) : Vec3d.ZERO;
		for (PingPongBallEntity ball : player.getWorld()
				.getEntitiesByClass(PingPongBallEntity.class, searchBox, ball -> true)) {
			Vec3d ballCenter = ball.getBoundingBox().getCenter();
			Vec3d prevBallCenter = ballCenter.subtract(ball.getPhysicsVelocity());
			boolean ballOverTable = nearTable != null
					&& TableGeometry.distanceOutsideTable(tableCenter,
							!player.getWorld().getBlockState(nearTable).isOf(com.whale.ballsports.core.registry.ModBlocks.PINGPONG_TABLE)
									|| player.getWorld().getBlockState(nearTable).get(com.whale.ballsports.sport.pingpong.block.PingPongTableBlock.ALONG_X),
							ballCenter) <= 0.35
					&& ballCenter.y >= tableCenter.y - 0.10
					&& ballCenter.y <= tableCenter.y + 1.45;
			boolean useInTableReach = playerInTable && ballOverTable;
			double localReach = useInTableReach ? IN_TABLE_HIT_REACH : HIT_REACH;
			double localCore = useInTableReach ? IN_TABLE_CORE_DISTANCE : CORE_HIT_DISTANCE;

			double dPaddle = TableGeometry.distToSegment(paddlePos, prevBallCenter, ballCenter);
			double dChest = TableGeometry.distToSegment(chestCenter, prevBallCenter, ballCenter);
			double dWaist = TableGeometry.distToSegment(waistCenter, prevBallCenter, ballCenter);
			double reachDist = Math.min(dPaddle, Math.min(dChest, dWaist));
			if (useInTableReach) {
				reachDist = Math.min(reachDist, TableGeometry.distToSegment(inTableReachPos, prevBallCenter, ballCenter));
			}
			boolean visible = hasLineOfSight(player, ballCenter)
					|| hasLineOfSight(player, ballCenter.add(0.0, 0.18, 0.0))
					|| hasLineOfSight(player, ballCenter.add(0.0, 0.42, 0.0));
			if (reachDist > localReach || !visible) {
				continue;
			}
			double alongFace = ballCenter.subtract(paddlePos).dotProduct(faceNormal);
			if (alongFace < -0.45) {
				continue;
			}
			if (reachDist < bestHitDist) {
				bestHitDist = reachDist;
				target = ball;
				targetCoreLimit = localCore;
				targetReachLimit = localReach;
			}
		}

		// 动作**无条件播放**（需求 20a：碰不到球也要做动作），只有球是否响应不同。
		state.badmintonHoldState = 0;
		state.badmintonHoldCharge = 0.0F;
		state.lastStroke = stroke;
		state.swingUntil = now + 8;
		state.swingDurationTicks = PINGPONG_SWING_TICKS;
		state.swingPower = 0.35F + 0.65F * power;
		player.swingHand(Hand.MAIN_HAND);

		boolean hitConnected = false;
		if (target != null) {
			TableGeometry.SpatialContext ctx = TableGeometry.captureContext(player.getWorld(), player, target);
			boolean wasServe = ctx.isServe;
			boolean useSmash = state.smashActive && !wasServe;
			double effectiveTilt = state.tilt;
			double effectiveSide = state.sideTilt;
			double effectivePower = power;
			if (state.autoHand && !wasServe && (effAutoTilt || effAutoSide || effAutoPower)) {
				TableGeometry.AutoAimResult aim = TableGeometry.solveAutoAim(
						ctx, stroke, power, state.tilt, state.sideTilt, strafeDir,
						effAutoTilt, effAutoSide, effAutoPower, 1.0);
				effectiveTilt = aim.tilt;
				effectiveSide = aim.sideTilt;
				effectivePower = aim.power;
				if (useSmash && effAutoTilt) {
					// 必杀模式自动模式下适当回拉过平倾角并配合强上旋压制，避免直接下网
					effectiveTilt = Math.max(-0.15, Math.min(0.30, effectiveTilt));
				}
			}
			if (bestHitDist <= targetCoreLimit || useSmash) {
				hitConnected = target.hitByPaddle(player, effectiveTilt, effectiveSide, effectivePower,
						hand, stroke, ctx, 1.0, state.serveMode, useSmash, effAutoTilt);
			} else {
				// 超出精准区但在最大伸手范围内：仍有概率击中并兜底上台
				double tRatio = (bestHitDist - targetCoreLimit) / Math.max(0.1, targetReachLimit - targetCoreLimit);
				double hitProb = Math.max(0.55, 0.90 - 0.30 * tRatio);
				if (player.getRandom().nextDouble() < hitProb) {
					hitConnected = target.hitRandomOnTable(player, effectivePower, hand, stroke, ctx);
				}
			}
			if (hitConnected) {
				if (useSmash) {
					state.smashActive = false;
					state.smashMeter = 0.0F;
				} else {
					// 必杀累积速度提升为原 50% 档的两倍（单回合多拍即可充能满）
					float gain = wasServe ? 0.08F : (0.12F + 0.28F * (float) effectivePower);
					state.smashMeter = Math.min(1.0F, state.smashMeter + gain);
				}
			}
		}

		if (hitConnected) {
			state.lastPingPongWhiffTick = -1000L;
		} else {
			state.lastPingPongWhiffTick = now;
		}
		PaddlePoseTracker.broadcast(player.getServer(), player, true);
		if (!hitConnected) {
			// 空挥：只有声音
			player.getWorld().playSound(null, player.getX(), player.getY(), player.getZ(),
					net.minecraft.sound.SoundEvents.ENTITY_PLAYER_ATTACK_WEAK,
					net.minecraft.sound.SoundCategory.PLAYERS, 0.25F, 1.8F);
		}
	}

	private static float clampPose(float value) {
		if (Float.isNaN(value)) {
			return 0.0F;
		}
		return Math.max(-1.0F, Math.min(1.0F, value));
	}

	/**
	 * 眼睛到球心之间有没有被实心碰撞箱挡住（使用精确 VoxelShape 射线检测，
	 * 避免把球台上方的空气误判为球台方块碰撞箱）。
	 */
	private static boolean hasLineOfSight(ServerPlayerEntity player, Vec3d ballCenter) {
		net.minecraft.util.hit.BlockHitResult hit = player.getWorld().raycast(
				new net.minecraft.world.RaycastContext(
						player.getEyePos(), ballCenter,
						net.minecraft.world.RaycastContext.ShapeType.COLLIDER,
						net.minecraft.world.RaycastContext.FluidHandling.NONE,
						player));
		return hit.getType() == net.minecraft.util.hit.HitResult.Type.MISS;
	}

	// ==================================================================
	// 客户端应用下行数据
	// ==================================================================

	private static void handleBadmintonSwing(ServerPlayerEntity player, float charge, boolean rightButton, boolean airborne) {
		if (player.isRemoved() || player.isSpectator()) {
			return;
		}
		if (!(player.getMainHandStack().getItem() instanceof BadmintonRacketItem)) {
			return;
		}
		long now = player.getWorld().getTime();
		Long last = LAST_SWING.get(player.getUuid());
		if (last != null && now - last < SWING_COOLDOWN_TICKS) {
			return;
		}
		LAST_SWING.put(player.getUuid(), now);

		PaddlePoseTracker.State state = PaddlePoseTracker.get(player);
		double power = Math.max(0.12, Math.min(1.0, Double.isNaN(charge) ? 0.55 : charge));
		boolean actualAirborne = airborne || !player.isOnGround();
		StrokeType animStroke = rightButton
				? StrokeType.PUSH_FOREHAND
				: ((actualAirborne && power >= 0.55) || power >= 0.88
				? StrokeType.CHOP_FOREHAND
				: (power >= 0.62 ? StrokeType.LOOP_FOREHAND : StrokeType.DRIVE_FOREHAND));

		Vec3d eyePos = player.getEyePos();
		Vec3d look = player.getRotationVec(1.0F).normalize();
		Vec3d flatLook = new Vec3d(look.x, 0.0, look.z);
		if (flatLook.lengthSquared() < 1.0e-6) {
			double yawRad = Math.toRadians(player.getYaw());
			flatLook = new Vec3d(-Math.sin(yawRad), 0.0, Math.cos(yawRad));
		} else {
			flatLook = flatLook.normalize();
		}
		Vec3d reachCenter = eyePos.add(look.multiply(1.05));
		Box searchBox = Box.of(reachCenter, 7.2, 6.8, 7.2);
		double maxReach = actualAirborne ? 3.25 : 2.65;

		ShuttlecockEntity target = null;
		double bestDist = Double.MAX_VALUE;
		for (ShuttlecockEntity shuttle : player.getWorld().getEntitiesByClass(
				ShuttlecockEntity.class, searchBox, ShuttlecockEntity::canBeHitNow)) {
			Vec3d prev = new Vec3d(shuttle.prevX, shuttle.prevY, shuttle.prevZ).add(0.0, 0.12, 0.0);
			Vec3d cur = shuttle.getPos().add(0.0, 0.12, 0.0);
			Vec3d closestReach = TableGeometry.closestPointOnSegment(reachCenter, prev, cur);
			Vec3d closestEye = TableGeometry.closestPointOnSegment(eyePos, prev, cur);
			double dReach = reachCenter.distanceTo(closestReach);
			double dEye = eyePos.distanceTo(closestEye);
			double d = Math.min(dReach, dEye);
			Vec3d closest = dReach <= dEye ? closestReach : closestEye;
			double alongForward = (closest.x - eyePos.x) * flatLook.x + (closest.z - eyePos.z) * flatLook.z;
			double behindLimit = closest.y > eyePos.y + 0.30 ? -0.85 : -0.55;
			if (alongForward < behindLimit) {
				continue;
			}
			if (d <= maxReach && hasLineOfSight(player, cur) && d < bestDist) {
				bestDist = d;
				target = shuttle;
			}
		}

		state.hand = PlayerHand.FOREHAND;
		state.badmintonHoldState = 0;
		state.badmintonHoldCharge = 0.0F;
		state.lastStroke = animStroke;
		state.swingUntil = now + 8;
		state.swingDurationTicks = animStroke == StrokeType.CHOP_FOREHAND
				? BADMINTON_SMASH_ANIM_TICKS
				: (animStroke == StrokeType.PUSH_FOREHAND ? BADMINTON_SCOOP_ANIM_TICKS : BADMINTON_CLEAR_ANIM_TICKS);
		state.swingPower = 0.40F + 0.60F * (float) power;
		player.swingHand(Hand.MAIN_HAND);

		boolean hitOk = false;
		if (target != null) {
			boolean wasServe = target.isAwaitingServe();
			boolean assist = state.prefAutoPower || state.prefAutoTilt;
			double stamMul = state.staminaActive ? MatchStamina.shotSpeedMultiplier(state.stamina) : 1.0;
			boolean smashBuff = state.smashActive && !wasServe;
			BadmintonCourtGeometry.SolvedShot solved = BadmintonCourtGeometry.solvePlayerShot(
					player.getWorld(), target.getPos().add(0.0, 0.12, 0.0), player.getPos(), look,
					player.getYaw(), player.getPitch(),
					power, rightButton, actualAirborne, assist, smashBuff, stamMul);
			hitOk = target.hitByRacket(player, solved.velocity, power, solved.smash, solved.jumpSmash);
			if (hitOk) {
				if (smashBuff) {
					state.smashActive = false;
					state.smashMeter = 0.0F;
				} else {
					float gain = wasServe ? 0.08F : (0.12F + 0.25F * (float) power);
					state.smashMeter = Math.min(1.0F, state.smashMeter + gain);
				}
			}
		}
		if (hitOk) {
			state.lastBadmintonWhiffTick = -1000L;
		} else {
			state.lastBadmintonWhiffTick = now;
		}
		PaddlePoseTracker.broadcast(player.getServer(), player, true);
		if (!hitOk) {
			player.getWorld().playSound(null, player.getX(), player.getY(), player.getZ(),
					net.minecraft.sound.SoundEvents.ENTITY_PLAYER_ATTACK_WEAK,
					net.minecraft.sound.SoundCategory.PLAYERS, 0.25F, 1.9F);
		}
	}

	/** 玩家双模式羽毛球发球（反手/正手 + 连续蓄力或档位）：先同步播放对应动作，约 4 tick 放球瞬间出球。 */
	private static void handleBadmintonServe(ServerPlayerEntity player, boolean backhandStyle,
											 boolean useChargePower, float chargePower, int fallbackTier) {
		if (player.isRemoved() || player.isSpectator()) {
			return;
		}
		if (!(player.getMainHandStack().getItem() instanceof BadmintonRacketItem)
				|| !player.getOffHandStack().isOf(com.whale.ballsports.core.registry.ModItems.SHUTTLECOCK)) {
			return;
		}
		if (com.whale.ballsports.sport.badminton.item.ShuttlecockItem.hasLiveRallyShuttleNear(
				player.getWorld(), player.getPos())) {
			return;
		}
		BadmintonCourtGeometry.CourtSpec spec = BadmintonCourtGeometry.findCourtSpec(player.getWorld(), player.getPos());
		Vec3d ref = spec != null ? spec.center : player.getPos();
		if (!ScoreboardMatchRegistry.checkServeAllowed(player, ref)) {
			return;
		}
		com.whale.ballsports.core.match.ScoreboardBlockEntity board =
				ScoreboardMatchRegistry.findActiveMatchNear(player.getWorld(), ref);
		if (board != null && com.whale.ballsports.sport.badminton.item.ShuttlecockItem.hasActiveMatchShuttle(
				player.getWorld(), spec, player.getPos())) {
			return;
		}

		PaddlePoseTracker.State state = PaddlePoseTracker.get(player);
		if (state.pendingBadmintonServeTicks > 0) {
			return;
		}
		long now = player.getWorld().getTime();
		int clampedTier = MathHelper.clamp(fallbackTier, 1, 9);
		float clampedPower = MathHelper.clamp(chargePower, 0.05F, 1.0F);
		double visualPwr = useChargePower
				? clampedPower
				: com.whale.ballsports.sport.badminton.physics.BadmintonPhysics.powerForTier(clampedTier);
		state.hand = PlayerHand.FOREHAND;
		state.badmintonServeBackhand = backhandStyle;
		state.badmintonHoldState = 0;
		state.badmintonHoldCharge = 0.0F;
		state.lastStroke = backhandStyle
				? StrokeType.BADMINTON_SERVE_BACKHAND
				: StrokeType.BADMINTON_SERVE_FOREHAND;
		state.swingUntil = now + BADMINTON_SERVE_ANIM_TICKS;
		state.swingDurationTicks = BADMINTON_SERVE_ANIM_TICKS;
		state.swingPower = 0.40F + 0.60F * (float) visualPwr;
		state.pendingBadmintonServeTicks = 4;
		state.pendingBadmintonServeBackhand = backhandStyle;
		state.pendingBadmintonServeUseCharge = useChargePower;
		state.pendingBadmintonServePower = clampedPower;
		state.pendingBadmintonServeTier = clampedTier;
		PaddlePoseTracker.broadcast(player.getServer(), player, true);
	}

	private static void applyPose(UUID uuid, float tilt, float sideTilt, PlayerHand hand,
								  float swingPower, boolean autoHand, StrokeType stroke,
								  float smashMeter, boolean smashActive,
								  float stamina, boolean staminaActive,
								  byte badmintonHoldState, boolean badmintonServeBackhand,
								  float badmintonHoldCharge, int swingDurationTicks) {
		com.whale.ballsports.core.client.PaddlePoseCache.update(
				uuid, tilt, sideTilt, hand, swingPower, autoHand, stroke,
				badmintonHoldState, badmintonServeBackhand, badmintonHoldCharge, swingDurationTicks);

		net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
		if (client.player != null && client.player.getUuid().equals(uuid)) {
			if (autoHand && swingPower > 0.0F) {
				com.whale.ballsports.core.client.BallSportsClientState.applyServerAutoHand(hand);
			}
			// 自己：服务端已确认，清掉 dirty 标记，避免每 tick 重复发包
			com.whale.ballsports.core.client.BallSportsClientState.markSynced(tilt, sideTilt, hand);
			com.whale.ballsports.core.client.BallSportsClientState.updateSmashState(smashMeter, smashActive);
			com.whale.ballsports.core.client.BallSportsClientState.updateStaminaState(stamina, staminaActive);
		}
	}

	private static void applyShuttleMotion(int entityId, double px, double py, double pz,
										   double vx, double vy, double vz,
										   boolean smashShot, int revision) {
		net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
		if (client.world == null) {
			return;
		}
		Entity entity = client.world.getEntityById(entityId);
		if (entity instanceof ShuttlecockEntity) {
			((ShuttlecockEntity) entity).applyAuthoritativeMotion(px, py, pz, vx, vy, vz, smashShot, revision);
		}
	}

	private static void applyMotion(int entityId, double px, double py, double pz,
									double vx, double vy, double vz,
									float sx, float sy, float sz,
									boolean smashShot, int revision) {
		net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
		if (client.world == null) {
			return;
		}
		Entity entity = client.world.getEntityById(entityId);
		if (entity instanceof PingPongBallEntity) {
			PingPongBallEntity ball = (PingPongBallEntity) entity;
			ball.applyAuthoritativeMotion(px, py, pz, vx, vy, vz, new Vec3d(sx, sy, sz), smashShot, revision);
		}
	}
}
