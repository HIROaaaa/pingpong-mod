package com.whale.ballsports.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.sound.SoundEvent;

/**
 * 车万女仆（Fabric Orihime / Forge 官方版）极薄差异桥接。
 */
public interface MaidLoaderBridge {

	SoundEvent idleSound();

	boolean hasPingPongBallInInv(EntityMaid maid);

	boolean consumePingPongBallInInv(EntityMaid maid);

	boolean hasShuttlecockInInv(EntityMaid maid);

	boolean consumeShuttlecockInInv(EntityMaid maid);

	NamedScreenHandlerFactory createTaskConfigProvider(EntityMaid maid);
}
