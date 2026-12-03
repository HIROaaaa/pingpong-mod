package com.whale.ballsports.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.sound.SoundEvent;

import java.util.function.Predicate;

/**
 * 车万女仆（Fabric Orihime / Forge 官方版）极薄差异桥接。
 */
public interface MaidLoaderBridge {

	SoundEvent idleSound();

	boolean hasPingPongBallInInv(EntityMaid maid);

	boolean consumePingPongBallInInv(EntityMaid maid);

	default ItemStack consumePingPongBallStackInInv(EntityMaid maid) {
		return consumePingPongBallInInv(maid) ? ItemStack.EMPTY : ItemStack.EMPTY;
	}

	boolean hasShuttlecockInInv(EntityMaid maid);

	boolean consumeShuttlecockInInv(EntityMaid maid);

	default ItemStack consumeShuttlecockStackInInv(EntityMaid maid) {
		return consumeShuttlecockInInv(maid) ? ItemStack.EMPTY : ItemStack.EMPTY;
	}

	default boolean hasItemInInv(EntityMaid maid, Item item) {
		return false;
	}

	default int countMatchingInInv(EntityMaid maid, Predicate<ItemStack> predicate) {
		return 0;
	}

	default int reclaimMatchingInInv(EntityMaid maid, Predicate<ItemStack> predicate, int remainingKeepBudget) {
		return 0;
	}

	NamedScreenHandlerFactory createTaskConfigProvider(EntityMaid maid);
}
