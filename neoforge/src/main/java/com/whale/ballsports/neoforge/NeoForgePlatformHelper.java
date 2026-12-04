package com.whale.ballsports.neoforge;

import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.core.match.MatchBallHelper;
import com.whale.ballsports.core.match.ScoreboardMatchRegistry;
import com.whale.ballsports.core.net.BallSportsRawPayload;
import com.whale.ballsports.core.platform.PlatformHelper;
import io.netty.buffer.Unpooled;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** NeoForge 1.21.1 平台服务实现。 */
public final class NeoForgePlatformHelper implements PlatformHelper {

	private static final class Entry<T> {
		final Identifier id;
		final Supplier<T> factory;
		final Consumer<T> setter;

		Entry(Identifier id, Supplier<T> factory, Consumer<T> setter) {
			this.id = id;
			this.factory = factory;
			this.setter = setter;
		}
	}

	private static final List<Entry<Item>> ITEMS = new ArrayList<>();
	private static final List<Entry<Block>> BLOCKS = new ArrayList<>();
	private static final List<Entry<EntityType<?>>> ENTITY_TYPES = new ArrayList<>();
	private static final List<Entry<BlockEntityType<?>>> BLOCK_ENTITY_TYPES = new ArrayList<>();
	private static final List<Entry<ItemGroup>> ITEM_GROUPS = new ArrayList<>();
	private static final List<Entry<ScreenHandlerType<?>>> SCREEN_HANDLERS = new ArrayList<>();
	private static final List<Runnable> COMMON_SETUPS = new ArrayList<>();

	private static final Map<Identifier, C2SHandler> C2S_HANDLERS = new ConcurrentHashMap<>();
	private static final Map<Identifier, Consumer<PacketByteBuf>> S2C_HANDLERS = new ConcurrentHashMap<>();

	private static boolean busInitialized;

	public static void initModBus(IEventBus modBus) {
		if (busInitialized) {
			return;
		}
		busInitialized = true;
		modBus.addListener(NeoForgePlatformHelper::onRegister);
		modBus.addListener(NeoForgePlatformHelper::onCommonSetup);
		modBus.addListener(NeoForgePlatformHelper::onRegisterPayloads);
	}

	static void registerS2CHandler(Identifier channel, Consumer<PacketByteBuf> handler) {
		S2C_HANDLERS.put(channel, handler);
	}

	private static void onRegister(RegisterEvent event) {
		registerAll(event, RegistryKeys.BLOCK, BLOCKS);
		registerAll(event, RegistryKeys.ITEM, ITEMS);
		registerAll(event, RegistryKeys.ENTITY_TYPE, ENTITY_TYPES);
		registerAll(event, RegistryKeys.BLOCK_ENTITY_TYPE, BLOCK_ENTITY_TYPES);
		registerAll(event, RegistryKeys.SCREEN_HANDLER, SCREEN_HANDLERS);
		registerAll(event, RegistryKeys.ITEM_GROUP, ITEM_GROUPS);
	}

	private static <T> void registerAll(RegisterEvent event, RegistryKey<? extends Registry<T>> key,
										List<Entry<T>> entries) {
		if (!event.getRegistryKey().equals(key)) {
			return;
		}
		for (Entry<T> entry : entries) {
			T value = entry.factory.get();
			entry.setter.accept(value);
			event.register(key, entry.id, () -> value);
		}
	}

	private static void onCommonSetup(FMLCommonSetupEvent event) {
		event.enqueueWork(() -> {
			for (Runnable r : COMMON_SETUPS) {
				r.run();
			}
		});
	}

