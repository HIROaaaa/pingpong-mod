package com.whale.ballsports.compat.maid.pingpong;

import com.whale.ballsports.compat.maid.MaidPingPongDifficulty;
import com.whale.ballsports.compat.maid.core.MotionProfile;

/**
 * 乒乓球女仆专属难度数值与移动策略表（已从通用 {@link MaidPingPongDifficulty} 解耦独立）。
 */
public final class PingPongMaidProfile {

	public static final MotionProfile MOTION_PROFILE = new MotionProfile(
			0.95, 0.50,
			1.65, 1.15,
			2.00, 4.00,
			1.05F, 0.68F,
			0.45, 0.18,
			2.0
	);

	/** 局间/局内换边绕台走廊路径点的显式停靠阈值（严禁沿用 0.95 空闲刹停阈值导致在台角提前卡停）。 */
	public static final double SIDE_SWITCH_WAYPOINT_STOP_DIST = 0.42;

	/** 双打/单打轮到己方发球时前往发球站位点的显式停靠阈值（防止 0.95 空闲阈值在左半区提前刹停锁死 myRight &lt; 0.22）。 */
	public static final double SERVE_SPOT_STOP_DIST = 0.35;

	public static final class TierParams {
		public final float moveSpeed;
		public final int reactionTicks;
		public final double ballSpeedMultiplier;
		public final double maxSideTilt;
		public final double minPower;
		public final double maxPower;
		public final double hitReach;
		public final double aimNoise;
		public final double missChance;
		public final double smashSpeedCap;

		public TierParams(float moveSpeed, int reactionTicks,
						  double ballSpeedMultiplier, double maxSideTilt,
						  double minPower, double maxPower, double hitReach,
						  double aimNoise, double missChance, double smashSpeedCap) {
			this.moveSpeed = moveSpeed;
			this.reactionTicks = reactionTicks;
			this.ballSpeedMultiplier = ballSpeedMultiplier;
			this.maxSideTilt = maxSideTilt;
			this.minPower = minPower;
			this.maxPower = maxPower;
			this.hitReach = hitReach;
			this.aimNoise = aimNoise;
			this.missChance = missChance;
			this.smashSpeedCap = smashSpeedCap;
		}
	}

	private static final TierParams EASY_PARAMS = new TierParams(
			0.28F, 18, 0.65, 0.00, 0.14, 0.28, 1.18, 0.42, 0.50, 0.85);
	private static final TierParams NORMAL_PARAMS = new TierParams(
			0.46F, 10, 0.84, 0.22, 0.30, 0.48, 1.48, 0.18, 0.18, 0.92);
	private static final TierParams HARD_PARAMS = new TierParams(
			0.68F, 3, 1.02, 0.65, 0.48, 0.72, 1.65, 0.06, 0.05, 0.975);
	private static final TierParams LUNATIC_PARAMS = new TierParams(
			0.92F, 0, 1.18, 1.00, 0.65, 0.95, 1.78, 0.01, 0.00, 1.55);
	private static final TierParams GODLIKE_PARAMS = new TierParams(
			1.32F, 0, 1.72, 1.25, 0.95, 1.00, 1.88, 0.00, 0.00, 1.85);

	private PingPongMaidProfile() {
	}

	public static TierParams of(MaidPingPongDifficulty diff) {
		if (diff == null) {
			return NORMAL_PARAMS;
		}
		switch (diff) {
			case EASY:
				return EASY_PARAMS;
			case NORMAL:
				return NORMAL_PARAMS;
			case HARD:
				return HARD_PARAMS;
			case LUNATIC:
				return LUNATIC_PARAMS;
			case GODLIKE:
			default:
				return GODLIKE_PARAMS;
		}
	}
}
