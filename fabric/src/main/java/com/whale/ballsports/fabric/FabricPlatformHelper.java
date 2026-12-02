package com.whale.ballsports.fabric;

import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.core.platform.PlatformHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.nio.file.Path;
import java.util.Collection;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Fabric 1.20.1 平台服务实现。 */
public final class FabricPlatformHelper implements PlatformHelper {

	@Override
	public String loaderName() {
		return "Fabric";
	}

	@Override
	public boolean isModLoaded(String modId) {
		return FabricLoader.getInstance().isModLoaded(modId);
	}

	@Override
	public String modVersion() {
		try {
			return FabricLoader.getInstance()
					.getModContainer(BallSportsMod.MOD_ID)
					.map(c -> c.getMetadata().getVersion().getFriendlyString())
					.orElse("unknown");
		} catch (Throwable ignored) {
			return "unknown";
		}
	}

	@Override
	public Path configDir() {
		return FabricLoader.getInstance().getConfigDir();
	}

	@Override
	public Item registerItem(String path, Item value) {
		return Registry.register(Registries.ITEM, BallSportsMod.id(path), value);
	}

	@Override
	public Block registerBlock(String path, Block value) {
		return Registry.register(Registries.BLOCK, BallSportsMod.id(path), value);
	}

	@Override
	public <T extends EntityType<?>> T registerEntityType(String path, T value) {
		return Registry.register(Registries.ENTITY_TYPE, BallSportsMod.id(path), value);
	}

	@Override
	public <T extends BlockEntity> BlockEntityType<T> registerBlockEntityType(String path, BlockEntityType<T> value) {
		return Registry.register(Registries.BLOCK_ENTITY_TYPE, BallSportsMod.id(path), value);
	}

	@Override
	public ItemGroup registerItemGroup(String path, ItemGroup value) {
		return Registry.register(Registries.ITEM_GROUP, BallSportsMod.id(path), value);
	}

	@Override
	public <T extends ScreenHandler> ScreenHandlerType<T> registerScreenHandlerType(String path, ScreenHandlerType<T> value) {
		return Registry.register(Registries.SCREEN_HANDLER, BallSportsMod.id(path), value);
	}

	@Override
	public <T extends Entity> EntityType<T> createEntityType(EntityType.EntityFactory<T> factory,
															 SpawnGroup group,
															 float width, float height,
															 int trackRangeBlocks, int trackedUpdateRate) {
		return FabricEntityTypeBuilder.<T>create(group, factory)
				.dimensions(EntityDimensions.fixed(width, height))
				.trackRangeBlocks(trackRangeBlocks)
				.trackedUpdateRate(trackedUpdateRate)
				.build();
	}

	@Override
	public <T extends BlockEntity> BlockEntityType<T> createBlockEntityType(
			BiFunction<BlockPos, BlockState, T> factory, Block... blocks) {
		return FabricBlockEntityTypeBuilder.create(factory::apply, blocks).build();
	}

	@Override
	public ItemGroup createItemGroup(Supplier<ItemStack> icon, Text displayName, Consumer<ItemGroup.Entries> entriesFiller) {
		return FabricItemGroup.builder()
				.icon(icon)
				.displayName(displayName)
				.entries((ctx, entries) -> entriesFiller.accept(entries))
				.build();
	}

	@Override
	public <T extends ScreenHandler> ScreenHandlerType<T> createExtendedScreenHandlerType(ExtendedScreenFactory<T> factory) {
		return new ExtendedScreenHandlerType<T>(factory::create);
	}

	@Override
	public void openExtendedScreen(ServerPlayerEntity player, final NamedScreenHandlerFactory factory,
								   final Consumer<PacketByteBuf> extraDataWriter) {
		player.openHandledScreen(new ExtendedScreenHandlerFactory() {
			@Override
			public void writeScreenOpeningData(ServerPlayerEntity p, PacketByteBuf buf) {
				extraDataWriter.accept(buf);
			}

			@Override
			public Text getDisplayName() {
				return factory.getDisplayName();
			}

			@Override
			public ScreenHandler createMenu(int syncId, PlayerInventory inv, PlayerEntity p) {
				return factory.createMenu(syncId, inv, p);
			}
		});
	}

	@Override
	public void registerC2S(Identifier channel, C2SHandler handler) {
		ServerPlayNetworking.registerGlobalReceiver(channel, (server, player, netHandler, buf, sender) ->
				handler.handle(server, player, buf));
	}

	@Override
	public void sendToServer(Identifier channel, Consumer<PacketByteBuf> writer) {
		PacketByteBuf buf = PacketByteBufs.create();
		writer.accept(buf);
		ClientPlayNetworking.send(channel, buf);
	}

	@Override
	public boolean canSendToPlayer(ServerPlayerEntity player, Identifier channel) {
		return ServerPlayNetworking.canSend(player, channel);
	}

	@Override
	public void sendToPlayer(ServerPlayerEntity player, Identifier channel, Consumer<PacketByteBuf> writer) {
		PacketByteBuf buf = PacketByteBufs.create();
		writer.accept(buf);
		ServerPlayNetworking.send(player, channel, buf);
	}

	@Override
	public Collection<ServerPlayerEntity> trackingPlayers(Entity entity) {
		return PlayerLookup.tracking(entity);
	}

	@Override
	public void registerCommonSetup(Runnable action) {
		action.run();
	}

	@Override
	public void registerServerPlayerJoin(Consumer<ServerPlayerEntity> handler) {
		ServerPlayConnectionEvents.JOIN.register((netHandler, sender, server) ->
				handler.accept(netHandler.getPlayer()));
	}

	@Override
	public void registerServerPlayerDisconnect(BiConsumer<MinecraftServer, ServerPlayerEntity> handler) {
		ServerPlayConnectionEvents.DISCONNECT.register((netHandler, server) ->
				handler.accept(server, netHandler.getPlayer()));
	}

	@Override
	public void registerPlayerBlockBreakBefore(BlockBreakGuard guard) {
		PlayerBlockBreakEvents.BEFORE.register(guard::allowBreak);
	}

	@Override
	public void registerEndServerTick(Consumer<MinecraftServer> handler) {
		ServerTickEvents.END_SERVER_TICK.register(handler::accept);
	}

	@Override
	public void registerServerCommand(
			Consumer<com.mojang.brigadier.CommandDispatcher<net.minecraft.server.command.ServerCommandSource>> registrar) {
		net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register(
				(dispatcher, registryAccess, environment) -> registrar.accept(dispatcher));
	}

	@Override
	public void initOptionalMaidCommon() {
		com.whale.ballsports.compat.maid.MaidPingPongCompat.registerCommon(new FabricMaidBridge());
	}
}
