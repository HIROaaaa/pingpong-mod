package com.whale.ballsports.compat.maid.pingpong;

import com.whale.ballsports.compat.maid.core.MaidDoublesClaim;
import com.whale.ballsports.compat.maid.core.MaidDoublesClaim.ClaimDecision;
import com.whale.ballsports.compat.maid.core.MaidDoublesClaim.TeamBallClaim;

/**
 * 乒乓球双打让位计算与球权仲裁（独立切片）。
 */
public final class PingPongDoublesHelper {

	public static final double MIN_YIELD_SPACING = 1.65;

	private PingPongDoublesHelper() {
	}

	/**
	 * 乒乓球双打让位目标（table 局部坐标系 { targetU, targetW }）：
	 * 向非击球侧与后侧让出 >= 1.65 格通道，绝不挡在玩家身前或击球线路上。
	 */
	public static double[] computeYieldSpot(double playerU, double playerW, double ballW,
											double maidLaneSign, double halfAlong, double halfAcross) {
		double clearSign;
		if (Math.abs(ballW - playerW) > 0.35) {
			clearSign = ballW >= playerW ? -1.0 : 1.0;
		} else if (Math.abs(playerW) > 0.25) {
			clearSign = playerW >= 0.0 ? -1.0 : 1.0;
		} else {
			clearSign = maidLaneSign >= 0.0 ? 1.0 : -1.0;
		}
		double baseU = Math.max(halfAlong + 1.65, Math.min(halfAlong + 2.85, playerU + 0.90));
		double baseW = clearSign * (halfAcross + 0.42);
		double du = baseU - playerU;
		double dw = baseW - playerW;
		double dist = Math.hypot(du, dw);
		double maxU = halfAlong + 3.2;
		double maxW = halfAcross + 1.15;
		if (dist < MIN_YIELD_SPACING) {
			if (dist < 1.0e-4) {
				du = 1.0;
				dw = clearSign;
				dist = Math.hypot(du, dw);
			}
			double scale = (MIN_YIELD_SPACING + 0.15) / dist;
			baseU = MaidDoublesClaim.clamp(playerU + du * scale, halfAlong + 1.25, maxU);
			baseW = MaidDoublesClaim.clamp(playerW + dw * scale, -maxW, maxW);
			if (Math.hypot(baseU - playerU, baseW - playerW) < MIN_YIELD_SPACING) {
				baseW = MaidDoublesClaim.clamp(clearSign * maxW, -maxW, maxW);
				if (Math.hypot(baseU - playerU, baseW - playerW) < MIN_YIELD_SPACING) {
					baseU = Math.min(maxU + 0.5, Math.max(baseU, playerU + MIN_YIELD_SPACING));
				}
			}
		}
		return new double[]{baseU, baseW};
	}

	/** 乒乓球双打仲裁：严格轮击赛严格按合法下一击球手；自由双打按半台分工 + 紧急兜底。 */
	public static ClaimDecision decideClaim(boolean isStrictDoubles,
											boolean expectedHitterLocked,
											boolean maidIsExpectedHitter,
											double playerDist, double playerHorizSpeed,
											double playerSpeedTowardBall, boolean playerMovingTowardBall,
											int prevAwayTicks, boolean playerWhiffedRecently,
											boolean ballPastBehindPlayer,
											double maidDist, double hitW,
											double maidLaneSign, int ticksToIntercept,
											TeamBallClaim lockedClaim) {
		int nextAwayTicks = (playerSpeedTowardBall <= -0.04) ? (prevAwayTicks + 1) : 0;
		if (isStrictDoubles && expectedHitterLocked) {
			return maidIsExpectedHitter
					? new ClaimDecision(TeamBallClaim.MAID_CLAIM, nextAwayTicks, "strict_doubles_maid_turn")
					: new ClaimDecision(TeamBallClaim.PLAYER_CLAIM, nextAwayTicks, "strict_doubles_player_turn");
		}
		if (lockedClaim == TeamBallClaim.RESCUE_OVERRIDE) {
			return new ClaimDecision(TeamBallClaim.RESCUE_OVERRIDE, nextAwayTicks, "pp_rescue_locked");
		}
		boolean runningAway = (nextAwayTicks >= 2 && playerDist > 2.3)
				|| (playerDist > 2.8 && playerSpeedTowardBall <= -0.04);
		boolean stationaryFar = playerHorizSpeed < 0.025 && playerDist > 2.8;
		boolean lateCritical = ticksToIntercept <= 7 && playerDist > 2.45;
		boolean whiffOrPassed = playerWhiffedRecently || (ballPastBehindPlayer && playerDist > 1.5);
		if ((runningAway || stationaryFar || lateCritical || whiffOrPassed) && maidDist <= 6.5) {
			return new ClaimDecision(TeamBallClaim.RESCUE_OVERRIDE, nextAwayTicks, "pp_rescue_override");
		}
		if (lockedClaim == TeamBallClaim.MAID_CLAIM || lockedClaim == TeamBallClaim.PLAYER_CLAIM) {
			return new ClaimDecision(lockedClaim, nextAwayTicks,
					lockedClaim == TeamBallClaim.MAID_CLAIM ? "pp_locked_maid" : "pp_locked_player");
		}
		double laneProj = hitW * (maidLaneSign >= 0.0 ? 1.0 : -1.0);
		boolean inMaidHalf = laneProj > 0.22;
		boolean inPlayerHalf = laneProj < -0.22;
		if (inMaidHalf && playerDist > 1.85 && !playerMovingTowardBall) {
			return new ClaimDecision(TeamBallClaim.MAID_CLAIM, nextAwayTicks, "pp_maid_half");
		}
		if (inPlayerHalf && (playerDist <= 3.1 || playerMovingTowardBall)) {
			return new ClaimDecision(TeamBallClaim.PLAYER_CLAIM, nextAwayTicks, "pp_player_half");
		}
		if (playerMovingTowardBall && playerDist <= 3.2) {
			return new ClaimDecision(TeamBallClaim.PLAYER_CLAIM, nextAwayTicks, "pp_player_chasing");
		}
		if (maidDist + 0.85 < playerDist) {
			return new ClaimDecision(TeamBallClaim.MAID_CLAIM, nextAwayTicks, "pp_maid_closer");
		}
		return inMaidHalf
				? new ClaimDecision(TeamBallClaim.MAID_CLAIM, nextAwayTicks, "pp_maid_lane_fallback")
				: new ClaimDecision(TeamBallClaim.PLAYER_CLAIM, nextAwayTicks, "pp_player_lane_fallback");
	}
}
