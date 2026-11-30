package com.whale.pingpong.platform;

import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.color.item.ItemColorProvider;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.ScreenHandlerProvider;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 客户端平台服务接口（仅客户端调用，由 Fabric / Forge / NeoForge 各自通过 SPI 实现）。
 */
public interface ClientPlatformHelper {

	@FunctionalInterface
	interface ScreenFactory<M extends ScreenHandler, U extends Screen & ScreenHandlerProvider<M>> {
		U create(M handler, PlayerInventory inventory, Text title);
	}

	void registerS2C(Identifier channel, Consumer<PacketByteBuf> handler);

	void registerBlockCutout(Block block);

	default void registerBlockCutout(Supplier<Block> block) {
		registerBlockCutout(block.get());
	}

	void registerKeyBinding(KeyBinding key);

	<T extends Entity> void registerEntityRenderer(EntityType<T> type, EntityRendererFactory<T> factory);

	default <T extends Entity> void registerEntityRenderer(Supplier<EntityType<T>> type, EntityRendererFactory<T> factory) {
		registerEntityRenderer(type.get(), factory);
	}

	<T extends BlockEntity> void registerBlockEntityRenderer(BlockEntityType<T> type,
															 BlockEntityRendererFactory<T> factory);

	default <T extends BlockEntity> void registerBlockEntityRenderer(Supplier<BlockEntityType<T>> type,
																	 BlockEntityRendererFactory<T> factory) {
		registerBlockEntityRenderer(type.get(), factory);
	}

	void registerItemColor(ItemColorProvider provider, Item... items);

	default void registerItemColor(ItemColorProvider provider, Supplier<Item> item) {
		registerItemColor(provider, item.get());
	}

	<M extends ScreenHandler, U extends Screen & ScreenHandlerProvider<M>> void registerHandledScreen(
			ScreenHandlerType<M> type, ScreenFactory<M, U> factory);

	default <M extends ScreenHandler, U extends Screen & ScreenHandlerProvider<M>> void registerHandledScreen(
			Supplier<ScreenHandlerType<M>> type, ScreenFactory<M, U> factory) {
		registerHandledScreen(type.get(), factory);
	}

	void registerHudRender(BiConsumer<DrawContext, Float> handler);

	void registerEndClientTick(Consumer<MinecraftClient> handler);

	void registerClientJoin(Runnable handler);

	void registerClientDisconnect(Runnable handler);

	void registerPingPongDiagCommand(Function<String, Integer> diagRunner, Function<Float, Integer> bendRunner);

	void registerPaddleModelWrapper();

	void initOptionalMaidClient();
}
