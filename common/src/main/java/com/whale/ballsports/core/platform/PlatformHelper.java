package com.whale.ballsports.core.platform;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.nio.file.Path;
import java.util.Collection;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 通用端平台服务接口（由 Fabric / Forge / NeoForge 各自通过 SPI 实现）。
 * 让 common 模块完全不依赖任何单一加载器 API。
 */
public interface PlatformHelper {

	@FunctionalInterface
	interface ExtendedScreenFactory<T extends ScreenHandler> {
		T create(int syncId, PlayerInventory inventory, PacketByteBuf buf);
	}

	@FunctionalInterface
	interface C2SHandler {
		void handle(MinecraftServer server, ServerPlayerEntity player, PacketByteBuf buf);
	}

	@FunctionalInterface
	interface BlockBreakGuard {
		boolean allowBreak(World world, PlayerEntity player, BlockPos pos, BlockState state, BlockEntity blockEntity);
	}

	String loaderName();

	boolean isModLoaded(String modId);

	String modVersion();

	Path configDir();

	Item registerItem(String path, Item value);

	Block registerBlock(String path, Block value);

	<T extends EntityType<?>> T registerEntityType(String path, T value);

	<T extends BlockEntity> BlockEntityType<T> registerBlockEntityType(String path, BlockEntityType<T> value);

	ItemGroup registerItemGroup(String path, ItemGroup value);

	<T extends ScreenHandler> ScreenHandlerType<T> registerScreenHandlerType(String path, ScreenHandlerType<T> value);

	default void registerItem(String path, Supplier<Item> factory, Consumer<Item> setter) {
		setter.accept(registerItem(path, factory.get()));
	}

	default void registerBlock(String path, Supplier<Block> factory, Consumer<Block> setter) {
		setter.accept(registerBlock(path, factory.get()));
	}

	default <T extends EntityType<?>> void registerEntityType(String path, Supplier<T> factory, Consumer<T> setter) {
		setter.accept(registerEntityType(path, factory.get()));
	}

	default <T extends BlockEntity> void registerBlockEntityType(String path, Supplier<BlockEntityType<T>> factory,
																   Consumer<BlockEntityType<T>> setter) {
		setter.accept(registerBlockEntityType(path, factory.get()));
	}

	default void registerItemGroup(String path, Supplier<ItemGroup> factory, Consumer<ItemGroup> setter) {
		setter.accept(registerItemGroup(path, factory.get()));
	}

	default <T extends ScreenHandler> void registerScreenHandlerType(String path, Supplier<ScreenHandlerType<T>> factory,
																	 Consumer<ScreenHandlerType<T>> setter) {
		setter.accept(registerScreenHandlerType(path, factory.get()));
	}

	<T extends Entity> EntityType<T> createEntityType(EntityType.EntityFactory<T> factory,
													  SpawnGroup group,
													  float width, float height,
													  int trackRangeBlocks, int trackedUpdateRate);

	<T extends BlockEntity> BlockEntityType<T> createBlockEntityType(BiFunction<BlockPos, BlockState, T> factory,
																	 Block... blocks);

	ItemGroup createItemGroup(Supplier<ItemStack> icon, Text displayName, Consumer<ItemGroup.Entries> entriesFiller);

	<T extends ScreenHandler> ScreenHandlerType<T> createExtendedScreenHandlerType(ExtendedScreenFactory<T> factory);

	void openExtendedScreen(ServerPlayerEntity player, NamedScreenHandlerFactory factory,
							Consumer<PacketByteBuf> extraDataWriter);

	void registerC2S(Identifier channel, C2SHandler handler);

	void sendToServer(Identifier channel, Consumer<PacketByteBuf> writer);

	boolean canSendToPlayer(ServerPlayerEntity player, Identifier channel);

	void sendToPlayer(ServerPlayerEntity player, Identifier channel, Consumer<PacketByteBuf> writer);

	Collection<ServerPlayerEntity> trackingPlayers(Entity entity);

	void registerCommonSetup(Runnable action);

	void registerServerPlayerJoin(Consumer<ServerPlayerEntity> handler);

	void registerServerPlayerDisconnect(BiConsumer<MinecraftServer, ServerPlayerEntity> handler);

	void registerPlayerBlockBreakBefore(BlockBreakGuard guard);

	void registerEndServerTick(Consumer<MinecraftServer> handler);

	void registerServerCommand(Consumer<com.mojang.brigadier.CommandDispatcher<net.minecraft.server.command.ServerCommandSource>> registrar);

	default void registerMatchBallAntiDupeHooks() {
	}

	void initOptionalMaidCommon();
}
