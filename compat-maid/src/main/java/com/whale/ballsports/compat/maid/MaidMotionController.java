package com.whale.ballsports.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.entity.ai.brain.BlockPosLookTarget;
import net.minecraft.entity.ai.brain.MemoryModuleType;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * 球类运动女仆单一权威移动与刹车控制器（共用核心，羽毛球/乒乓球零重复实现）：
 * <ul>
 *   <li>全程清空 Brain {@code WALK_TARGET}，防止与 TLM 默认按整格中心寻路的 {@code MoveToTargetTask} 互搏；</li>
 *   <li>按距离平滑分段限速（&gt;=4.0 满速 -> [2.0,4.0) 降至 <=1.05F -> [0.95,2.0) <=0.68F -> &lt;0.95 急停）；</li>
 *   <li>支持滞回重启（&gt;1.65 格恢复追跑）、目标防抖死区（0.45 格）与跨目标速度前瞻急停，彻底杜绝 GODLIKE 绕圈打转。</li>
 * </ul>
 */
public final class MaidMotionController {

	public static final double STOP_DIST = 0.95;
	public static final double STOP_DIST_CHASE = 0.50;
	public static final double RESUME_DIST = 1.65;
	public static final double RESUME_DIST_CHASE = 1.15;
	public static final double DECAY_MID_DIST = 2.00;
	public static final double FULL_SPEED_DIST = 4.00;
	public static final float MID_SPEED_CAP = 1.05F;
	public static final float NEAR_SPEED_CAP = 0.68F;
	public static final double JITTER_DEADZONE_IDLE = 0.45;
	public static final double JITTER_DEADZONE_CHASE = 0.18;
	public static final double LOOK_LOCK_DIST = 2.50;

	public static final class MotionState {
		public boolean settled;
		public Vec3d frozenTarget;
		public Vec3d lastNavTarget;

		public void reset() {
			this.settled = false;
			this.frozenTarget = null;
			this.lastNavTarget = null;
		}
	}

	private MaidMotionController() {
	}

	/** 距离分段平滑限速：保证近点绝不以 >1.0F 满速冲过目标点导致高速绕圈。 */
	public static float computeStagedSpeed(double dist, float desiredSpeed) {
		return computeStagedSpeed(dist, desiredSpeed, STOP_DIST);
	}

	public static float computeStagedSpeed(double dist, float desiredSpeed, double stopDist) {
		if (dist >= FULL_SPEED_DIST) {
			return desiredSpeed;
		}
		if (dist >= DECAY_MID_DIST) {
			float frac = (float) ((dist - DECAY_MID_DIST) / (FULL_SPEED_DIST - DECAY_MID_DIST));
			float midCap = Math.min(desiredSpeed, MID_SPEED_CAP);
			return MathHelper.lerp(frac, midCap, desiredSpeed);
		}
		if (dist >= stopDist) {
			float frac = (float) ((dist - stopDist) / Math.max(0.15, DECAY_MID_DIST - stopDist));
			float lowCap = Math.min(desiredSpeed, NEAR_SPEED_CAP);
			float nearFloor = Math.min(lowCap, stopDist < 0.70 ? 0.28F : 0.36F);
			return MathHelper.lerp(frac, nearFloor, lowCap);
		}
		return 0.0F;
	}

	/** 速度前瞻：当女仆紧邻目标且下一步速度向量即将跨过目标点时提前触发急停。 */
	public static boolean willOvershootTarget(double curX, double curZ, double velX, double velZ,
											  double targetX, double targetZ, double dist) {
		return willOvershootTarget(curX, curZ, velX, velZ, targetX, targetZ, dist, STOP_DIST);
	}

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

	/**
	 * 单一权威驱动女仆前往目标坐标（开阔己方场地直接精密 MoveControl 亚格驱动，绕网/绕桌时才按需节流 A* Navigation）。
	 */
	public static void driveTo(EntityMaid maid, Vec3d rawDest, float desiredSpeed,
							   boolean chasing, boolean usePathfinder, MotionState state) {
		maid.getBrain().forget(MemoryModuleType.WALK_TARGET);

		double stopDist = chasing ? STOP_DIST_CHASE : STOP_DIST;
		double resumeLim = chasing ? RESUME_DIST_CHASE : (RESUME_DIST + 0.15);
		Vec3d dest = rawDest;
		if (!usePathfinder && state.frozenTarget != null) {
			if (state.settled) {
				if (horizDist(maid.getPos(), rawDest) > resumeLim) {
					state.frozenTarget = rawDest;
				} else {
					dest = state.frozenTarget;
				}
			} else {
				double dz = chasing ? JITTER_DEADZONE_CHASE : JITTER_DEADZONE_IDLE;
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
		float stagedSpeed = computeStagedSpeed(dist, desiredSpeed, stopDist);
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
			maid.getMoveControl().moveTo(dest.x, dest.y, dest.z, Math.max(0.32F, stagedSpeed));
		}
	}

	public static void lockLookHorizontally(EntityMaid maid, Vec3d targetPos) {
		if (targetPos == null) {
			return;
		}
		maid.getBrain().remember(MemoryModuleType.LOOK_TARGET,
				new BlockPosLookTarget(BlockPos.ofFloored(targetPos.x, maid.getEyeY(), targetPos.z)));
	}

	public static double horizDist(Vec3d a, Vec3d b) {
		return Math.hypot(a.x - b.x, a.z - b.z);
	}
}
