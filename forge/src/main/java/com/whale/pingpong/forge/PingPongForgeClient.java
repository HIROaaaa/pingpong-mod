package com.whale.pingpong.forge;

import com.whale.pingpong.client.PingPongClient;
import com.whale.pingpong.client.PingPongSettingsScreen;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;

/** Forge 1.20.1 客户端入口（仅在 Dist.CLIENT 下加载）。 */
public final class PingPongForgeClient {

	private PingPongForgeClient() {
	}

	public static void init(IEventBus modBus) {
		ForgeClientPlatformHelper.initModBus(modBus);
		ModLoadingContext.get().registerExtensionPoint(
				ConfigScreenHandler.ConfigScreenFactory.class,
				() -> new ConfigScreenHandler.ConfigScreenFactory(
						(mc, parent) -> new PingPongSettingsScreen(parent))
		);
		PingPongClient.init();
	}
}
