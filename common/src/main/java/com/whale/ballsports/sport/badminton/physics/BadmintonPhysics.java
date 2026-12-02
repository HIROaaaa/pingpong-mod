package com.whale.ballsports.sport.badminton.physics;

import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * 羽毛球空气动力学与碰撞物理引擎：
 * 还原羽毛球标志性的「高二次方空气阻力（a_drag = -k * |v| * v）+ 初速爆发 + 空中急坠」弹道，
 * 以及落地/触网时的低弹性自然停稳表现。
 */
public final class BadmintonPhysics {

	/** 羽毛球实体半径（格）与直径 0.24 格 */
	public static final double SHUTTLE_RADIUS = 0.12;
	/** 重力加速度（格/tick^2）：稍低于实心球以配合高空气阻力呈现滑翔急坠 */
	public static final double GRAVITY = 0.022;
	/** 常规二次方空气阻力系数：速度越快减速越猛烈，末段近乎垂直坠落 */
	public static final double QUADRATIC_DRAG = 0.082;
	/** 跳杀/必杀阶段前段小幅减阻倍率（让扣杀前段爆发穿透感更强，中后段仍急坠） */
	public static final double SMASH_DRAG_SCALE = 0.74;
	/** 服务端子步步长上限（与 {@code ShuttlecockEntity.stepMovement} 严格一致） */
	public static final double MAX_STEP = 0.20;
	/** 单 tick 最大子步数 */
	public static final int MAX_SUBSTEPS = 64;
	/** 扣杀减阻持续 tick 计数初值（hitByRacket 赋值 10，每 tick 先减 1 再判定 > 0） */
	public static final int SMASH_FLIGHT_TICKS = 10;
	/** 轨迹预测与弹道求解统一最大前瞻 tick 数（覆盖高远球/挑高球完整滞空时长） */
	public static final int MAX_PREDICTION_TICKS = 240;

	/** 单 tick 仿真步进结果（供实体运动与落点预测共用同一推进公式） */
	public static final class StepResult {
		public final Vec3d pos;
		public final Vec3d vel;
		public final int remainingSmashTicks;
		public final boolean landed;
		public final Vec3d landPos;

		public StepResult(Vec3d pos, Vec3d vel, int remainingSmashTicks, boolean landed, Vec3d landPos) {
			this.pos = pos;
			this.vel = vel;
			this.remainingSmashTicks = remainingSmashTicks;
			this.landed = landed;
			this.landPos = landPos;
		}
	}

	/** 恢复系数（羽毛球落地/触网几乎不反弹） */
	public static final double RESTITUTION_FLOOR = 0.14;
	public static final double RESTITUTION_NET = 0.10;
	public static final double RESTITUTION_WALL = 0.20;

	/** 1~9 档位梯度基础力度映射（从网前轻放网到全力重扣） */
	public static final double[] TIER_POWERS = {
			0.18, // 1 档：贴网极轻搓放
			0.28, // 2 档：网前轻吊
			0.38, // 3 档：中前场软挡/推球
			0.50, // 4 档：标准平抽
			0.62, // 5 档：进攻平高/快速压迫
			0.73, // 6 档：标准高远球
			0.83, // 7 档：底线高远球
			0.92, // 8 档：重手点杀/半扣
			1.00  // 9 档：全力重杀/跳杀
	};

	public enum Surface {
		FLOOR,
		NET,
		WALL
	}

	private BadmintonPhysics() {
	}

	public static double powerForTier(int tier) {
		int idx = Math.max(0, Math.min(TIER_POWERS.length - 1, tier - 1));
		return TIER_POWERS[idx];
	}

