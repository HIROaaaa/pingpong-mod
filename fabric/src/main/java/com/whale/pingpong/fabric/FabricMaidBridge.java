package com.whale.pingpong.fabric;

import cn.sh1rocu.touhoulittlemaid.util.itemhandler.CombinedInvWrapper;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitSounds;
import com.github.tartaricacid.touhoulittlemaid.util.ItemsUtil;
import com.whale.pingpong.compat.maid.MaidLoaderBridge;
import com.whale.pingpong.compat.maid.MaidPingPongConfigContainer;
import com.whale.pingpong.item.ModItems;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;

/** Fabric Orihime 车万女仆（1.21.1）桥接实现。 */
public final class FabricMaidBridge implements MaidLoaderBridge {

	public static void initCommon() {
		com.whale.pingpong.compat.maid.MaidPingPongCompat.registerCommon(new FabricMaidBridge());
	}

	@Override
	public SoundEvent idleSound() {
		return InitSounds.MAID_IDLE;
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
	public NamedScreenHandlerFactory createTaskConfigProvider(EntityMaid maid) {
		final int entityId = maid.getId();
		return new ExtendedScreenHandlerFactory<byte[]>() {
			@Override
			public byte[] getScreenOpeningData(ServerPlayerEntity player) {
				PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer(4));
				try {
					buf.writeInt(entityId);
					byte[] bytes = new byte[buf.readableBytes()];
					buf.readBytes(bytes);
					return bytes;
				} finally {
					buf.release();
				}
			}

			@Override
			public Text getDisplayName() {
				return Text.translatable("gui.pingpong.maid.difficulty.title");
			}

			@Override
			public ScreenHandler createMenu(int syncId, PlayerInventory inv, PlayerEntity player) {
				return new MaidPingPongConfigContainer(syncId, inv, entityId);
			}

			@Override
			public boolean shouldCloseCurrentScreen() {
				return false;
			}
		};
	}
}
