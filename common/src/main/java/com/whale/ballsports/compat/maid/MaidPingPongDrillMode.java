package com.whale.ballsports.compat.maid;

import net.minecraft.text.Text;

/**
 * 女仆乒乓球陪练模式：支持实战对抗与三种专项多球训练喂球模式。
 */
public enum MaidPingPongDrillMode {
	VERSUS(0, "versus"),
	BACKSPIN(1, "backspin"),
	TOPSPIN(2, "topspin"),
	ALTERNATING(3, "alternating");

	public final int id;
	public final String key;

	MaidPingPongDrillMode(int id, String key) {
		this.id = id;
		this.key = key;
	}

	public static MaidPingPongDrillMode byId(int id) {
		MaidPingPongDrillMode[] values = values();
		if (id < 0 || id >= values.length) {
			return VERSUS;
		}
		return values[id];
	}

	public MaidPingPongDrillMode next() {
		MaidPingPongDrillMode[] values = values();
		return values[(this.id + 1) % values.length];
	}

	public Text label() {
		return Text.translatable("gui.ballsports.maid.drill." + this.key);
	}
}
