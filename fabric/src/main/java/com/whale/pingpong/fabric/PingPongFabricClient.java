package com.whale.pingpong.fabric;

import com.whale.pingpong.client.PingPongClient;
import net.fabricmc.api.ClientModInitializer;

/** Fabric 端客户端入口。 */
public final class PingPongFabricClient implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		PingPongClient.init();
	}
}
