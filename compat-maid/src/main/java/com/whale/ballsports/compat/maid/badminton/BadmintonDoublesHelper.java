package com.whale.ballsports.compat.maid.badminton;

import com.whale.ballsports.compat.maid.core.MaidDoublesClaim;
import com.whale.ballsports.compat.maid.core.MaidDoublesClaim.ClaimDecision;
import com.whale.ballsports.compat.maid.core.MaidDoublesClaim.TeamBallClaim;

/**
 * 羽毛球双打（玩家 + 女仆 / 双女仆）互补站位与 BWF 接发球球权仲裁（100% 保持原参数与行为）。
 */
public final class BadmintonDoublesHelper {

	public static final double MIN_PARTNER_SPACING = 2.40;

	private BadmintonDoublesHelper() {
	}

	/**
	 * 羽毛球双打无球态 / 让球态动态互补布阵，返回 { targetU, targetW } 并严格保障与队友保持 >= 2.4 格间距。
	 */
	public static double[] computeComplementarySpot(double playerU, double playerW,
															 double defaultLaneSign,
															 double halfAlong, double halfAcrossDoubles) {
		double absU = Math.abs(playerU);
		double targetU;
		double targetW;
		if (absU < 5.2) {
			targetU = MaidDoublesClaim.clamp(8.5, 7.8, 9.2);
			targetW = MaidDoublesClaim.clamp(-playerW * 0.35, -1.8, 1.8);
		} else if (absU > 8.2) {
			targetU = MaidDoublesClaim.clamp(3.85, 3.2, 4.5);
			targetW = MaidDoublesClaim.clamp(-playerW * 0.28, -1.6, 1.6);
		} else {
			targetU = 6.6;
			double maidSideSign;
			if (playerW < -0.5) {
				maidSideSign = 1.0;
			} else if (playerW > 0.5) {
				maidSideSign = -1.0;
			} else {
				maidSideSign = defaultLaneSign >= 0.0 ? 1.0 : -1.0;
			}
			targetW = maidSideSign * 2.60;
		}

		double minSep = MIN_PARTNER_SPACING;
		double du = targetU - playerU;
		double dw = targetW - playerW;
		double dist = Math.hypot(du, dw);
		double maxW = halfAcrossDoubles + 1.2;
		double maxU = halfAlong + 2.0;
		if (dist < minSep) {
			if (dist < 1.0e-4) {
				du = absU < 6.5 ? 1.0 : -1.0;
				dw = playerW >= 0.0 ? -1.0 : 1.0;
				dist = Math.hypot(du, dw);
			}
			double needed = (minSep + 0.10) / dist;
			targetU = MaidDoublesClaim.clamp(playerU + du * needed, 2.2, maxU);
			targetW = MaidDoublesClaim.clamp(playerW + dw * needed, -maxW, maxW);
			if (Math.hypot(targetU - playerU, targetW - playerW) < minSep) {
				double altW = playerW >= 0.0 ? -maxW : maxW;
				targetW = MaidDoublesClaim.clamp(altW, -maxW, maxW);
				if (Math.hypot(targetU - playerU, targetW - playerW) < minSep) {
					targetU = playerU < 6.5 ? Math.min(maxU, playerU + minSep + 0.15) : Math.max(2.2, playerU - minSep - 0.15);
				}
			}
		}
		return new double[]{targetU, targetW};
	}