	/** 计算单 tick 速度更新：先叠加重力，再按二次方阻力衰减（数值钳位防止极高速反向震荡与 NaN 退化）。 */
	public static Vec3d stepVelocity(Vec3d velocity, boolean smashPhase) {
		if (velocity == null || !Double.isFinite(velocity.x) || !Double.isFinite(velocity.y) || !Double.isFinite(velocity.z)) {
			return Vec3d.ZERO;
		}
		double k = smashPhase ? (QUADRATIC_DRAG * SMASH_DRAG_SCALE) : QUADRATIC_DRAG;
		Vec3d withGravity = new Vec3d(velocity.x, velocity.y - GRAVITY, velocity.z);
		double speed = withGravity.length();
		if (speed < 1.0e-7 || !Double.isFinite(speed)) {
			return Vec3d.ZERO;
		}
		// 半隐式阻尼：v / (1 + k * |v|) 保证任何极高初速都不会出现数值翻转
		double damp = 1.0 / (1.0 + k * speed);
		return withGravity.multiply(damp);
	}

	/** 与实体运动严格一致的子步数量计算（<= 1.0e-6 时返回 0）。 */
	public static int computeSubstepCount(Vec3d velocity) {
		if (velocity == null) {
			return 0;
		}
		double dist = velocity.length();
		if (dist < 1.0e-6 || !Double.isFinite(dist)) {
			return 0;
		}
		return MathHelper.clamp((int) Math.ceil(dist / MAX_STEP), 1, MAX_SUBSTEPS);
	}

	/**
	 * 权威单 tick 步进（与 {@code ShuttlecockEntity.tick()} + {@code stepMovement()} 100% 同构）：
	 * 1) 扣减 smashFlightTicks 并判定本 tick 是否处于扣杀减阻窗口；
	 * 2) 调用 {@link #stepVelocity(Vec3d, boolean)} 更新速度；
	 * 3) 按 {@link #computeSubstepCount(Vec3d)} 切分子步推进位置并精确插值 floorY 触地点。
	 */
	public static StepResult advanceSingleTick(Vec3d pos, Vec3d vel, boolean smashShot, int smashFlightTicks, double floorY) {
		int nextSmashTicks = smashFlightTicks > 0 ? smashFlightTicks - 1 : 0;
		boolean smashActive = smashShot && nextSmashTicks > 0;
		Vec3d nextVel = stepVelocity(vel, smashActive);
		int steps = computeSubstepCount(nextVel);
		if (steps <= 0) {
			boolean onFloor = pos.y <= floorY;
			return new StepResult(pos, nextVel, nextSmashTicks, onFloor, onFloor ? pos : null);
		}
		Vec3d step = nextVel.multiply(1.0 / steps);
		Vec3d cur = pos;
		for (int i = 0; i < steps; i++) {
			Vec3d prevSub = cur;
			cur = cur.add(step);
			if (cur.y <= floorY) {
				double denom = prevSub.y - cur.y;
				double alpha = denom > 1.0e-6 ? MathHelper.clamp((prevSub.y - floorY) / denom, 0.0, 1.0) : 1.0;
				Vec3d exactLand = prevSub.lerp(cur, alpha);
				return new StepResult(exactLand, nextVel, nextSmashTicks, true, exactLand);
			}
		}
		return new StepResult(cur, nextVel, nextSmashTicks, false, null);
	}

	public static Vec3d bounce(Vec3d velocity, Vec3d normal, Surface surface) {
		double e;
		double tangKeep;
		switch (surface) {
			case NET:
				e = RESTITUTION_NET;
				tangKeep = 0.18;
				break;
			case WALL:
				e = RESTITUTION_WALL;
				tangKeep = 0.45;
				break;
			case FLOOR:
			default:
				e = RESTITUTION_FLOOR;
				tangKeep = 0.30;
				break;
		}
		double vn = velocity.dotProduct(normal);
		Vec3d normalVec = normal.multiply(vn);
		Vec3d tangentVec = velocity.subtract(normalVec);
		Vec3d outNormal = vn < 0.0 ? normal.multiply(-vn * e) : normalVec;
		return tangentVec.multiply(tangKeep).add(outNormal);
	}

	public static boolean isNearlyStill(Vec3d velocity) {
		return velocity.lengthSquared() < 0.0004;
	}
}
