package com.whale.ballsports.neoforge;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitSounds;
import com.github.tartaricacid.touhoulittlemaid.util.ItemsUtil;
import com.whale.ballsports.compat.maid.MaidLoaderBridge;
import com.whale.ballsports.compat.maid.MaidPingPongConfigContainer;
import com.whale.ballsports.core.registry.ModItems;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.neoforged.neoforge.items.wrapper.CombinedInvWrapper;

import java.util.function.Predicate;

/** NeoForge 车万女仆（Touhou Little Maid 1.5.4+）桥接实现。 */
public final class NeoForgeMaidBridge implements MaidLoaderBridge {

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
		return !consumePingPongBallStackInInv(maid).isEmpty();
	}

	@Override
	public ItemStack consumePingPongBallStackInInv(EntityMaid maid) {
		return extractOneFromInv(maid, ModItems.PINGPONG_BALL);
	}

	@Override
	public boolean hasShuttlecockInInv(EntityMaid maid) {
		return ItemsUtil.isStackIn(maid.getAvailableInv(false), stack -> stack.isOf(ModItems.SHUTTLECOCK));
	}

	@Override
	public boolean consumeShuttlecockInInv(EntityMaid maid) {
		return !consumeShuttlecockStackInInv(maid).isEmpty();
	}

	@Override
	public ItemStack consumeShuttlecockStackInInv(EntityMaid maid) {
		return extractOneFromInv(maid, ModItems.SHUTTLECOCK);
	}

	private static ItemStack extractOneFromInv(EntityMaid maid, Item item) {
		CombinedInvWrapper inv = maid.getAvailableInv(false);
		int slot = ItemsUtil.findStackSlot(inv, stack -> stack.isOf(item));
		if (slot < 0) {
			return ItemStack.EMPTY;
		}
		return inv.extractItem(slot, 1, false);
	}

	@Override
	public boolean hasItemInInv(EntityMaid maid, Item item) {
		if (maid == null || item == null) {
			return false;
		}
		return ItemsUtil.isStackIn(maid.getAvailableInv(false), stack -> stack.isOf(item));
	}

	@Override
	public int countMatchingInInv(EntityMaid maid, Predicate<ItemStack> predicate) {
		if (maid == null || predicate == null) {
			return 0;
		}
		ItemStack off = maid.getOffHandStack();
		ItemStack main = maid.getMainHandStack();
		CombinedInvWrapper inv = maid.getAvailableInv(false);
		int total = 0;
		for (int i = 0; i < inv.getSlots(); i++) {
			ItemStack stack = inv.getStackInSlot(i);
			if (stack.isEmpty() || stack == off || stack == main) {
				continue;
			}
			if (predicate.test(stack)) {
				total += stack.getCount();
			}
		}
		return total;
	}

	@Override
	public int reclaimMatchingInInv(EntityMaid maid, Predicate<ItemStack> predicate, int remainingKeepBudget) {
		if (maid == null || predicate == null) {
			return 0;
		}
		CombinedInvWrapper inv = maid.getAvailableInv(false);
		int removed = 0;
		int keepLeft = Math.max(0, remainingKeepBudget);
		for (int i = 0; i < inv.getSlots(); i++) {
			ItemStack stack = inv.getStackInSlot(i);
			if (stack.isEmpty() || !predicate.test(stack)) {
				continue;
			}
			int count = stack.getCount();
			if (keepLeft > 0) {
				int allow = Math.min(keepLeft, count);
				keepLeft -= allow;
				int toExtract = count - allow;
				if (toExtract > 0) {
					inv.extractItem(i, toExtract, false);
					removed += toExtract;
				}
			} else {
				inv.setStackInSlot(i, ItemStack.EMPTY);
				removed += count;
			}
		}
		return removed;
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
