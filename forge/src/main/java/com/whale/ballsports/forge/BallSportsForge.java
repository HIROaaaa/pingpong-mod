package com.whale.ballsports.forge;

import com.whale.ballsports.BallSportsMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/** Forge 1.20.1 模组主入口。 */
@Mod(BallSportsMod.MOD_ID)
public final class BallSportsForge {

	public BallSportsForge() {
		IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
		ForgePlatformHelper.initModBus(modBus);
		BallSportsMod.init();
		DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> BallSportsForgeClient.init(modBus));
	}
}