	/** 羽毛球双打三态动态球权仲裁：1) BWF 接发球最高优先级；2) 紧急兜底救球；3) 每拍防抖滞回。 */
	public static ClaimDecision decideClaim(boolean isServeReturn,
											boolean playerIsLegalReceiver,
											boolean maidIsLegalReceiver,
											double playerU, double playerW,
											double playerDist, double playerHorizSpeed,
											double playerSpeedTowardBall, boolean playerMovingTowardBall,
											int prevAwayTicks, boolean playerWhiffedRecently,
											boolean ballPastBehindPlayer,
											double maidDist, double hitU, double hitW,
											double shuttleY, double floorY, double shuttleVy,
											int ticksToIntercept, double defaultLaneSign,
											TeamBallClaim lockedClaim) {
		int nextAwayTicks = (playerSpeedTowardBall <= -0.04) ? (prevAwayTicks + 1) : 0;

		if (isServeReturn) {
			if (playerIsLegalReceiver && !maidIsLegalReceiver) {
				return new ClaimDecision(TeamBallClaim.PLAYER_CLAIM, nextAwayTicks, "serve_legal_player");
			}
			if (maidIsLegalReceiver && !playerIsLegalReceiver) {
				return new ClaimDecision(TeamBallClaim.MAID_CLAIM, nextAwayTicks, "serve_legal_maid");
			}
		}

		if (lockedClaim == TeamBallClaim.RESCUE_OVERRIDE) {
			return new ClaimDecision(TeamBallClaim.RESCUE_OVERRIDE, nextAwayTicks, "rescue_locked");
		}
		boolean runningAway = (nextAwayTicks >= 2 && playerDist > 2.8)
				|| (playerDist > 3.2 && playerSpeedTowardBall <= -0.04);
		boolean stationaryFar = playerHorizSpeed < 0.025 && playerDist > 3.2;
		boolean lateCritical = (ticksToIntercept <= 10 || (shuttleY <= floorY + 1.10 && shuttleVy < -0.02))
				&& playerDist > 2.85;
		boolean whiffOrPassed = playerWhiffedRecently || (ballPastBehindPlayer && playerDist > 1.75);
		if ((runningAway || stationaryFar || lateCritical || whiffOrPassed) && maidDist <= 10.5) {
			String why = whiffOrPassed ? "rescue_whiff_or_passed"
					: (lateCritical ? "rescue_late_drop"
					: (runningAway ? "rescue_running_away" : "rescue_stationary_far"));
			return new ClaimDecision(TeamBallClaim.RESCUE_OVERRIDE, nextAwayTicks, why);
		}

		if (lockedClaim == TeamBallClaim.MAID_CLAIM || lockedClaim == TeamBallClaim.PLAYER_CLAIM) {
			if (lockedClaim == TeamBallClaim.MAID_CLAIM
					&& playerMovingTowardBall && playerDist <= 2.05 && maidDist >= 3.15
					&& (playerDist + 0.95 < maidDist)) {
				return new ClaimDecision(TeamBallClaim.PLAYER_CLAIM, nextAwayTicks, "hysteresis_flip_player");
			}
			if (lockedClaim == TeamBallClaim.PLAYER_CLAIM
					&& !playerMovingTowardBall && playerDist > 3.6 && (maidDist + 2.25 < playerDist)) {
				return new ClaimDecision(TeamBallClaim.MAID_CLAIM, nextAwayTicks, "hysteresis_flip_maid");
			}
			return new ClaimDecision(lockedClaim, nextAwayTicks,
					lockedClaim == TeamBallClaim.MAID_CLAIM ? "locked_maid" : "locked_player");
		}

		double absPlayerU = Math.abs(playerU);
		boolean inMaidZone;
		boolean inPlayerZone;
		if (absPlayerU < 5.2) {
			inPlayerZone = hitU < 6.0;
			inMaidZone = hitU >= 6.4;
		} else if (absPlayerU > 8.2) {
			inPlayerZone = hitU > 6.6;
			inMaidZone = hitU <= 5.8;
		} else {
			double maidSideSign = playerW < -0.5 ? 1.0 : (playerW > 0.5 ? -1.0 : (defaultLaneSign >= 0.0 ? 1.0 : -1.0));
			double latIntoMaid = hitW * maidSideSign;
			inMaidZone = latIntoMaid > 0.6;
			inPlayerZone = latIntoMaid < -0.6;
		}

		if (inMaidZone && playerDist > 2.2 && (playerDist + 0.5 > maidDist || !playerMovingTowardBall)) {
			return new ClaimDecision(TeamBallClaim.MAID_CLAIM, nextAwayTicks, "maid_zone");
		}
		if ((maidDist + 1.5 < playerDist) && playerSpeedTowardBall < 0.10) {
			return new ClaimDecision(TeamBallClaim.MAID_CLAIM, nextAwayTicks, "maid_distance_advantage");
		}
		if (inPlayerZone && (playerDist <= 4.5 || playerDist <= maidDist + 1.2)) {
			return new ClaimDecision(TeamBallClaim.PLAYER_CLAIM, nextAwayTicks, "player_zone");
		}
		if (playerMovingTowardBall && playerDist <= 4.8) {
			return new ClaimDecision(TeamBallClaim.PLAYER_CLAIM, nextAwayTicks, "seam_player_moving");
		}
		if (maidDist + 0.45 < playerDist) {
			return new ClaimDecision(TeamBallClaim.MAID_CLAIM, nextAwayTicks, "seam_maid_closer");
		}
		if (inMaidZone) {
			return new ClaimDecision(TeamBallClaim.MAID_CLAIM, nextAwayTicks, "seam_maid_zone");
		}
		if (playerDist <= 4.5) {
			return new ClaimDecision(TeamBallClaim.PLAYER_CLAIM, nextAwayTicks, "seam_player_default");
		}
		return new ClaimDecision(TeamBallClaim.MAID_CLAIM, nextAwayTicks, "fallback_maid");
	}
}
