package com.whale.ballsports.compat.maid;

import net.minecraft.text.Text;

/**
 * 女仆球类运动通用 5 档难度标识（保持与已持久化存档 {@link MaidPingPongData} 完全向后兼容；
 * 各运动具体的移动、击球速度、甜区与失误参数已解耦至各运动专属 Profile）。
 */
public enum MaidPingPongDifficulty {
	EASY(0, "easy", 0.175F),
	NORMAL(1, "normal", 0.2875F),
	HARD(2, "hard", 0.425F),
	LUNATIC(3, "lunatic", 0.575F),
	GODLIKE(4, "godlike", 0.825F);

	public final int id;
	public final String key;
	private final float uiIntensity;

	MaidPingPongDifficulty(int id, String key, float uiIntensity) {
		this.id = id;
		this.key = key;
		this.uiIntensity = uiIntensity;
	}

	public static MaidPingPongDifficulty byId(int id) {
		MaidPingPongDifficulty[] values = values();
		if (id < 0 || id >= values.length) {
			return NORMAL;
		}
		return values[id];
	}

	/** 供说明手册 UI 绘制档位强度条 [0, 1]（不绑定任何单一运动的物理速度值）。 */
	public float tierIntensity() {
		return this.uiIntensity;
	}

	public Text label() {
		return Text.translatable("gui.ballsports.maid.difficulty." + this.key);
	}

	public Text description() {
		return Text.translatable("gui.ballsports.maid.difficulty." + this.key + ".desc");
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
