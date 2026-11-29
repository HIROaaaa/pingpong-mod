package com.whale.pingpong;

import com.whale.pingpong.block.ModBlocks;
import com.whale.pingpong.entity.ModEntities;
import com.whale.pingpong.item.ModItemGroups;
import com.whale.pingpong.item.ModItems;
import com.whale.pingpong.item.PingPongPaddleItem;
import com.whale.pingpong.net.ModNetworking;
import com.whale.pingpong.platform.PingPongServices;
import com.whale.pingpong.server.PaddlePoseTracker;
import com.whale.pingpong.util.PlayerHand;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * 乒乓球 Mod 跨加载器通用主入口（Fabric / Forge / NeoForge 共用）。
 */
public final class PingPongMod {
	public static final String MOD_ID = "pingpong";
	public static final Logger LOGGER = LoggerFactory.getLogger("PingPong");

	private static boolean initialized;

	private PingPongMod() {
	}

	/** 从当前加载器元数据动态读取版本号，用于 `/pingpong diag` 排查。 */
	public static String version() {
		return PingPongServices.PLATFORM.modVersion();
	}

	/** 统一构造 Identifier，避免到处写字符串。 */
	public static Identifier id(String path) {
		return Identifier.of(MOD_ID, path);
	}

	/** 由各加载器主入口调用一次，顺序触发注册、网络、事件与可选联动。 */
	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;

		ModItems.register();
		ModBlocks.register();
		ModItemGroups.register();
		ModEntities.register();
		ModNetworking.registerCommon();
		PingPongServices.PLATFORM.registerCommonSetup(() ->
				net.minecraft.block.cauldron.CauldronBehavior.WATER_CAULDRON_BEHAVIOR.map().put(
						ModItems.PINGPONG_PADDLE,
						(state, world, pos, player, hand, stack) -> {
							if (!stack.contains(net.minecraft.component.DataComponentTypes.DYED_COLOR)) {
								return net.minecraft.util.ActionResult.PASS_TO_DEFAULT_BLOCK_ACTION;
							}
							if (!world.isClient) {
								stack.remove(net.minecraft.component.DataComponentTypes.DYED_COLOR);
								net.minecraft.block.LeveledCauldronBlock.decrementFluidLevel(state, world, pos);
							}
							return net.minecraft.util.ActionResult.SUCCESS;
						}));
		registerServerEvents();
		if (PingPongServices.PLATFORM.isModLoaded("touhou_little_maid")) {
			PingPongServices.PLATFORM.initOptionalMaidCommon();
		}

		LOGGER.info("[pingpong] 乒乓球 Mod {} ({}) 已加载：服务端权威物理 + 马格努斯效应",
				version(), PingPongServices.PLATFORM.loaderName());
	}

	/** 玩家进出服务器、挖块拦截与持拍移速加成。 */
	private static void registerServerEvents() {
		PingPongServices.PLATFORM.registerServerPlayerJoin(joined -> {
			for (ServerPlayerEntity other : PingPongServices.PLATFORM.trackingPlayers(joined)) {
				PaddlePoseTracker.State state = PaddlePoseTracker.get(other);
				ModNetworking.sendPaddlePose(joined, other, state);
			}
			ModNetworking.sendPaddlePose(joined, joined, PaddlePoseTracker.get(joined));
		});

		PingPongServices.PLATFORM.registerServerPlayerDisconnect((server, player) -> {
			PaddlePoseTracker.forget(player.getUuid());
			com.whale.pingpong.match.ScoreboardMatchRegistry.notifyPlayerDisconnect(server, player);
		});

		// 手持球拍时禁止破坏方块（服务端权威兜底）
		PingPongServices.PLATFORM.registerPlayerBlockBreakBefore(
				(world, player, pos, state, blockEntity) -> !PingPongPaddleItem.isHoldingAnyPaddle(player));

		// 手里没拿球拍时把姿态复位，并根据持拍移速设置施加等效速度属性倍率
		PingPongServices.PLATFORM.registerEndServerTick(server -> {
			for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
				PaddlePoseTracker.State state = PaddlePoseTracker.get(player);
				boolean holdingMain = player.getMainHandStack().getItem() instanceof PingPongPaddleItem;
				updatePaddleSpeedModifier(player, holdingMain ? state.paddleSpeedLevel : 0);

				if (holdingMain) {
					continue;
				}
				if (state.hand == PlayerHand.FOREHAND
						&& state.tilt == 0.0F && state.sideTilt == 0.0F
						&& state.swingUntil <= player.getWorld().getTime()) {
					continue;
				}
				state.hand = PlayerHand.FOREHAND;
				state.tilt = 0.0F;
				state.sideTilt = 0.0F;
				state.swingUntil = 0L;
				state.swingPower = 0.0F;
				PaddlePoseTracker.broadcast(server, player, true);
			}
		});
	}

	private static final Identifier PADDLE_SPEED_MODIFIER_ID = id("paddle_speed");

	private static void updatePaddleSpeedModifier(ServerPlayerEntity player, int level) {
		EntityAttributeInstance attr = player.getAttributeInstance(EntityAttributes.MOVEMENT_SPEED);
		if (attr == null) {
			return;
		}
		int clamped = Math.max(0, Math.min(4, level));
		double targetAmount = clamped * 0.20;
		EntityAttributeModifier existing = attr.getModifier(PADDLE_SPEED_MODIFIER_ID);
		if (clamped == 0) {
			if (existing != null) {
				attr.removeModifier(PADDLE_SPEED_MODIFIER_ID);
			}
			return;
		}
		if (existing != null && Math.abs(existing.value() - targetAmount) < 1.0e-6) {
			return;
		}
		if (existing != null) {
			attr.removeModifier(PADDLE_SPEED_MODIFIER_ID);
		}
		attr.addTemporaryModifier(new EntityAttributeModifier(
				PADDLE_SPEED_MODIFIER_ID,
				targetAmount,
				EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
	}
}
