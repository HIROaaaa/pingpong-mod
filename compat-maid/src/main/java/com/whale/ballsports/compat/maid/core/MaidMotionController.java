package com.whale.ballsports.compat.maid.core;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.entity.ai.brain.MemoryModuleType;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * 女仆移动与防近点打转统一控制器（Java 8 兼容，严禁写死具体运动参数，全部由 {@link MotionProfile} 注入）：
 * <ul>
 *   <li>分段线性降速：远距全速冲刺 → 中距受控推进 → 近点平滑刹停；</li>
 *   <li>速度前瞻过冲保护：当下一步水平速度即将越过目标点时提前清零水平速；</li>
 *   <li>停稳滞回与目标死区：彻底消除高移速下的贴近折返绕圈打转。</li>
 * </ul>
 */
public final class MaidMotionController {

	public static final class MotionState {
		public Vec3d frozenTarget;
		public boolean settled;
		public Vec3d lastNavTarget;
		public Vec3d lastSamplePos;
		public int stallTicks;

		public void reset() {
			this.frozenTarget = null;
			this.settled = false;
			this.lastNavTarget = null;
			this.lastSamplePos = null;
			this.stallTicks = 0;
		}
	}

	private MaidMotionController() {
	}

	/** 根据与目标点的剩余距离及注入的 {@link MotionProfile} 计算分段受控移速。 */
	public static float computeStagedSpeed(double dist, float desiredSpeed, double stopDist, MotionProfile profile) {
		if (dist >= profile.fullSpeedDist) {
			return desiredSpeed;
		}
		if (dist >= profile.decayMidDist) {
			double span = Math.max(0.15, profile.fullSpeedDist - profile.decayMidDist);
			float frac = (float) ((dist - profile.decayMidDist) / span);
			float midCap = Math.min(desiredSpeed, profile.midSpeedCap);
			return MathHelper.lerp(frac, midCap, desiredSpeed);
		}
		if (dist >= stopDist) {
			double span = Math.max(0.15, profile.decayMidDist - stopDist);
			float frac = (float) ((dist - stopDist) / span);
			float lowCap = Math.min(desiredSpeed, profile.nearSpeedCap);
			float nearFloor = Math.min(lowCap, stopDist < 0.70 ? 0.28F : 0.36F);
			return MathHelper.lerp(frac, nearFloor, lowCap);
		}
		return 0.0F;
	}

	/** 速度前瞻：当女仆紧邻目标且下一步速度向量即将跨过目标点时提前触发急停。 */
	public static boolean willOvershootTarget(double curX, double curZ, double velX, double velZ,
											  double targetX, double targetZ, double dist, double stopDist) {
		if (dist >= stopDist + 0.20) {
			return false;
		}
		double speedSq = velX * velX + velZ * velZ;
		if (speedSq < 0.0064) {
			return false;
		}
		double projDot = (curX + velX - targetX) * (curX - targetX)
				+ (curZ + velZ - targetZ) * (curZ - targetZ);
		return projDot <= 0.0;
	}

	/** 强急停与状态清零：每 tick 维持停稳不动、零侧移/前移推进与水平残速归零。 */
	public static void forceBrakeAndStopNav(EntityMaid maid, boolean zeroGroundHoriz) {
		maid.getBrain().forget(MemoryModuleType.WALK_TARGET);
		if (!maid.getNavigation().isIdle()) {
			maid.getNavigation().stop();
		}
		maid.getMoveControl().moveTo(maid.getX(), maid.getY(), maid.getZ(), 0.0);
		maid.setMovementSpeed(0.0F);
		maid.setForwardSpeed(0.0F);
		maid.setSidewaysSpeed(0.0F);
		if (maid.isOnGround()) {
			Vec3d vel = maid.getVelocity();
			double nx = zeroGroundHoriz ? 0.0 : vel.x * 0.20;
			double nz = zeroGroundHoriz ? 0.0 : vel.z * 0.20;
			if (Math.hypot(nx, nz) < 0.04) {
				nx = 0.0;
				nz = 0.0;
			}
			if (Math.abs(vel.x - nx) > 1.0e-5 || Math.abs(vel.z - nz) > 1.0e-5) {
				maid.setVelocity(nx, vel.y, nz);
				maid.velocityModified = true;
			}
		}
	}

