package com.whale.ballsports.compat.maid;

import net.minecraft.text.Text;

/**
 * 女仆乒乓球对战难度等级（难度越高：移动越快、球速越快、回球落点与旋转变化越多）。
 */
public enum MaidPingPongDifficulty {
	EASY(0, "easy", 0.28F, 18, 0.65, 0.00, 0.14, 0.28, 1.18, 0.42, 0.50),
	NORMAL(1, "normal", 0.46F, 10, 0.84, 0.22, 0.30, 0.48, 1.52, 0.18, 0.18),
	HARD(2, "hard", 0.68F, 3, 1.02, 0.65, 0.48, 0.72, 1.85, 0.06, 0.05),
	LUNATIC(3, "lunatic", 0.92F, 0, 1.18, 1.00, 0.65, 0.95, 2.15, 0.01, 0.00),
	GODLIKE(4, "godlike", 1.60F, 0, 1.75, 1.25, 0.95, 1.00, 3.45, 0.00, 0.00);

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
}