	private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
		PayloadRegistrar registrar = event.registrar("1");
		registrar.playBidirectional(
				BallSportsRawPayload.ID,
				BallSportsRawPayload.CODEC,
				NeoForgePlatformHelper::handlePayload
		);
	}

	private static void handlePayload(BallSportsRawPayload payload, IPayloadContext ctx) {
		if (ctx.flow().isServerbound()) {
			C2SHandler handler = C2S_HANDLERS.get(payload.channel());
			if (handler != null && ctx.player() instanceof ServerPlayerEntity sender && sender.getServer() != null) {
				PacketByteBuf buf = new PacketByteBuf(Unpooled.wrappedBuffer(payload.data()));
				try {
					handler.handle(sender.getServer(), sender, buf);
				} finally {
					buf.release();
				}
			}
		} else if (ctx.flow().isClientbound()) {
			Consumer<PacketByteBuf> handler = S2C_HANDLERS.get(payload.channel());
			if (handler != null) {
				PacketByteBuf buf = new PacketByteBuf(Unpooled.wrappedBuffer(payload.data()));
				try {
					handler.accept(buf);
				} finally {
					buf.release();
				}
			}
		}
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
		return "NeoForge";
	}

	@Override
	public boolean isModLoaded(String modId) {
		return ModList.get().isLoaded(modId);
	}

	@Override
	public String modVersion() {
		try {
			return ModList.get()
					.getModContainerById(BallSportsMod.MOD_ID)
					.map(c -> c.getModInfo().getVersion().toString())
					.orElse("unknown");
		} catch (Throwable ignored) {
			return "unknown";
		}
	}

	@Override
	public Path configDir() {
		return FMLPaths.CONFIGDIR.get();
	}

	@Override
	public Item registerItem(String path, Item value) {
		ITEMS.add(new Entry<>(BallSportsMod.id(path), () -> value, v -> { }));
		return value;
	}

	@Override
	public void registerItem(String path, Supplier<Item> factory, Consumer<Item> setter) {
		ITEMS.add(new Entry<>(BallSportsMod.id(path), factory, setter));
	}

	@Override
	public Block registerBlock(String path, Block value) {
		BLOCKS.add(new Entry<>(BallSportsMod.id(path), () -> value, v -> { }));
		return value;
	}

	@Override
	public void registerBlock(String path, Supplier<Block> factory, Consumer<Block> setter) {
		BLOCKS.add(new Entry<>(BallSportsMod.id(path), factory, setter));
	}

	@Override
	public <T extends EntityType<?>> T registerEntityType(String path, T value) {
		ENTITY_TYPES.add(new Entry<>(BallSportsMod.id(path), () -> value, v -> { }));
		return value;
	}

	@Override
	@SuppressWarnings("unchecked")
	public <T extends EntityType<?>> void registerEntityType(String path, Supplier<T> factory, Consumer<T> setter) {
		ENTITY_TYPES.add(new Entry<>(BallSportsMod.id(path), factory::get, v -> setter.accept((T) v)));
	}

	@Override
	public <T extends BlockEntity> BlockEntityType<T> registerBlockEntityType(String path, BlockEntityType<T> value) {
		BLOCK_ENTITY_TYPES.add(new Entry<>(BallSportsMod.id(path), () -> value, v -> { }));
		return value;
	}

	@Override
	@SuppressWarnings("unchecked")
	public <T extends BlockEntity> void registerBlockEntityType(String path, Supplier<BlockEntityType<T>> factory,
																   Consumer<BlockEntityType<T>> setter) {
		BLOCK_ENTITY_TYPES.add(new Entry<>(BallSportsMod.id(path), factory::get,
				v -> setter.accept((BlockEntityType<T>) v)));
	}

	@Override
	public ItemGroup registerItemGroup(String path, ItemGroup value) {
		ITEM_GROUPS.add(new Entry<>(BallSportsMod.id(path), () -> value, v -> { }));
		return value;
	}

	@Override
	public void registerItemGroup(String path, Supplier<ItemGroup> factory, Consumer<ItemGroup> setter) {
		ITEM_GROUPS.add(new Entry<>(BallSportsMod.id(path), factory, setter));
	}

	@Override
	public <T extends ScreenHandler> ScreenHandlerType<T> registerScreenHandlerType(String path, ScreenHandlerType<T> value) {
		SCREEN_HANDLERS.add(new Entry<>(BallSportsMod.id(path), () -> value, v -> { }));
		return value;
	}

	@Override
	@SuppressWarnings("unchecked")
	public <T extends ScreenHandler> void registerScreenHandlerType(String path, Supplier<ScreenHandlerType<T>> factory,
																	 Consumer<ScreenHandlerType<T>> setter) {
		SCREEN_HANDLERS.add(new Entry<>(BallSportsMod.id(path), factory::get,
				v -> setter.accept((ScreenHandlerType<T>) v)));
	}

	@Override
	public <T extends Entity> EntityType<T> createEntityType(EntityType.EntityFactory<T> factory,
															 SpawnGroup group,
															 float width, float height,
															 int trackRangeBlocks, int trackedUpdateRate) {
		int chunkRange = Math.max(1, (trackRangeBlocks + 15) / 16);
		return EntityType.Builder.<T>create(factory, group)
				.dimensions(width, height)
				.maxTrackingRange(chunkRange)
				.trackingTickInterval(trackedUpdateRate)
				.build(BallSportsMod.MOD_ID + ":entity");
	}

	@Override
	public <T extends BlockEntity> BlockEntityType<T> createBlockEntityType(
			BiFunction<BlockPos, BlockState, T> factory, Block... blocks) {
		return BlockEntityType.Builder.create(factory::apply, blocks).build(null);
	}

	@Override
	public ItemGroup createItemGroup(Supplier<ItemStack> icon, Text displayName, Consumer<ItemGroup.Entries> entriesFiller) {
		return ItemGroup.builder()
				.icon(icon)
				.displayName(displayName)
				.entries((ctx, entries) -> entriesFiller.accept(entries))
				.build();
	}

	@Override
	public <T extends ScreenHandler> ScreenHandlerType<T> createExtendedScreenHandlerType(ExtendedScreenFactory<T> factory) {
		return IMenuTypeExtension.create(factory::create);
	}

	@Override
	public void openExtendedScreen(ServerPlayerEntity player, NamedScreenHandlerFactory factory,
								   Consumer<PacketByteBuf> extraDataWriter) {
		player.openMenu(factory, buf -> extraDataWriter.accept(buf));
	}

	@Override
	public void registerC2S(Identifier channel, C2SHandler handler) {
		C2S_HANDLERS.put(channel, handler);
	}

	@Override
	public void sendToServer(Identifier channel, Consumer<PacketByteBuf> writer) {
		PacketDistributor.sendToServer(new BallSportsRawPayload(channel, serialize(writer)));
	}

	@Override
	public boolean canSendToPlayer(ServerPlayerEntity player, Identifier channel) {
		return player != null && player.networkHandler != null;
	}

	@Override
	public void sendToPlayer(ServerPlayerEntity player, Identifier channel, Consumer<PacketByteBuf> writer) {
		if (!canSendToPlayer(player, channel)) {
			return;
		}
		PacketDistributor.sendToPlayer(player, new BallSportsRawPayload(channel, serialize(writer)));
	}

	@Override
	public Collection<ServerPlayerEntity> trackingPlayers(Entity entity) {
		if (entity == null || !(entity.getWorld() instanceof ServerWorld world)) {
			return Collections.emptyList();
		}
		List<ServerPlayerEntity> result = new ArrayList<>();
		for (ServerPlayerEntity p : world.getPlayers()) {
			if (p != entity && p.squaredDistanceTo(entity) <= 128.0 * 128.0) {
				result.add(p);
			}
		}
		return result;
	}

	@Override
	public void registerCommonSetup(Runnable action) {
		COMMON_SETUPS.add(action);
	}

	@Override
	public void registerServerPlayerJoin(Consumer<ServerPlayerEntity> handler) {
		NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
			if (event.getEntity() instanceof ServerPlayerEntity player) {
				handler.accept(player);
			}
		});
	}

	@Override
	public void registerServerPlayerDisconnect(BiConsumer<MinecraftServer, ServerPlayerEntity> handler) {
		NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
			if (event.getEntity() instanceof ServerPlayerEntity player && player.getServer() != null) {
				handler.accept(player.getServer(), player);
			}
		});
	}

	@Override
	public void registerPlayerBlockBreakBefore(BlockBreakGuard guard) {
		NeoForge.EVENT_BUS.addListener((BlockEvent.BreakEvent event) -> {
			if (event.getLevel() instanceof World world) {
				BlockPos pos = event.getPos();
				boolean allow = guard.allowBreak(world, event.getPlayer(), pos,
						event.getState(), world.getBlockEntity(pos));
				if (!allow) {
					event.setCanceled(true);
				}
			}
		});
	}

	@Override
	public void registerEndServerTick(Consumer<MinecraftServer> handler) {
		NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
			if (event.getServer() != null) {
				handler.accept(event.getServer());
			}
		});
	}

	@Override
	public void registerServerCommand(Consumer<com.mojang.brigadier.CommandDispatcher<ServerCommandSource>> registrar) {
		NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> registrar.accept(event.getDispatcher()));
	}

	@Override
	public void registerMatchBallAntiDupeHooks() {
		NeoForge.EVENT_BUS.addListener((ItemTossEvent event) -> {
			if (event.getPlayer() != null && !event.getPlayer().getWorld().isClient
					&& MatchBallHelper.discardIfMatchBallItemEntity(event.getEntity())) {
				event.setCanceled(true);
				if (event.getPlayer() instanceof ServerPlayerEntity sp) {
					sp.getInventory().markDirty();
					if (sp.currentScreenHandler != null) {
						sp.currentScreenHandler.sendContentUpdates();
					}
				}
			}
		});
		NeoForge.EVENT_BUS.addListener((EntityJoinLevelEvent event) -> {
			if (!event.getLevel().isClient()
					&& event.getEntity() instanceof ItemEntity itemEntity
					&& MatchBallHelper.discardIfMatchBallItemEntity(itemEntity)) {
				event.setCanceled(true);
			}
		});
		NeoForge.EVENT_BUS.addListener((LivingDropsEvent event) -> {
			if (event.getEntity() == null || event.getEntity().getWorld().isClient) {
				return;
			}
			Iterator<ItemEntity> it = event.getDrops().iterator();
			while (it.hasNext()) {
				if (MatchBallHelper.discardIfMatchBallItemEntity(it.next())) {
					it.remove();
				}
			}
		});
		NeoForge.EVENT_BUS.addListener((LivingDeathEvent event) -> {
			LivingEntity entity = event.getEntity();
			if (entity == null || entity.getWorld().isClient) {
				return;
			}
			if (entity instanceof ServerPlayerEntity sp) {
				ScoreboardMatchRegistry.reclaimAllPlayerMatchBallsUnconditionally(sp);
			} else {
				ScoreboardMatchRegistry.reclaimEntityMatchBalls(entity, null, null, false, 0);
			}
		});
		NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> {
			if (event.getEntity() instanceof ServerPlayerEntity sp) {
				ScoreboardMatchRegistry.reclaimAllPlayerMatchBallsUnconditionally(sp);
			}
		});
		NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent event) -> {
			if (event.getEntity() instanceof ServerPlayerEntity sp) {
				ScoreboardMatchRegistry.reclaimAllInvalidPlayerMatchBalls(sp);
			}
		});
		NeoForge.EVENT_BUS.addListener((PlayerContainerEvent.Close event) -> {
			if (event.getEntity() instanceof ServerPlayerEntity sp) {
				ScoreboardMatchRegistry.reclaimAllInvalidPlayerMatchBalls(sp);
			}
		});
	}

	@Override
	public void initOptionalMaidCommon() {
		com.whale.ballsports.compat.maid.MaidPingPongCompat.registerCommon(new NeoForgeMaidBridge());
	}
}
