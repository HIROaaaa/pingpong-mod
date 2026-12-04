package com.whale.ballsports.neoforge;

import com.whale.ballsports.core.client.BallSportsClient;
import com.whale.ballsports.core.client.BallSportsSettingsScreen;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/**
 * NeoForge 1.21.1 客户端独立初始化：隔离所有客户端类引用，保证专用服务端不加载客户端类。
 */
public final class BallSportsNeoForgeClient {

	private BallSportsNeoForgeClient() {
	}

	public static void init(IEventBus modBus, ModContainer modContainer) {
		NeoForgeClientPlatformHelper.initModBus(modBus);
		modContainer.registerExtensionPoint(
				IConfigScreenFactory.class,
				(container, parent) -> new BallSportsSettingsScreen(parent)
		);
		BallSportsClient.init();
	}
}
