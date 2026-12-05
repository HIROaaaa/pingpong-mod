package com.whale.ballsports.compat.maid.core;

/**
 * 运动无关的寻路与刹停参数配置包：由各运动（乒乓球、羽毛球等）独立注入具体距离与限速阈值，
 * 通用移动控制器自身不硬编码任何球场尺寸或运动数值。
 */
public final class MotionProfile {

	public final double stopDistIdle;
	public final double stopDistChase;
	public final double resumeDistIdle;
	public final double resumeDistChase;
	public final double decayMidDist;
	public final double fullSpeedDist;
	public final float midSpeedCap;
	public final float nearSpeedCap;
	public final double jitterDeadzoneIdle;
	public final double jitterDeadzoneChase;
	public final double lookLockDist;

	public MotionProfile(double stopDistIdle, double stopDistChase,
						 double resumeDistIdle, double resumeDistChase,
						 double decayMidDist, double fullSpeedDist,
						 float midSpeedCap, float nearSpeedCap,
						 double jitterDeadzoneIdle, double jitterDeadzoneChase,
						 double lookLockDist) {
		this.stopDistIdle = stopDistIdle;
		this.stopDistChase = stopDistChase;
		this.resumeDistIdle = resumeDistIdle;
		this.resumeDistChase = resumeDistChase;
		this.decayMidDist = decayMidDist;
		this.fullSpeedDist = fullSpeedDist;
		this.midSpeedCap = midSpeedCap;
		this.nearSpeedCap = nearSpeedCap;
		this.jitterDeadzoneIdle = jitterDeadzoneIdle;
		this.jitterDeadzoneChase = jitterDeadzoneChase;
		this.lookLockDist = lookLockDist;
	}
}
