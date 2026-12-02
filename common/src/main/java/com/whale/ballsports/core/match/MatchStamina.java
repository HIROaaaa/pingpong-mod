package com.whale.ballsports.core.match;

import net.minecraft.util.math.MathHelper;

/**
 * 比赛模式通用体力机制（0.0 ~ 100.0，服务端权威计算）。
 *
 * <p>仅在绑定记分牌并处于正式比赛（PHASE_PLAYING）且记分牌开启「启用体力机制」时生效；
 * 低体力时温和惩罚出球速度、扣杀威力与起跳高度，并伴随 HUD 闪烁警告，但绝不锁死挥拍。</p>
 */
public final class MatchStamina {

	public static final float MAX_STAMINA = 100.0F;
	public static final float EXHAUSTED_THRESHOLD = 20.0F;

	public static final double WALK_MOVE_DEADZONE = 0.025D;
	public static final float WALK_DRAIN_PER_TICK = 0.28F;
	public static final float SPRINT_DRAIN_PER_TICK = 0.45F;
	public static final float JUMP_DRAIN = 4.5F;
	public static final int IDLE_RECOVER_DELAY_TICKS = 10;
	public static final float IDLE_RECOVER_PER_TICK = 0.95F;
	public static final float WALK_RECOVER_PER_TICK = 0.42F;
	public static final float POINT_BREAK_RECOVER_PER_TICK = 3.50F;
	public static final float POINT_END_BONUS = 38.0F;

	private MatchStamina() {
	}

	public static float clamp(float stamina) {
		if (Float.isNaN(stamina)) {
			return MAX_STAMINA;
		}
		return MathHelper.clamp(stamina, 0.0F, MAX_STAMINA);
	}

	public static float drain(float current, float amount) {
		if (amount <= 0.0F) {
			return clamp(current);
		}
		return clamp(current - amount);
	}

	public static float recover(float current, float amount) {
		if (amount <= 0.0F) {
			return clamp(current);
		}
		return clamp(current + amount);
	}

	/** 乒乓球击球体力消耗：轻挡/轻搓极低，大力拉冲与必杀较高。 */
	public static float pingPongHitCost(double power, boolean smash) {
		if (smash) {
			return 9.5F;
		}
		if (power < 0.42) {
			return 1.2F;
		}
		return (float) (1.6 + 3.8 * MathHelper.clamp(power, 0.0, 1.0));
	}

	/** 羽毛球击球体力消耗：放网/轻吊极低，高远/重杀与跳杀消耗较高。 */
	public static float badmintonHitCost(double power, boolean smash, boolean jumpSmash) {
		if (jumpSmash) {
			return 12.5F;
		}
		if (smash) {
			return 9.0F;
		}
		if (power < 0.35) {
			return 1.4F;
		}
		return (float) (2.0 + 5.2 * MathHelper.clamp(power, 0.0, 1.0));
	}

	/** 疲劳时的出球初速软惩罚系数（体力 >= 20 时为 1.0，归零时降至 0.72，不锁死挥拍）。 */
	public static double shotSpeedMultiplier(float stamina) {
		if (stamina >= EXHAUSTED_THRESHOLD) {
			return 1.0;
		}
		float ratio = MathHelper.clamp(stamina / EXHAUSTED_THRESHOLD, 0.0F, 1.0F);
		return MathHelper.lerp(ratio, 0.72, 1.0);
	}

	/** 疲劳时的扣杀/必杀威力软惩罚系数（归零时降至 0.75）。 */
	public static double smashPowerMultiplier(float stamina) {
		if (stamina >= EXHAUSTED_THRESHOLD) {
			return 1.0;
		}
		float ratio = MathHelper.clamp(stamina / EXHAUSTED_THRESHOLD, 0.0F, 1.0F);
		return MathHelper.lerp(ratio, 0.75, 1.0);
	}

	/** 疲劳时的起跳高度软惩罚系数（归零时降至 0.84）。 */
	public static double jumpVelocityScale(float stamina) {
		if (stamina >= EXHAUSTED_THRESHOLD) {
			return 1.0;
		}
		float ratio = MathHelper.clamp(stamina / EXHAUSTED_THRESHOLD, 0.0F, 1.0F);
		return MathHelper.lerp(ratio, 0.84, 1.0);
	}
}
