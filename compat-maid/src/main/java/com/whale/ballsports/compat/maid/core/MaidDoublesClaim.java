package com.whale.ballsports.compat.maid.core;

/**
 * 人机双打通用的球权仲裁数据结构与矢量几何辅助工具（Java 8 兼容，严禁包含任何具体运动常数或类引用）。
 */
public final class MaidDoublesClaim {

	public enum TeamBallClaim {
		MAID_CLAIM,
		PLAYER_CLAIM,
		RESCUE_OVERRIDE
	}

	public static final class ClaimDecision {
		public final TeamBallClaim claim;
		public final int updatedAwayTicks;
		public final String reason;

		public ClaimDecision(TeamBallClaim claim, int updatedAwayTicks, String reason) {
			this.claim = claim;
			this.updatedAwayTicks = updatedAwayTicks;
			this.reason = reason;
		}

		public boolean canMaidChaseAndHit() {
			return this.claim == TeamBallClaim.MAID_CLAIM || this.claim == TeamBallClaim.RESCUE_OVERRIDE;
		}
	}

	private MaidDoublesClaim() {
	}

	public static double clamp(double val, double min, double max) {
		return val < min ? min : (val > max ? max : val);
	}

	/** 计算速度向量 (vx, vz) 在指向目标点 (tx, tz) 方向上的投影分量（格/tick）。 */
	public static double speedTowardTarget(double px, double pz, double vx, double vz, double tx, double tz) {
		double dx = tx - px;
		double dz = tz - pz;
		double dist = Math.hypot(dx, dz);
		if (dist < 1.0e-5) {
			return 0.0;
		}
		return (vx * dx + vz * dz) / dist;
	}

	/** 计算朝向向量 (lookX, lookZ) 与指向目标点 (tx, tz) 方向的余弦相似度 [-1, 1]。 */
	public static double facingDotTarget(double px, double pz, double lookX, double lookZ, double tx, double tz) {
		double dx = tx - px;
		double dz = tz - pz;
		double dLen = Math.hypot(dx, dz);
		double lLen = Math.hypot(lookX, lookZ);
		if (dLen < 1.0e-5 || lLen < 1.0e-5) {
			return 0.0;
		}
		return (lookX * dx + lookZ * dz) / (lLen * dLen);
	}

	/** 判断玩家是否正在主动迎球（朝目标速度 >= 0.06 格/tick，或身处 2.6 格内且面朝来球）。 */
	public static boolean isPlayerMovingTowardBall(double playerDist, double speedTowardBall, double facingDot) {
		return speedTowardBall >= 0.06 || (playerDist <= 2.60 && facingDot >= 0.35);
	}
}
