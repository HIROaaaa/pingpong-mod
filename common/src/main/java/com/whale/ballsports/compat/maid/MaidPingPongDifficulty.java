package com.whale.ballsports.compat.maid;

import net.minecraft.text.Text;
import net.minecraft.util.math.random.Random;

/**
 * 女仆球类运动通用 5 档难度枚举（乒乓球参数保底不变；另提供羽毛球独立的反应延迟、移速与分层失误梯度）。
 */
public enum MaidPingPongDifficulty {
	EASY(0, "easy", 0.28F, 18, 0.65, 0.00, 0.14, 0.28, 1.18, 0.42, 0.50),
	NORMAL(1, "normal", 0.46F, 10, 0.84, 0.22, 0.30, 0.48, 1.48, 0.18, 0.18),
	HARD(2, "hard", 0.68F, 3, 1.02, 0.65, 0.48, 0.72, 1.65, 0.06, 0.05),
	LUNATIC(3, "lunatic", 0.92F, 0, 1.18, 1.00, 0.65, 0.95, 1.78, 0.01, 0.00),
	GODLIKE(4, "godlike", 1.32F, 0, 1.72, 1.25, 0.95, 1.00, 1.88, 0.00, 0.00);

	public final int id;
	public final String key;
	public final float moveSpeed;
	public final int reactionTicks;
	public final double ballSpeedMultiplier;
	public final double maxSideTilt;
	public final double minPower;
	public final double maxPower;
	public final double hitReach;
	public final double aimNoise;
	public final double missChance;

	MaidPingPongDifficulty(int id, String key, float moveSpeed, int reactionTicks,
						   double ballSpeedMultiplier, double maxSideTilt,
						   double minPower, double maxPower, double hitReach,
						   double aimNoise, double missChance) {
		this.id = id;
		this.key = key;
		this.moveSpeed = moveSpeed;
		this.reactionTicks = reactionTicks;
		this.ballSpeedMultiplier = ballSpeedMultiplier;
		this.maxSideTilt = maxSideTilt;
		this.minPower = minPower;
		this.maxPower = maxPower;
		this.hitReach = hitReach;
		this.aimNoise = aimNoise;
		this.missChance = missChance;
	}

	public static MaidPingPongDifficulty byId(int id) {
		MaidPingPongDifficulty[] values = values();
		if (id < 0 || id >= values.length) {
			return NORMAL;
		}
		return values[id];
	}

	public Text label() {
		return Text.translatable("gui.ballsports.maid.difficulty." + this.key);
	}

	public Text description() {
		return Text.translatable("gui.ballsports.maid.difficulty." + this.key + ".desc");
	}

	/** 羽毛球远距追球基准移速上限（近点仍按分段距离限速收刹，杜绝绕圈）。 */
	public float badmintonMoveSpeed() {
		switch (this) {
			case EASY:
				return 0.36F;
			case NORMAL:
				return 0.56F;
			case HARD:
				return 0.84F;
			case LUNATIC:
				return 1.20F;
			case GODLIKE:
			default:
				return 1.48F;
		}
	}

	/** 羽毛球对方击球瞬间掷出的起跑反应延迟（tick）：EASY 9~12，NORMAL 6~8，HARD 3~5，LUNATIC 1~2，GODLIKE 严格 0。 */
	public int rollBadmintonReactionTicks(Random rng) {
		switch (this) {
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
	public double badmintonBaseErrorRate() {
		switch (this) {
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

	/** 羽毛球受压极限救球失误率上限（GODLIKE 仅在多重极限高压救杀时有 4% 真实被动失误以产成制胜分，常规仍 0%）。 */
	public double badmintonPressuredErrorCap() {
		switch (this) {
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
				return 0.04;
		}
	}

	/** 羽毛球发球失误概率：EASY 8%，NORMAL 3%，HARD 及以上 0%。 */
	public double badmintonServeErrorRate() {
		if (this == EASY) {
			return 0.08;
		}
		if (this == NORMAL) {
			return 0.03;
		}
		return 0.00;
	}

	/** 女仆自身移动/击球体力消耗缩放（仅 GODLIKE 拥有 0.35 倍高体能抗性，其余难度保持 1.0）。 */
	public float maidStaminaDrainScale() {
		return this == GODLIKE ? 0.35F : 1.00F;
	}

	/** 女仆自身停步恢复体力倍率（GODLIKE 1.45 倍恢复，其余保持 1.0）。 */
	public float maidStaminaRecoverScale() {
		return this == GODLIKE ? 1.45F : 1.00F;
	}
}