	/** 单一权威驱动女仆前往目标坐标（使用指定运动 Profile 的默认停止阈值）。 */
	public static void driveTo(EntityMaid maid, Vec3d rawDest, float desiredSpeed,
							   boolean chasing, boolean usePathfinder, MotionState state, MotionProfile profile) {
		driveTo(maid, rawDest, desiredSpeed, chasing, usePathfinder, state, profile, -1.0);
	}

	/** 单一权威驱动女仆前往目标坐标，支持针对特定路径点（如换边外绕走廊点）传入显式停止阈值。 */
	public static void driveTo(EntityMaid maid, Vec3d rawDest, float desiredSpeed,
							   boolean chasing, boolean usePathfinder, MotionState state,
							   MotionProfile profile, double overrideStopDist) {
		maid.getBrain().forget(MemoryModuleType.WALK_TARGET);

		double stopDist = overrideStopDist > 0.0
				? overrideStopDist
				: (chasing ? profile.stopDistChase : profile.stopDistIdle);
		double resumeLim = overrideStopDist > 0.0
				? (overrideStopDist + 0.35)
				: (chasing ? profile.resumeDistChase : (profile.resumeDistIdle + 0.15));
		Vec3d dest = rawDest;
		if (!usePathfinder && overrideStopDist <= 0.0 && state.frozenTarget != null) {
			if (state.settled) {
				if (horizDist(maid.getPos(), rawDest) > resumeLim) {
					state.frozenTarget = rawDest;
				} else {
					dest = state.frozenTarget;
				}
			} else {
				double dz = chasing ? profile.jitterDeadzoneChase : profile.jitterDeadzoneIdle;
				if (horizDist(rawDest, state.frozenTarget) <= dz) {
					dest = state.frozenTarget;
				} else {
					state.frozenTarget = rawDest;
				}
			}
		} else {
			state.frozenTarget = rawDest;
		}

		double dist = horizDist(maid.getPos(), dest);
		Vec3d vel = maid.getVelocity();
		boolean overshoot = willOvershootTarget(maid.getX(), maid.getZ(), vel.x, vel.z, dest.x, dest.z, dist, stopDist);
		if (!usePathfinder && (dist < stopDist || (state.settled && dist <= resumeLim) || overshoot)) {
			state.settled = true;
			state.lastNavTarget = null;
			forceBrakeAndStopNav(maid, true);
			return;
		}
		if (usePathfinder && dist < stopDist) {
			state.settled = true;
			state.lastNavTarget = null;
			forceBrakeAndStopNav(maid, true);
			return;
		}

		state.settled = false;
		float stagedSpeed = computeStagedSpeed(dist, desiredSpeed, stopDist, profile);
		if (usePathfinder) {
			if (maid.getNavigation().isIdle()
					|| state.lastNavTarget == null
					|| state.lastNavTarget.distanceTo(dest) > 0.35) {
				maid.getNavigation().startMovingTo(dest.x, dest.y, dest.z, Math.max(0.45F, stagedSpeed));
				state.lastNavTarget = dest;
			}
		} else {
			if (!maid.getNavigation().isIdle()) {
				maid.getNavigation().stop();
			}
			state.lastNavTarget = null;
			maid.getMoveControl().moveTo(dest.x, dest.y, dest.z, stagedSpeed);
		}
	}

	/** 纯水平视线锁定，禁止俯仰抖动或诱发寻路旋转。 */
	public static void lockLookHorizontally(EntityMaid maid, Vec3d target) {
		double dx = target.x - maid.getX();
		double dz = target.z - maid.getZ();
		if (dx * dx + dz * dz < 1.0e-5) {
			return;
		}
		maid.getLookControl().lookAt(target.x, maid.getEyeY(), target.z, 30.0F, 30.0F);
	}

	public static double horizDist(Vec3d a, Vec3d b) {
		return Math.hypot(a.x - b.x, a.z - b.z);
	}
}
