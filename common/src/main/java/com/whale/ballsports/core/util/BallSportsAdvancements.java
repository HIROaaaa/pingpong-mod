package com.whale.ballsports.core.util;

import com.whale.ballsports.BallSportsMod;
import net.minecraft.advancement.AdvancementEntry;
import net.minecraft.advancement.AdvancementProgress;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

/**
 * 模组进度成就触发工具：通过原版 {@code AdvancementTracker} 按标识符授予指定条件。
 */
public final class BallSportsAdvancements {

	private BallSportsAdvancements() {
	}

	public static void grant(ServerPlayerEntity player, String idPath) {
		if (player == null || idPath == null || idPath.isEmpty()) {
			return;
		}
		MinecraftServer server = player.getServer();
		if (server == null) {
			return;
		}
		Identifier id = BallSportsMod.id(idPath);
		AdvancementEntry advancement = server.getAdvancementLoader().get(id);
		if (advancement == null) {
			return;
		}
		AdvancementProgress progress = player.getAdvancementTracker().getProgress(advancement);
		if (progress.isDone()) {
			return;
		}
		for (String criterion : progress.getUnobtainedCriteria()) {
			player.getAdvancementTracker().grantCriterion(advancement, criterion);
		}
	}
}
