package com.whale.pingpong.neoforge;

import com.whale.pingpong.client.PingPongClient;
import com.whale.pingpong.client.PingPongSettingsScreen;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/** NeoForge 1.21.1 客户端入口。 */
public final class PingPongNeoForgeClient {

	private PingPongNeoForgeClient() {
	}

	public static void init(IEventBus modBus, ModContainer modContainer) {
		NeoForgeClientPlatformHelper.initModBus(modBus);
		modContainer.registerExtensionPoint(
				IConfigScreenFactory.class,
				(container, parent) -> new PingPongSettingsScreen(parent)
		);
		PingPongClient.init();
	}
}
