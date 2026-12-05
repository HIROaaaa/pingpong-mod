package com.whale.ballsports.compat.maid.core;

/**
 * 场上对手选手的场地局部坐标与惯性预测快照（运动无关纯数值结构）。
 */
public final class OppSnapshot {
	public final double u;
	public final double w;
	public final double velU;
	public final double velW;
	public final double predU;
	public final double predW;

	public OppSnapshot(double u, double w, double velU, double velW) {
		this.u = u;
		this.w = w;
		this.velU = velU;
		this.velW = velW;
		this.predU = u + velU * 7.0;
		this.predW = w + velW * 7.0;
	}
}
