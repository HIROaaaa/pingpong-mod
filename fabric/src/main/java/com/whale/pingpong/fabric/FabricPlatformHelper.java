package com.whale.pingpong.fabric;

import com.whale.pingpong.PingPongMod;
import com.whale.pingpong.net.PingPongRawPayload;
import com.whale.pingpong.platform.PlatformHelper;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.fabricmc.loader.api.FabricLoader;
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
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Fabric 1.21.1 平台服务实现（使用 1.21 CustomPayload 统一载荷）。 */
public final class FabricPlatformHelper implements PlatformHelper {

	private static final Map<Identifier, C2SHandler> C2S_HANDLERS = new ConcurrentHashMap<>();
	private static boolean payloadsRegistered;

	static synchronized void ensurePayloadsRegistered() {
		if (payloadsRegistered) {
			return;
		}
		payloadsRegistered = true;
		PayloadTypeRegistry.playC2S().register(PingPongRawPayload.ID, PingPongRawPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(PingPongRawPayload.ID, PingPongRawPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(PingPongRawPayload.ID, (payload, context) -> {
			C2SHandler handler = C2S_HANDLERS.get(payload.channel());
			if (handler != null) {
				PacketByteBuf buf = new PacketByteBuf(Unpooled.wrappedBuffer(payload.data()));
				try {
					handler.handle(context.server(), context.player(), buf);
				} finally {
					buf.release();
				}
			}
		});
	}

	private static byte[] serialize(Consumer<PacketByteBuf> writer) {
		PacketByteBuf buf = new PacketByteBuf(Unpooled.buffer());
		try {
			writer.accept(buf);
			byte[] bytes = new byte[buf.readableBytes()];
			buf.readBytes(bytes);
			return bytes;
		} finally {
			buf.release();
		}
	}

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
					.getModContainer(PingPongMod.MOD_ID)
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
		return Registry.register(Registries.ITEM, PingPongMod.id(path), value);
	}

	@Override
	public Block registerBlock(String path, Block value) {
		return Registry.register(Registries.BLOCK, PingPongMod.id(path), value);
	}

	@Override
	public <T extends EntityType<?>> T registerEntityType(String path, T value) {
		return Registry.register(Registries.ENTITY_TYPE, PingPongMod.id(path), value);
	}

	@Override
	public <T extends BlockEntity> BlockEntityType<T> registerBlockEntityType(String path, BlockEntityType<T> value) {
		return Registry.register(Registries.BLOCK_ENTITY_TYPE, PingPongMod.id(path), value);
	}

	@Override
	public ItemGroup registerItemGroup(String path, ItemGroup value) {
		return Registry.register(Registries.ITEM_GROUP, PingPongMod.id(path), value);
	}

	@Override
	public <T extends ScreenHandler> ScreenHandlerType<T> registerScreenHandlerType(String path, ScreenHandlerType<T> value) {
		return Registry.register(Registries.SCREEN_HANDLER, PingPongMod.id(path), value);
	}

	@Override
	public <T extends Entity> EntityType<T> createEntityType(String path,
															 EntityType.EntityFactory<T> factory,
															 SpawnGroup group,
															 float width, float height,
															 int trackRangeBlocks, int trackedUpdateRate) {
		int chunkRange = Math.max(1, (trackRangeBlocks + 15) / 16);
		return EntityType.Builder.<T>create(factory, group)
				.dimensions(width, height)
				.maxTrackingRange(chunkRange)
				.trackingTickInterval(trackedUpdateRate)
				.build(RegistryKey.of(RegistryKeys.ENTITY_TYPE, PingPongMod.id(path)));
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
		return new ExtendedScreenHandlerType<T, byte[]>(
				(syncId, inv, bytes) -> {
					PacketByteBuf buf = new PacketByteBuf(Unpooled.wrappedBuffer(bytes));
					try {
						return factory.create(syncId, inv, buf);
					} finally {
						buf.release();
					}
				},
				PacketCodecs.BYTE_ARRAY
		);
	}

	@Override
	public void openExtendedScreen(ServerPlayerEntity player, final NamedScreenHandlerFactory factory,
								   final Consumer<PacketByteBuf> extraDataWriter) {
		player.openHandledScreen(new ExtendedScreenHandlerFactory<byte[]>() {
			@Override
			public byte[] getScreenOpeningData(ServerPlayerEntity p) {
				return serialize(extraDataWriter);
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
		ensurePayloadsRegistered();
		C2S_HANDLERS.put(channel, handler);
	}

	@Override
	public void sendToServer(Identifier channel, Consumer<PacketByteBuf> writer) {
		ensurePayloadsRegistered();
		ClientPlayNetworking.send(new PingPongRawPayload(channel, serialize(writer)));
	}

	@Override
	public boolean canSendToPlayer(ServerPlayerEntity player, Identifier channel) {
		ensurePayloadsRegistered();
		return ServerPlayNetworking.canSend(player, PingPongRawPayload.ID);
	}

	@Override
	public void sendToPlayer(ServerPlayerEntity player, Identifier channel, Consumer<PacketByteBuf> writer) {
		ensurePayloadsRegistered();
		if (ServerPlayNetworking.canSend(player, PingPongRawPayload.ID)) {
			ServerPlayNetworking.send(player, new PingPongRawPayload(channel, serialize(writer)));
		}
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
	public void initOptionalMaidCommon() {
		// 可选联动在 1.21.1 默认按需扩展，缺省自动降级跳过
	}
}
