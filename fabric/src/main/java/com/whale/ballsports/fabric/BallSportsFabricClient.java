package com.whale.ballsports.fabric;

import com.whale.ballsports.core.client.BallSportsClient;
import net.fabricmc.api.ClientModInitializer;

/** Fabric 端客户端入口。 */
public final class BallSportsFabricClient implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		BallSportsClient.init();
	}
}
