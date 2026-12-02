package com.whale.ballsports.compat.maid;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * 持久化在车万女仆实体上的乒乓球模式数据（记录当前对战难度与陪练模式）。
 */
public final class MaidPingPongData {

	public static final MaidPingPongData DEFAULT =
			new MaidPingPongData(MaidPingPongDifficulty.NORMAL, MaidPingPongDrillMode.VERSUS);

	public static final Codec<MaidPingPongData> CODEC = RecordCodecBuilder.create(instance ->
			instance.group(
					Codec.INT.optionalFieldOf("difficulty", MaidPingPongDifficulty.NORMAL.id)
							.forGetter(data -> data.difficulty.id),
					Codec.INT.optionalFieldOf("drill_mode", MaidPingPongDrillMode.VERSUS.id)
							.forGetter(data -> data.drillMode.id)
			).apply(instance, (diffId, drillId) ->
					new MaidPingPongData(MaidPingPongDifficulty.byId(diffId), MaidPingPongDrillMode.byId(drillId)))
	);

	private final MaidPingPongDifficulty difficulty;
	private final MaidPingPongDrillMode drillMode;

	public MaidPingPongData(MaidPingPongDifficulty difficulty) {
		this(difficulty, MaidPingPongDrillMode.VERSUS);
	}

	public MaidPingPongData(MaidPingPongDifficulty difficulty, MaidPingPongDrillMode drillMode) {
		this.difficulty = difficulty != null ? difficulty : MaidPingPongDifficulty.NORMAL;
		this.drillMode = drillMode != null ? drillMode : MaidPingPongDrillMode.VERSUS;
	}

	public MaidPingPongDifficulty difficulty() {
		return this.difficulty;
	}

	public MaidPingPongDrillMode drillMode() {
		return this.drillMode;
	}
}
