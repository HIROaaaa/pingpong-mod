package com.whale.ballsports.neoforge;

import com.whale.ballsports.BallSportsMod;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;

/**
 * NeoForge 1.21.1 主模组入口（零硬性依赖车万女仆 / playerAnimator）。
 */
@Mod(BallSportsMod.MOD_ID)
public final class BallSportsNeoForge {

	public BallSportsNeoForge(IEventBus modBus, ModContainer modContainer) {
		NeoForgePlatformHelper.initModBus(modBus);
		if (FMLEnvironment.dist.isClient()) {
			BallSportsNeoForgeClient.init(modBus, modContainer);
		}
		BallSportsMod.init();
	}
}
