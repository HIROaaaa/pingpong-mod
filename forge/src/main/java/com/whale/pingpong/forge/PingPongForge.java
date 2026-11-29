package com.whale.pingpong.forge;

import com.whale.pingpong.PingPongMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/** Forge 1.20.1 模组主入口。 */
@Mod(PingPongMod.MOD_ID)
public final class PingPongForge {

	public PingPongForge() {
		IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
		ForgePlatformHelper.initModBus(modBus);
		PingPongMod.init();
		DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> PingPongForgeClient.init(modBus));
	}
}
