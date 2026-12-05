package com.whale.ballsports.compat.maid.badminton;

import com.whale.ballsports.compat.maid.MaidPingPongDifficulty;
import com.whale.ballsports.compat.maid.core.MotionProfile;
import net.minecraft.util.math.random.Random;

/**
 * 羽毛球女仆专属难度数值与移动策略表（100% 保持既有羽毛球参数与手感不变）。
 */
public final class BadmintonMaidProfile {

	public static final MotionProfile MOTION_PROFILE = new MotionProfile(
			0.90, 0.38,
			1.60, 0.68,
			1.55, 3.25,
			1.34F, 0.92F,
			0.42, 0.15,
			2.5
	);

	private BadmintonMaidProfile() {
	}

	/** 羽毛球远距追球基准移速上限（近点仍按分段距离限速收刹，杜绝绕圈）。 */
	public static float moveSpeed(MaidPingPongDifficulty diff) {
		switch (diff) {
			case EASY:
				return 0.36F;
			case NORMAL:
				return 0.56F;
			case HARD:
				return 0.92F;
			case LUNATIC:
				return 1.34F;
			case GODLIKE:
			default:
				return 1.86F;
		}
	}

	/** 羽毛球对方击球瞬间掷出的起跑反应延迟（tick）：EASY 9~12，NORMAL 6~8，HARD 3~5，LUNATIC 1~2，GODLIKE 严格 0。 */
	public static int rollReactionTicks(MaidPingPongDifficulty diff, Random rng) {
		switch (diff) {
			case EASY:
				return 9 + (rng != null ? rng.nextInt(4) : 1);
			case NORMAL:
				return 6 + (rng != null ? rng.nextInt(3) : 1);
			case HARD:
				return 3 + (rng != null ? rng.nextInt(3) : 1);
			case LUNATIC:
				return 1 + (rng != null ? rng.nextInt(2) : 0);
			case GODLIKE:
			default:
				return 0;
		}
	}

	/** 羽毛球基础失误率（GODLIKE 严格 0%，LUNATIC 常规 0%）。 */
	public static double baseErrorRate(MaidPingPongDifficulty diff) {
		switch (diff) {
			case EASY:
				return 0.20;
			case NORMAL:
				return 0.11;
			case HARD:
				return 0.05;
			case LUNATIC:
			case GODLIKE:
			default:
				return 0.00;
		}
	}

	/** 羽毛球受压极限救球失误率上限（GODLIKE 仅在多重极限高压救杀时有 4% 真实被动失误，常规仍 0%）。 */
	public static double pressuredErrorCap(MaidPingPongDifficulty diff) {
		switch (diff) {
			case EASY:
				return 0.34;
			case NORMAL:
				return 0.22;
			case HARD:
				return 0.12;
			case LUNATIC:
				return 0.02;
			case GODLIKE:
			default:
				return 0.015;
		}
	}

	/** 羽毛球发球失误概率：EASY 8%，NORMAL 3%，HARD 及以上 0%。 */
	public static double serveErrorRate(MaidPingPongDifficulty diff) {
		if (diff == MaidPingPongDifficulty.EASY) {
			return 0.08;
		}
		if (diff == MaidPingPongDifficulty.NORMAL) {
			return 0.03;
		}
		return 0.00;
	}
}
