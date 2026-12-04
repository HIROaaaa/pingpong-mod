package com.whale.ballsports.core.server;

import com.whale.ballsports.core.platform.BallSportsServices;
import com.whale.ballsports.core.util.PlayerHand;
import com.whale.ballsports.core.util.StrokeType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 服务端权威的「玩家持拍状态」：手型 + 拍面角度。
 *
 * 【为什么服务端也要存一份】
 * 1. 击球判定要用手型：正手/反手的击球点不一样，服务端必须知道玩家现在用哪一面；
 * 2. 第三人称渲染要用手型和角度：客户端可以算自己的，但<b>别人</b>的拍子和挥拍动作
 *    只能靠服务端转发 —— 这正是用户报的「从别的视角看不出来球拍变动」的根因。
 *
 * 数据是「每玩家一格」的纯数值，不持有任何世界对象，客户端拿到的也是同一套广播值。
 */
public final class PaddlePoseTracker {

	/** 一个玩家的持拍状态 */
	public static final class State {
		public PlayerHand hand = PlayerHand.FOREHAND;
		public float tilt;
		public float sideTilt;
		/** 最近一次击球的类型（HUD 显示与第三人称动作都要用它） */
		public StrokeType lastStroke = StrokeType.DRIVE_FOREHAND;
		/** 挥拍动画结束时间（世界 tick），用于第三人称看到别人挥拍 */
		public long swingUntil;
		public float swingPower;
		public int swingDurationTicks = 6;
		public byte badmintonHoldState = 0;
		public boolean badmintonServeBackhand = true;
		public float badmintonHoldCharge = 0.0F;
		public boolean autoHand = true;
		/** 玩家个人设置：发球模式、自动模式子开关 */
		public boolean serveMode = true;
		public boolean prefAutoHand = true;
		public boolean prefAutoTilt = true;
		public boolean prefAutoSide = true;
		public boolean prefAutoPower = false;
		/** 持拍移速加成等级（0=关闭, 1/2/3/4 对应乒乓球拍速度倍率） */
		public int paddleSpeedLevel = 1;
		/** 羽毛球拍持拍移速等级（0=关闭, 1..10 对应 StatusEffects.SPEED 0..9 无粒子效果） */
		public int badmintonSpeedLevel = 2;
		public boolean appliedBadmintonSpeed = false;
		/** 必杀模式蓄力进度 (0.0~1.0) 与是否已激活 */
		public float smashMeter = 0.0F;
		public boolean smashActive = false;
		/** 比赛体力条 (0.0~100.0) 及活跃标记 */
		public float stamina = com.whale.ballsports.core.match.MatchStamina.MAX_STAMINA;
		public boolean staminaActive = false;
		public boolean showStaminaHud = true;
		public boolean wasSprinting = false;
		public boolean wasOnGround = true;
		public boolean hasPrevStaminaPos = false;
		public double prevStaminaX = 0.0D;
		public double prevStaminaZ = 0.0D;
		public int staminaRecoverDelayTicks = 0;
		public float lastSyncedStamina = com.whale.ballsports.core.match.MatchStamina.MAX_STAMINA;
		public boolean lastSyncedStaminaActive = false;
		/** 羽毛球专属发球延迟释放计时（约 4 tick 放球瞬间出球）。 */
		public int pendingBadmintonServeTicks = 0;
		public boolean pendingBadmintonServeBackhand = true;
		public boolean pendingBadmintonServeUseCharge = false;
		public float pendingBadmintonServePower = 0.5F;
		public int pendingBadmintonServeTier = 5;
		/** 玩家最近一次挥空时间（世界 tick），用于人机双打队友紧急兜底救球判定（击中后重置）。 */
		public long lastBadmintonWhiffTick = -1000L;
		public long lastPingPongWhiffTick = -1000L;

		public boolean isSwinging(long now) {
			return this.swingUntil > now;
		}
	}

	private static final Map<UUID, State> STATES = new HashMap<>();

	private PaddlePoseTracker() {
	}

	/** 取玩家状态，没有就建一个默认的（默认正手、拍面平整）。 */
	public static State get(ServerPlayerEntity player) {
		return STATES.computeIfAbsent(player.getUuid(), key -> new State());
	}

	public static State get(UUID uuid) {
		return STATES.get(uuid);
	}

	/** 玩家退出时清掉，避免 UUID 表无限增长。 */
	public static void forget(UUID uuid) {
		STATES.remove(uuid);
	}

	/**
	 * 把一个玩家的当前状态广播给所有能看到他的玩家（含被广播者自己能看到的其他人）。
	 *
	 * @param includeSelf true 时也发给玩家本人（重连/刚进服务器时用来对齐初始状态）
	 */
	public static void broadcast(MinecraftServer server, ServerPlayerEntity player, boolean includeSelf) {
		State state = get(player);
		for (ServerPlayerEntity receiver : BallSportsServices.PLATFORM.trackingPlayers(player)) {
			if (!includeSelf && receiver == player) {
				continue;
			}
			com.whale.ballsports.core.net.ModNetworking.sendPaddlePose(receiver, player, state);
		}
		if (includeSelf) {
			com.whale.ballsports.core.net.ModNetworking.sendPaddlePose(player, player, state);
		}
	}
}
