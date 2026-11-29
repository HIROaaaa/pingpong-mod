package com.whale.pingpong.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.util.ItemsUtil;
import com.whale.pingpong.PingPongMod;
import com.whale.pingpong.entity.PingPongBallEntity;
import com.whale.pingpong.item.ModItems;
import com.whale.pingpong.item.PingPongPaddleItem;
import com.whale.pingpong.platform.PingPongServices;
import com.whale.pingpong.util.Registrar;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

/**
 * 车万女仆联动通用初始化与网络通道（Fabric Orihime 与 Forge 官方 1.5.3 共用）。
 */
public final class MaidPingPongCompat {

	public static final Identifier MAID_DIFFICULTY_CHANNEL = PingPongMod.id("maid_pingpong_difficulty");
	private static MaidLoaderBridge bridge;

	private MaidPingPongCompat() {
	}

	public static void setBridge(MaidLoaderBridge loaderBridge) {
		bridge = loaderBridge;
	}

	public static void registerCommon(MaidLoaderBridge loaderBridge) {
		bridge = loaderBridge;
		Registrar.screenHandlerType("maid_pingpong_config", MaidPingPongConfigContainer.TYPE);
		PingPongBallEntity.registerReturnHandler((entity, stack) -> {
			if (entity instanceof EntityMaid) {
				ItemsUtil.giveItemToMaid((EntityMaid) entity, stack);
			}
		});
		com.whale.pingpong.match.ScoreboardMatchRegistry.registerMaidHooks(
				mob -> !(mob instanceof EntityMaid)
						|| MaidPingPongTask.UID.equals(((EntityMaid) mob).getTask().getUid()),
				mob -> {
					if (!(mob instanceof EntityMaid)) {
						return false;
					}
					MaidPingPongDifficulty d = ((EntityMaid) mob)
							.getOrCreateData(MaidPingPongExtension.PINGPONG_DATA, MaidPingPongData.DEFAULT).difficulty();
					return d == MaidPingPongDifficulty.LUNATIC || d == MaidPingPongDifficulty.GODLIKE;
				},
				mob -> (mob instanceof EntityMaid)
						&& ((EntityMaid) mob).getOrCreateData(MaidPingPongExtension.PINGPONG_DATA, MaidPingPongData.DEFAULT)
								.difficulty() == MaidPingPongDifficulty.GODLIKE
		);
		PingPongServices.PLATFORM.registerC2S(MAID_DIFFICULTY_CHANNEL, (server, player, buf) -> {
			int maidId = buf.readInt();
			int difficultyId = buf.readVarInt();
			int drillModeId = buf.readableBytes() > 0 ? buf.readVarInt() : MaidPingPongDrillMode.VERSUS.id;
			server.execute(() -> {
				Entity target = player.getWorld().getEntityById(maidId);
				if (target instanceof EntityMaid) {
					EntityMaid maid = (EntityMaid) target;
					if (maid.isOwner(player)) {
						MaidPingPongDifficulty diff = MaidPingPongDifficulty.byId(difficultyId);
						MaidPingPongDrillMode drill = MaidPingPongDrillMode.byId(drillModeId);
						maid.setAndSyncData(MaidPingPongExtension.PINGPONG_DATA, new MaidPingPongData(diff, drill));
					}
				}
			});
		});
	}

	public static void registerClient() {
		PingPongServices.client().registerHandledScreen(MaidPingPongConfigContainer.TYPE, MaidPingPongConfigGui::new);
	}

	public static void sendDifficulty(int maidId, MaidPingPongDifficulty difficulty) {
		sendConfig(maidId, difficulty, MaidPingPongDrillMode.VERSUS);
	}

	public static void sendConfig(int maidId, MaidPingPongDifficulty difficulty, MaidPingPongDrillMode drillMode) {
		PingPongServices.PLATFORM.sendToServer(MAID_DIFFICULTY_CHANNEL, buf -> {
			buf.writeInt(maidId);
			buf.writeVarInt(difficulty.id);
			buf.writeVarInt(drillMode.id);
		});
	}

	public static SoundEvent idleSound() {
		return bridge != null ? bridge.idleSound() : null;
	}

	public static NamedScreenHandlerFactory createTaskConfigProvider(EntityMaid maid) {
		return bridge != null ? bridge.createTaskConfigProvider(maid) : null;
	}

	public static boolean isHoldingMaidPaddle(EntityMaid maid) {
		return maid != null && maid.getMainHandStack().isOf(ModItems.MAID_PINGPONG_PADDLE);
	}

	public static boolean isPlayerHoldingAnyPaddle(net.minecraft.entity.player.PlayerEntity player) {
		return player != null && player.getMainHandStack().getItem() instanceof PingPongPaddleItem;
	}

	/** 检查女仆背包与副手内是否持有至少 1 颗乒乓球（无球则不发球）。 */
	public static boolean hasPingPongBall(EntityMaid maid) {
		if (maid == null) {
			return false;
		}
		if (maid.getOffHandStack().isOf(ModItems.PINGPONG_BALL)) {
			return true;
		}
		return bridge != null && bridge.hasPingPongBallInInv(maid);
	}

	/** 从女仆背包或副手中取出 1 颗乒乓球用于发球；没有球返回 false。 */
	public static boolean consumePingPongBall(EntityMaid maid) {
		if (maid == null) {
			return false;
		}
		ItemStack offhand = maid.getOffHandStack();
		if (offhand.isOf(ModItems.PINGPONG_BALL)) {
			offhand.decrement(1);
			return true;
		}
		return bridge != null && bridge.consumePingPongBallInInv(maid);
	}
}
