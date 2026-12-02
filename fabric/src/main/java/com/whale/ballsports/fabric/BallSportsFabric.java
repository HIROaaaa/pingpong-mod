package com.whale.ballsports.fabric;

import com.whale.ballsports.BallSportsMod;
import net.fabricmc.api.ModInitializer;

/** Fabric 端主入口。 */
public final class BallSportsFabric implements ModInitializer {

	@Override
	public void onInitialize() {
		BallSportsMod.init();
	}
}
