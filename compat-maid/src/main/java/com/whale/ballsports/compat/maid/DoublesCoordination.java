package com.whale.ballsports.compat.maid;

/**
 * 人机双打（玩家 + 女仆 / 双女仆）站位互补与球权仲裁纯逻辑核心（Java 8 兼容）：
 * <ul>
 *   <li>无球/让球态：按玩家实时位置 `(playerU, playerW)` 动态切换「前后」或「左右」互补站位，并保持安全间距；</li>
 *   <li>单拍球权仲裁：{@link TeamBallClaim#MAID_CLAIM} / {@link TeamBallClaim#PLAYER_CLAIM} / {@link TeamBallClaim#RESCUE_OVERRIDE}，
 *       结合发球/接发球规则优先权、来球落点责任区、玩家跑动意图、每拍防抖滞回与紧急兜底救球；</li>
 *   <li>乒乓球双打让位：严格对齐轮流击球顺序并向外侧/后侧让出 >= 1.6 格安全通道。</li>
 * </ul>
 */
public final class DoublesCoordination {

	public enum TeamBallClaim {
		MAID_CLAIM,
		PLAYER_CLAIM,
		RESCUE_OVERRIDE
	}

	public static final double BADMINTON_MIN_PARTNER_SPACING = 2.40;
	public static final double PINGPONG_MIN_YIELD_SPACING = 1.65;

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

	private DoublesCoordination() {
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

	/**
	 * 羽毛球双打无球态 / 让球态动态互补布阵，返回 { targetU, targetW } 并严格保障与队友保持 >= 2.4 格间距。
	 */
	public static double[] computeBadmintonComplementarySpot(double playerU, double playerW,
															 double defaultLaneSign,
															 double halfAlong, double halfAcrossDoubles) {
		double absU = Math.abs(playerU);
		double targetU;
		double targetW;
		if (absU < 5.2) {
			// 玩家压前封网 -> 前后站位：女仆主守中后场（7.8 ~ 9.2）并向反侧微补防
			targetU = clamp(8.5, 7.8, 9.2);
			targetW = clamp(-playerW * 0.35, -1.8, 1.8);
		} else if (absU > 8.2) {
			// 玩家退守底线后场 -> 前后站位：女仆前压至前场/网前封网位（3.2 ~ 4.5）
			targetU = clamp(3.85, 3.2, 4.5);
			targetW = clamp(-playerW * 0.28, -1.6, 1.6);
		} else {
			// 玩家居中防守（5.2 <= |playerU| <= 8.2）-> 左右站位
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

		double minSep = BADMINTON_MIN_PARTNER_SPACING;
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
			targetU = clamp(playerU + du * needed, 2.2, maxU);
			targetW = clamp(playerW + dw * needed, -maxW, maxW);
			if (Math.hypot(targetU - playerU, targetW - playerW) < minSep) {
				double altW = playerW >= 0.0 ? -maxW : maxW;
				targetW = clamp(altW, -maxW, maxW);
				if (Math.hypot(targetU - playerU, targetW - playerW) < minSep) {
					targetU = playerU < 6.5 ? Math.min(maxU, playerU + minSep + 0.15) : Math.max(2.2, playerU - minSep - 0.15);
				}
			}
		}
		return new double[]{targetU, targetW};
	}

	/**
	 * 羽毛球双打三态动态球权仲裁：
	 * 1) BWF 接发球最高优先级；2) 紧急兜底救球（非发球违例前提下）；3) 每拍防抖锁定的责任区与跑动意图仲裁。
	 */
	public static ClaimDecision decideBadmintonClaim(boolean isServeReturn,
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

		// 1. 发球与接发球严格守规（最高优先级，绝不触发越权接发）
		if (isServeReturn) {
			if (playerIsLegalReceiver && !maidIsLegalReceiver) {
				return new ClaimDecision(TeamBallClaim.PLAYER_CLAIM, nextAwayTicks, "serve_legal_player");
			}
			if (maidIsLegalReceiver && !playerIsLegalReceiver) {
				return new ClaimDecision(TeamBallClaim.MAID_CLAIM, nextAwayTicks, "serve_legal_maid");
			}
		}

		// 3. 紧急兜底救球（仅在非合法玩家接发球阶段启用）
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

		// 2. 同拍防抖：已确定的 MAID_CLAIM / PLAYER_CLAIM 保持稳定，仅当距离/跑动逆转跨越大幅滞回门限时才切换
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

		// 初次仲裁：计算互补覆盖区归属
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
		// 中路结合部 / 过渡地带：玩家已主动起步迎球则让位，否则看距离与默认责任区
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

	/**
	 * 乒乓球双打让位目标（table 局部坐标系 { targetU, targetW }）：
	 * 向非击球侧与后侧让出 >= 1.6 格通道，绝不挡在玩家身前或击球线路上。
	 */
	public static double[] computePingPongYieldSpot(double playerU, double playerW, double ballW,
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
		if (dist < PINGPONG_MIN_YIELD_SPACING) {
			if (dist < 1.0e-4) {
				du = 1.0;
				dw = clearSign;
				dist = Math.hypot(du, dw);
			}
			double scale = (PINGPONG_MIN_YIELD_SPACING + 0.15) / dist;
			baseU = clamp(playerU + du * scale, halfAlong + 1.25, maxU);
			baseW = clamp(playerW + dw * scale, -maxW, maxW);
			if (Math.hypot(baseU - playerU, baseW - playerW) < PINGPONG_MIN_YIELD_SPACING) {
				baseW = clamp(clearSign * maxW, -maxW, maxW);
				if (Math.hypot(baseU - playerU, baseW - playerW) < PINGPONG_MIN_YIELD_SPACING) {
					baseU = Math.min(maxU + 0.5, Math.max(baseU, playerU + PINGPONG_MIN_YIELD_SPACING));
				}
			}
		}
		return new double[]{baseU, baseW};
	}

	/**
	 * 乒乓球双打仲裁：
	 * - 严格轮击赛（isStrictDoubles && expectedHitterLocked）：严格按合法下一击球手（玩家让位 / 女仆主攻）；
	 * - 自由双打练习：按左右半台分工 + 玩家迎球让位 + 紧急兜底救球（防漏球）。
	 */
	public static ClaimDecision decidePingPongDoublesClaim(boolean isStrictDoubles,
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
