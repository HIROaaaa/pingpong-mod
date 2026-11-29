package com.whale.pingpong.neoforge;

import com.whale.pingpong.PingPongMod;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;

/** NeoForge 1.21.1 模组主入口。 */
@Mod(PingPongMod.MOD_ID)
public final class PingPongNeoForge {

	public PingPongNeoForge(IEventBus modBus, ModContainer modContainer) {
		NeoForgePlatformHelper.initModBus(modBus);
		PingPongMod.init();
		if (FMLEnvironment.dist == Dist.CLIENT) {
			PingPongNeoForgeClient.init(modBus, modContainer);
		}
	}
}
