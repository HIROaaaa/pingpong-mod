package com.whale.ballsports.forge;

import com.whale.ballsports.core.client.BallSportsClient;
import com.whale.ballsports.core.client.BallSportsSettingsScreen;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;

/** Forge 1.20.1 客户端入口（仅在 Dist.CLIENT 下加载）。 */
public final class BallSportsForgeClient {

	private BallSportsForgeClient() {
	}

	public static void init(IEventBus modBus) {
		ForgeClientPlatformHelper.initModBus(modBus);
		ModLoadingContext.get().registerExtensionPoint(
				ConfigScreenHandler.ConfigScreenFactory.class,
				() -> new ConfigScreenHandler.ConfigScreenFactory(
						(mc, parent) -> new BallSportsSettingsScreen(parent))
		);
		BallSportsClient.init();
	}
}
