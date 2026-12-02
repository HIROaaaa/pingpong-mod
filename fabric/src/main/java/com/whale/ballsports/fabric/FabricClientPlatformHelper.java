package com.whale.ballsports.fabric;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.whale.ballsports.core.platform.ClientPlatformHelper;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.color.item.ItemColorProvider;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreens;
import net.minecraft.client.gui.screen.ingame.ScreenHandlerProvider;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.item.Item;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.util.Identifier;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/** Fabric 1.20.1 客户端平台服务实现。 */
public final class FabricClientPlatformHelper implements ClientPlatformHelper {

	@Override
	public void registerS2C(Identifier channel, Consumer<PacketByteBuf> handler) {
		ClientPlayNetworking.registerGlobalReceiver(channel, (client, netHandler, buf, sender) ->
				handler.accept(buf));
	}

	@Override
	public void registerBlockCutout(Block block) {
		BlockRenderLayerMap.INSTANCE.putBlock(block, RenderLayer.getCutout());
	}

	@Override
	public void registerKeyBinding(KeyBinding key) {
		KeyBindingHelper.registerKeyBinding(key);
	}

	@Override
	public <T extends Entity> void registerEntityRenderer(EntityType<T> type, EntityRendererFactory<T> factory) {
		EntityRendererRegistry.register(type, factory);
	}

	@Override
	public <T extends BlockEntity> void registerBlockEntityRenderer(BlockEntityType<T> type,
																	BlockEntityRendererFactory<T> factory) {
		BlockEntityRendererRegistry.register(type, factory);
	}

	@Override
	public void registerItemColor(ItemColorProvider provider, Item... items) {
		ColorProviderRegistry.ITEM.register(provider, items);
	}

	@Override
	public <M extends ScreenHandler, U extends Screen & ScreenHandlerProvider<M>> void registerHandledScreen(
			ScreenHandlerType<M> type, ScreenFactory<M, U> factory) {
		HandledScreens.register(type, factory::create);
	}

	@Override
	public void registerHudRender(BiConsumer<DrawContext, Float> handler) {
		HudRenderCallback.EVENT.register(handler::accept);
	}

	@Override
	public void registerEndClientTick(Consumer<MinecraftClient> handler) {
		ClientTickEvents.END_CLIENT_TICK.register(handler::accept);
	}

	@Override
	public void registerClientJoin(Runnable handler) {
		ClientPlayConnectionEvents.JOIN.register((netHandler, sender, client) -> handler.run());
	}

	@Override
	public void registerClientDisconnect(Runnable handler) {
		ClientPlayConnectionEvents.DISCONNECT.register((netHandler, client) -> handler.run());
	}

	@Override
	public void registerDiagCommand(Function<String, Integer> diagRunner, Function<Float, Integer> bendRunner) {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
				dispatcher.register(ClientCommandManager.literal("ballsports")
						.then(ClientCommandManager.literal("diag")
								.executes(ctx -> diagRunner.apply(""))
								.then(ClientCommandManager.argument("note", StringArgumentType.greedyString())
										.executes(ctx -> diagRunner.apply(StringArgumentType.getString(ctx, "note")))))
						.then(ClientCommandManager.literal("bend")
								.then(ClientCommandManager.argument("degrees", FloatArgumentType.floatArg(-1.0F, 180.0F))
										.executes(ctx -> bendRunner.apply(FloatArgumentType.getFloat(ctx, "degrees")))))));
	}

	@Override
	public void registerPaddleModelWrapper() {
		PaddleModelPlugin.register();
	}

	@Override
	public void initOptionalMaidClient() {
		com.whale.ballsports.compat.maid.MaidPingPongCompat.registerClient();
	}
}
