package com.whale.ballsports.compat.maid.core;

import net.minecraft.util.math.random.Random;

/**
 * 高阶难度反套路战术记忆：记录最近 3 拍落点区域、击球类型与当前节奏模式，
 * 避免镜像往复死循环与固定套路循环。
 */
public final class MaidTacticalMemory {

	private final double[] histU = new double[]{-1.0, -1.0, -1.0};
	private final double[] histW = new double[]{0.0, 0.0, 0.0};
	private final int[] histKind = new int[]{-1, -1, -1};
	private int count = 0;
	private int consecutiveSameKind = 0;
	/** 0=进攻连压, 1=拉吊变速, 2=网前/近台纠缠 */
	private int tempoMode = 0;
	private int shotsInMode = 0;

	public void reset() {
		for (int i = 0; i < 3; i++) {
			this.histU[i] = -1.0;
			this.histW[i] = 0.0;
			this.histKind[i] = -1;
		}
		this.count = 0;
		this.consecutiveSameKind = 0;
		this.tempoMode = 0;
		this.shotsInMode = 0;
	}

	public void record(double u, double w, int kind, Random rng) {
		if (this.count > 0 && this.histKind[0] == kind) {
			this.consecutiveSameKind++;
		} else {
			this.consecutiveSameKind = 1;
		}
		for (int i = 2; i >= 1; i--) {
			this.histU[i] = this.histU[i - 1];
			this.histW[i] = this.histW[i - 1];
			this.histKind[i] = this.histKind[i - 1];
		}
		this.histU[0] = u;
		this.histW[0] = w;
		this.histKind[0] = kind;
		if (this.count < 3) {
			this.count++;
		}
		this.shotsInMode++;
		if (this.shotsInMode >= 2 && (this.shotsInMode >= 4 || (rng != null && rng.nextDouble() < 0.48))) {
			int next = rng != null ? rng.nextInt(3) : ((this.tempoMode + 1) % 3);
			if (next == this.tempoMode) {
				next = (next + 1) % 3;
			}
			this.tempoMode = next;
			this.shotsInMode = 0;
		}
	}

	public double repetitionPenalty(double candU, double candW, int candKind, double zoneRadius) {
		double pen = 0.0;
		if (this.count >= 1 && this.histU[0] > 0.0) {
			double d0 = Math.hypot(candU - this.histU[0], candW - this.histW[0]);
			if (d0 < zoneRadius) {
				pen += 4.2;
			} else if (Math.abs(candW) > zoneRadius * 0.45 && Math.abs(this.histW[0]) > zoneRadius * 0.45
					&& (candW * this.histW[0] > 0.0) && Math.abs(candU - this.histU[0]) < zoneRadius * 1.4) {
				pen += 1.4;
			}
		}
		if (this.count >= 2 && this.histU[1] > 0.0) {
			double d1 = Math.hypot(candU - this.histU[1], candW - this.histW[1]);
			if (d1 < zoneRadius * 0.92) {
				pen += 3.1;
			}
		}
		if (this.count >= 3 && this.histU[2] > 0.0) {
			double d2 = Math.hypot(candU - this.histU[2], candW - this.histW[2]);
			if (d2 < zoneRadius * 0.85) {
				pen += 1.5;
			}
		}
		if (this.count >= 1 && this.histKind[0] == candKind) {
			pen += (this.consecutiveSameKind >= 2) ? 3.8 : 1.1;
		}
		return pen;
	}

	public int tempoMode() {
		return this.tempoMode;
	}
}
