package com.whale.ballsports.forge;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitSounds;
import com.github.tartaricacid.touhoulittlemaid.util.ItemsUtil;
import com.whale.ballsports.compat.maid.MaidLoaderBridge;
import com.whale.ballsports.compat.maid.MaidPingPongConfigContainer;
import com.whale.ballsports.core.registry.ModItems;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraftforge.items.wrapper.CombinedInvWrapper;

/** Forge 车万女仆（Touhou Little Maid 1.5.3）桥接实现。 */
public final class ForgeMaidBridge implements MaidLoaderBridge {

	@Override
	public SoundEvent idleSound() {
		return InitSounds.MAID_IDLE.get();
	}

	@Override
	public boolean hasPingPongBallInInv(EntityMaid maid) {
		return ItemsUtil.isStackIn(maid.getAvailableInv(false), stack -> stack.isOf(ModItems.PINGPONG_BALL));
	}

	@Override
	public boolean consumePingPongBallInInv(EntityMaid maid) {
		CombinedInvWrapper inv = maid.getAvailableInv(false);
		int slot = ItemsUtil.findStackSlot(inv, stack -> stack.isOf(ModItems.PINGPONG_BALL));
		if (slot < 0) {
			return false;
		}
		return !inv.extractItem(slot, 1, false).isEmpty();
	}

	@Override
	public boolean hasShuttlecockInInv(EntityMaid maid) {
		return ItemsUtil.isStackIn(maid.getAvailableInv(false), stack -> stack.isOf(ModItems.SHUTTLECOCK));
	}

	@Override
	public boolean consumeShuttlecockInInv(EntityMaid maid) {
		CombinedInvWrapper inv = maid.getAvailableInv(false);
		int slot = ItemsUtil.findStackSlot(inv, stack -> stack.isOf(ModItems.SHUTTLECOCK));
		if (slot < 0) {
			return false;
		}
		return !inv.extractItem(slot, 1, false).isEmpty();
	}

	@Override
	public NamedScreenHandlerFactory createTaskConfigProvider(EntityMaid maid) {
		final int entityId = maid.getId();
		return new NamedScreenHandlerFactory() {
			@Override
			public Text getDisplayName() {
				return Text.translatable("gui.ballsports.maid.difficulty.title");
			}

			@Override
			public ScreenHandler createMenu(int syncId, PlayerInventory inv, PlayerEntity player) {
				return new MaidPingPongConfigContainer(syncId, inv, entityId);
			}
		};
	}
}
