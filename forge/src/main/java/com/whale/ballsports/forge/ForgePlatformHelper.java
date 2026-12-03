package com.whale.ballsports.forge;

import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.core.match.MatchBallHelper;
import com.whale.ballsports.core.match.ScoreboardMatchRegistry;
import com.whale.ballsports.core.platform.PlatformHelper;
import io.netty.buffer.Unpooled;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.RegisterEvent;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Forge 1.20.1 平台服务实现（延迟注册到 RegisterEvent，单 SimpleChannel 承载全部自定义频道）。 */
public final class ForgePlatformHelper implements PlatformHelper {

	private static final String NETWORK_PROTOCOL = "1";
	private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
			BallSportsMod.id("main"),
			() -> NETWORK_PROTOCOL,
			NETWORK_PROTOCOL::equals,
			NETWORK_PROTOCOL::equals
	);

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

	private static final List<Entry<Item>> ITEMS = new ArrayList<Entry<Item>>();
	private static final List<Entry<Block>> BLOCKS = new ArrayList<Entry<Block>>();
	private static final List<Entry<EntityType<?>>> ENTITY_TYPES = new ArrayList<Entry<EntityType<?>>>();
	private static final List<Entry<BlockEntityType<?>>> BLOCK_ENTITY_TYPES = new ArrayList<Entry<BlockEntityType<?>>>();
	private static final List<Entry<ItemGroup>> ITEM_GROUPS = new ArrayList<Entry<ItemGroup>>();
	private static final List<Entry<ScreenHandlerType<?>>> SCREEN_HANDLERS = new ArrayList<Entry<ScreenHandlerType<?>>>();
	private static final List<Runnable> COMMON_SETUPS = new ArrayList<Runnable>();

	private static final Map<Identifier, C2SHandler> C2S_HANDLERS = new ConcurrentHashMap<Identifier, C2SHandler>();
	private static final Map<Identifier, Consumer<PacketByteBuf>> S2C_HANDLERS = new ConcurrentHashMap<Identifier, Consumer<PacketByteBuf>>();

	private static boolean busInitialized;

	public static void initModBus(IEventBus modBus) {
		if (busInitialized) {
			return;
		}
		busInitialized = true;
		CHANNEL.registerMessage(0, RawPacket.class, RawPacket::encode, RawPacket::decode, RawPacket::handle);
		modBus.addListener(ForgePlatformHelper::onRegister);
		modBus.addListener(ForgePlatformHelper::onCommonSetup);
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

	private static <T> void registerAll(RegisterEvent event, RegistryKey<? extends net.minecraft.registry.Registry<T>> key,
										List<Entry<T>> entries) {
		if (!event.getRegistryKey().equals(key)) {
			return;
		}
		for (int i = 0; i < entries.size(); i++) {
			final Entry<T> entry = entries.get(i);
			final T value = entry.factory.get();
			entry.setter.accept(value);
			event.register(key, entry.id, () -> value);
		}
	}

	private static void onCommonSetup(FMLCommonSetupEvent event) {
		event.enqueueWork(() -> {
			for (int i = 0; i < COMMON_SETUPS.size(); i++) {
				COMMON_SETUPS.get(i).run();
			}
		});
	}

	/** 通用字节载荷包，在 Forge 上复用与 Fabric 完全一致的 PacketByteBuf 编码协议。 */
	public static final class RawPacket {
		final Identifier channel;
		final byte[] payload;

		RawPacket(Identifier channel, byte[] payload) {
			this.channel = channel;
			this.payload = payload;
		}

		static void encode(RawPacket msg, PacketByteBuf buf) {
			buf.writeIdentifier(msg.channel);
			buf.writeByteArray(msg.payload);
		}

		static RawPacket decode(PacketByteBuf buf) {
			Identifier ch = buf.readIdentifier();
			byte[] data = buf.readByteArray(1048576);
			return new RawPacket(ch, data);
		}

		static void handle(RawPacket msg, Supplier<NetworkEvent.Context> ctxSupplier) {
			NetworkEvent.Context ctx = ctxSupplier.get();
			NetworkDirection dir = ctx.getDirection();
			if (dir == NetworkDirection.PLAY_TO_SERVER) {
				C2SHandler handler = C2S_HANDLERS.get(msg.channel);
				ServerPlayerEntity sender = ctx.getSender();
				if (handler != null && sender != null && sender.getServer() != null) {
					PacketByteBuf buf = new PacketByteBuf(Unpooled.wrappedBuffer(msg.payload));
					try {
						handler.handle(sender.getServer(), sender, buf);
					} finally {
						buf.release();
					}
				}
			} else if (dir == NetworkDirection.PLAY_TO_CLIENT) {
				Consumer<PacketByteBuf> handler = S2C_HANDLERS.get(msg.channel);
				if (handler != null) {
					PacketByteBuf buf = new PacketByteBuf(Unpooled.wrappedBuffer(msg.payload));
					try {
						handler.accept(buf);
					} finally {
						buf.release();
					}
				}
			}
			ctx.setPacketHandled(true);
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
		return "Forge";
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
		ITEMS.add(new Entry<Item>(BallSportsMod.id(path), () -> value, v -> { }));
		return value;
	}

	@Override
	public void registerItem(String path, Supplier<Item> factory, Consumer<Item> setter) {
		ITEMS.add(new Entry<Item>(BallSportsMod.id(path), factory, setter));
	}

	@Override
	public Block registerBlock(String path, Block value) {
		BLOCKS.add(new Entry<Block>(BallSportsMod.id(path), () -> value, v -> { }));
		return value;
	}

	@Override
	public void registerBlock(String path, Supplier<Block> factory, Consumer<Block> setter) {
		BLOCKS.add(new Entry<Block>(BallSportsMod.id(path), factory, setter));
	}

	@Override
	public <T extends EntityType<?>> T registerEntityType(String path, T value) {
		ENTITY_TYPES.add(new Entry<EntityType<?>>(BallSportsMod.id(path), () -> value, v -> { }));
		return value;
	}

	@Override
	@SuppressWarnings("unchecked")
	public <T extends EntityType<?>> void registerEntityType(String path, Supplier<T> factory, Consumer<T> setter) {
		ENTITY_TYPES.add(new Entry<EntityType<?>>(BallSportsMod.id(path), factory::get, v -> setter.accept((T) v)));
	}

	@Override
	public <T extends BlockEntity> BlockEntityType<T> registerBlockEntityType(String path, BlockEntityType<T> value) {
		BLOCK_ENTITY_TYPES.add(new Entry<BlockEntityType<?>>(BallSportsMod.id(path), () -> value, v -> { }));
		return value;
	}

	@Override
	@SuppressWarnings("unchecked")
	public <T extends BlockEntity> void registerBlockEntityType(String path, Supplier<BlockEntityType<T>> factory,
																   Consumer<BlockEntityType<T>> setter) {
		BLOCK_ENTITY_TYPES.add(new Entry<BlockEntityType<?>>(BallSportsMod.id(path), factory::get,
				v -> setter.accept((BlockEntityType<T>) v)));
	}

	@Override
	public ItemGroup registerItemGroup(String path, ItemGroup value) {
		ITEM_GROUPS.add(new Entry<ItemGroup>(BallSportsMod.id(path), () -> value, v -> { }));
		return value;
	}

	@Override
	public void registerItemGroup(String path, Supplier<ItemGroup> factory, Consumer<ItemGroup> setter) {
		ITEM_GROUPS.add(new Entry<ItemGroup>(BallSportsMod.id(path), factory, setter));
	}

	@Override
	public <T extends ScreenHandler> ScreenHandlerType<T> registerScreenHandlerType(String path, ScreenHandlerType<T> value) {
		SCREEN_HANDLERS.add(new Entry<ScreenHandlerType<?>>(BallSportsMod.id(path), () -> value, v -> { }));
		return value;
	}

	@Override
	@SuppressWarnings("unchecked")
	public <T extends ScreenHandler> void registerScreenHandlerType(String path, Supplier<ScreenHandlerType<T>> factory,
																	 Consumer<ScreenHandlerType<T>> setter) {
		SCREEN_HANDLERS.add(new Entry<ScreenHandlerType<?>>(BallSportsMod.id(path), factory::get,
				v -> setter.accept((ScreenHandlerType<T>) v)));
	}

	@Override
	public <T extends Entity> EntityType<T> createEntityType(EntityType.EntityFactory<T> factory,
															 SpawnGroup group,
															 float width, float height,
															 int trackRangeBlocks, int trackedUpdateRate) {
		int chunkRange = Math.max(1, (trackRangeBlocks + 15) / 16);
		return EntityType.Builder.<T>create(factory, group)
				.setDimensions(width, height)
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
		return IForgeMenuType.create(factory::create);
	}

	@Override
	public void openExtendedScreen(ServerPlayerEntity player, NamedScreenHandlerFactory factory,
								   Consumer<PacketByteBuf> extraDataWriter) {
		NetworkHooks.openScreen(player, factory, extraDataWriter);
	}

	@Override
	public void registerC2S(Identifier channel, C2SHandler handler) {
		C2S_HANDLERS.put(channel, handler);
	}

	@Override
	public void sendToServer(Identifier channel, Consumer<PacketByteBuf> writer) {
		CHANNEL.sendToServer(new RawPacket(channel, serialize(writer)));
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
		CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new RawPacket(channel, serialize(writer)));
	}

	@Override
	public Collection<ServerPlayerEntity> trackingPlayers(Entity entity) {
		if (entity == null || !(entity.getWorld() instanceof ServerWorld)) {
			return Collections.emptyList();
		}
		ServerWorld world = (ServerWorld) entity.getWorld();
		List<ServerPlayerEntity> result = new ArrayList<ServerPlayerEntity>();
		List<ServerPlayerEntity> players = world.getPlayers();
		for (int i = 0; i < players.size(); i++) {
			ServerPlayerEntity p = players.get(i);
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
		MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
			if (event.getEntity() instanceof ServerPlayerEntity) {
				handler.accept((ServerPlayerEntity) event.getEntity());
			}
		});
	}

	@Override
	public void registerServerPlayerDisconnect(BiConsumer<MinecraftServer, ServerPlayerEntity> handler) {
		MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
			if (event.getEntity() instanceof ServerPlayerEntity) {
				ServerPlayerEntity player = (ServerPlayerEntity) event.getEntity();
				if (player.getServer() != null) {
					handler.accept(player.getServer(), player);
				}
			}
		});
	}

	@Override
	public void registerPlayerBlockBreakBefore(BlockBreakGuard guard) {
		MinecraftForge.EVENT_BUS.addListener((BlockEvent.BreakEvent event) -> {
			if (event.getLevel() instanceof World) {
				World world = (World) event.getLevel();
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
		MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent event) -> {
			if (event.phase == TickEvent.Phase.END && event.getServer() != null) {
				handler.accept(event.getServer());
			}
		});
	}

	@Override
	public void registerServerCommand(
			Consumer<com.mojang.brigadier.CommandDispatcher<net.minecraft.server.command.ServerCommandSource>> registrar) {
		MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.RegisterCommandsEvent event) ->
				registrar.accept(event.getDispatcher()));
	}

	@Override
	public void registerMatchBallAntiDupeHooks() {
		MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.entity.item.ItemTossEvent event) -> {
			if (event.getPlayer() != null && !event.getPlayer().getWorld().isClient
					&& MatchBallHelper.discardIfMatchBallItemEntity(event.getEntity())) {
				event.setCanceled(true);
				if (event.getPlayer() instanceof ServerPlayerEntity) {
					ServerPlayerEntity sp = (ServerPlayerEntity) event.getPlayer();
					sp.getInventory().markDirty();
					if (sp.currentScreenHandler != null) {
						sp.currentScreenHandler.sendContentUpdates();
					}
				}
			}
		});
		MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.entity.EntityJoinLevelEvent event) -> {
			if (!event.getLevel().isClient()
					&& event.getEntity() instanceof net.minecraft.entity.ItemEntity
					&& MatchBallHelper.discardIfMatchBallItemEntity((net.minecraft.entity.ItemEntity) event.getEntity())) {
				event.setCanceled(true);
			}
		});
		MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.entity.living.LivingDropsEvent event) -> {
			if (event.getEntity() == null || event.getEntity().getWorld().isClient) {
				return;
			}
			java.util.Iterator<net.minecraft.entity.ItemEntity> it = event.getDrops().iterator();
			while (it.hasNext()) {
				if (MatchBallHelper.discardIfMatchBallItemEntity(it.next())) {
					it.remove();
				}
			}
		});
		MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.entity.living.LivingDeathEvent event) -> {
			net.minecraft.entity.LivingEntity entity = event.getEntity();
			if (entity == null || entity.getWorld().isClient) {
				return;
			}
			if (entity instanceof ServerPlayerEntity) {
				ScoreboardMatchRegistry.reclaimAllPlayerMatchBallsUnconditionally((ServerPlayerEntity) entity);
			} else {
				ScoreboardMatchRegistry.reclaimEntityMatchBalls(entity, null, null, false, 0);
			}
		});
		MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> {
			if (event.getEntity() instanceof ServerPlayerEntity) {
				ScoreboardMatchRegistry.reclaimAllPlayerMatchBallsUnconditionally((ServerPlayerEntity) event.getEntity());
			}
		});
		MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent event) -> {
			if (event.getEntity() instanceof ServerPlayerEntity) {
				ScoreboardMatchRegistry.reclaimAllInvalidPlayerMatchBalls((ServerPlayerEntity) event.getEntity());
			}
		});
		MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.entity.player.PlayerContainerEvent.Close event) -> {
			if (event.getEntity() instanceof ServerPlayerEntity) {
				ScoreboardMatchRegistry.reclaimAllInvalidPlayerMatchBalls((ServerPlayerEntity) event.getEntity());
			}
		});
	}

	@Override
	public void initOptionalMaidCommon() {
		com.whale.ballsports.compat.maid.MaidPingPongCompat.registerCommon(new ForgeMaidBridge());
	}
}
