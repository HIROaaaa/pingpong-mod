package com.whale.ballsports.neoforge;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.core.platform.ClientPlatformHelper;
import com.whale.ballsports.sport.badminton.client.BadmintonRacketBakedModel;
import com.whale.ballsports.sport.pingpong.client.PaddleBakedModel;
import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.color.item.ItemColorProvider;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.ScreenHandlerProvider;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.item.Item;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.server.command.CommandManager;
import net.minecraft.util.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** NeoForge 1.21.1 客户端平台服务实现。 */
public final class NeoForgeClientPlatformHelper implements ClientPlatformHelper {

	private static final ModelIdentifier PADDLE_MODEL =
			ModelIdentifier.ofInventoryVariant(BallSportsMod.id("pingpong_paddle"));
	private static final ModelIdentifier MAID_PADDLE_MODEL =
			ModelIdentifier.ofInventoryVariant(BallSportsMod.id("maid_pingpong_paddle"));
	private static final ModelIdentifier GIANT_MAID_PADDLE_MODEL =
			ModelIdentifier.ofInventoryVariant(BallSportsMod.id("giant_maid_pingpong_paddle"));
	private static final ModelIdentifier BADMINTON_RACKET_MODEL =
			ModelIdentifier.ofInventoryVariant(BallSportsMod.id("badminton_racket"));
	private static final ModelIdentifier MAID_BADMINTON_RACKET_MODEL =
			ModelIdentifier.ofInventoryVariant(BallSportsMod.id("maid_badminton_racket"));

	private static final List<Supplier<Block>> CUTOUT_BLOCKS = new ArrayList<>();
	private static final List<KeyBinding> KEY_BINDINGS = new ArrayList<>();
	private static final List<Consumer<EntityRenderersEvent.RegisterRenderers>> RENDERER_CALLBACKS = new ArrayList<>();
	private static final List<Consumer<RegisterColorHandlersEvent.Item>> ITEM_COLOR_CALLBACKS = new ArrayList<>();
	private static final List<Consumer<RegisterMenuScreensEvent>> SCREEN_CALLBACKS = new ArrayList<>();
	private static final List<Runnable> CLIENT_SETUP_CALLBACKS = new ArrayList<>();
	private static final List<BiConsumer<DrawContext, Float>> HUD_CALLBACKS = new ArrayList<>();

	private static boolean wrapPaddleModel;
	private static boolean busInitialized;

	public static void initModBus(IEventBus modBus) {
		if (busInitialized) {
			return;
		}
		busInitialized = true;
		modBus.addListener(NeoForgeClientPlatformHelper::onClientSetup);
		modBus.addListener(NeoForgeClientPlatformHelper::onRegisterRenderers);
		modBus.addListener(NeoForgeClientPlatformHelper::onRegisterKeyMappings);
		modBus.addListener(NeoForgeClientPlatformHelper::onRegisterItemColors);
		modBus.addListener(NeoForgeClientPlatformHelper::onRegisterMenuScreens);
		modBus.addListener(NeoForgeClientPlatformHelper::onRegisterGuiLayers);
		modBus.addListener(NeoForgeClientPlatformHelper::onModifyBakingResult);
	}

	@SuppressWarnings("deprecation")
	private static void onClientSetup(FMLClientSetupEvent event) {
		event.enqueueWork(() -> {
			for (Supplier<Block> s : CUTOUT_BLOCKS) {
				RenderLayers.setRenderLayer(s.get(), RenderLayer.getCutout());
			}
			for (Runnable r : CLIENT_SETUP_CALLBACKS) {
				r.run();
			}
		});
	}

	private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
		for (Consumer<EntityRenderersEvent.RegisterRenderers> cb : RENDERER_CALLBACKS) {
			cb.accept(event);
		}
	}

	private static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
		for (KeyBinding key : KEY_BINDINGS) {
			event.register(key);
		}
	}

	private static void onRegisterItemColors(RegisterColorHandlersEvent.Item event) {
		for (Consumer<RegisterColorHandlersEvent.Item> cb : ITEM_COLOR_CALLBACKS) {
			cb.accept(event);
		}
	}

	private static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
		for (Consumer<RegisterMenuScreensEvent> cb : SCREEN_CALLBACKS) {
			cb.accept(event);
		}
	}

	private static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
		event.registerAboveAll(BallSportsMod.id("ballsports_hud"), (graphics, deltaTracker) -> {
			float tickDelta = deltaTracker.getTickDelta(false);
			for (BiConsumer<DrawContext, Float> cb : HUD_CALLBACKS) {
				cb.accept(graphics, tickDelta);
			}
		});
	}

	private static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
		if (!wrapPaddleModel) {
			return;
		}
		Map<ModelIdentifier, BakedModel> models = event.getModels();
		BakedModel mainPaddle = models.get(PADDLE_MODEL);
		if (mainPaddle != null) {
			models.put(PADDLE_MODEL, new PaddleBakedModel(mainPaddle, true));
			BallSportsMod.LOGGER.info("[ballsports] NeoForge 球拍模型已替换为 3D 烘焙模型（pingpong_paddle）");
		}
		BakedModel maidPaddle = models.get(MAID_PADDLE_MODEL);
		if (maidPaddle != null) {
			models.put(MAID_PADDLE_MODEL, new PaddleBakedModel(maidPaddle, false));
			BallSportsMod.LOGGER.info("[ballsports] NeoForge 女仆球拍模型已替换为 3D 烘焙模型（maid_pingpong_paddle）");
		}
		BakedModel giantMaidPaddle = models.get(GIANT_MAID_PADDLE_MODEL);
		if (giantMaidPaddle != null) {
			models.put(GIANT_MAID_PADDLE_MODEL, new PaddleBakedModel(
					giantMaidPaddle, false, com.whale.ballsports.sport.pingpong.item.GiantMaidPingPongPaddleItem.MODEL_SCALE));
			BallSportsMod.LOGGER.info("[ballsports] NeoForge 大型女仆球拍模型已替换为 2.8x 3D 烘焙模型（giant_maid_pingpong_paddle）");
		}
		BakedModel badmintonRacket = models.get(BADMINTON_RACKET_MODEL);
		if (badmintonRacket != null) {
			models.put(BADMINTON_RACKET_MODEL, new BadmintonRacketBakedModel(badmintonRacket, true));
			BallSportsMod.LOGGER.info("[ballsports] NeoForge 羽毛球拍模型已替换为 3D 烘焙模型（badminton_racket）");
		}
		BakedModel maidBadmintonRacket = models.get(MAID_BADMINTON_RACKET_MODEL);
		if (maidBadmintonRacket != null) {
			models.put(MAID_BADMINTON_RACKET_MODEL, new BadmintonRacketBakedModel(maidBadmintonRacket, false));
			BallSportsMod.LOGGER.info("[ballsports] NeoForge 女仆羽毛球拍模型已替换为 3D 烘焙模型（maid_badminton_racket）");
		}
	}

	@Override
	public void registerS2C(Identifier channel, Consumer<PacketByteBuf> handler) {
		NeoForgePlatformHelper.registerS2CHandler(channel, handler);
	}

	@Override
	public void registerBlockCutout(Block block) {
		CUTOUT_BLOCKS.add(() -> block);
	}

	@Override
	public void registerBlockCutout(Supplier<Block> block) {
		CUTOUT_BLOCKS.add(block);
	}

	@Override
	public void registerKeyBinding(KeyBinding key) {
		KEY_BINDINGS.add(key);
	}

	@Override
	public <T extends Entity> void registerEntityRenderer(EntityType<T> type, EntityRendererFactory<T> factory) {
		RENDERER_CALLBACKS.add(event -> event.registerEntityRenderer(type, factory));
	}

	@Override
	public <T extends Entity> void registerEntityRenderer(Supplier<EntityType<T>> type, EntityRendererFactory<T> factory) {
		RENDERER_CALLBACKS.add(event -> event.registerEntityRenderer(type.get(), factory));
	}

	@Override
	public <T extends BlockEntity> void registerBlockEntityRenderer(BlockEntityType<T> type,
																	BlockEntityRendererFactory<T> factory) {
		RENDERER_CALLBACKS.add(event -> event.registerBlockEntityRenderer(type, factory));
	}

	@Override
	public <T extends BlockEntity> void registerBlockEntityRenderer(Supplier<BlockEntityType<T>> type,
																	BlockEntityRendererFactory<T> factory) {
		RENDERER_CALLBACKS.add(event -> event.registerBlockEntityRenderer(type.get(), factory));
	}

	@Override
	public void registerItemColor(ItemColorProvider provider, Item... items) {
		ITEM_COLOR_CALLBACKS.add(event -> event.register(provider, items));
	}

	@Override
	public void registerItemColor(ItemColorProvider provider, Supplier<Item> item) {
		ITEM_COLOR_CALLBACKS.add(event -> event.register(provider, item.get()));
	}

	@Override
	public <M extends ScreenHandler, U extends Screen & ScreenHandlerProvider<M>> void registerHandledScreen(
			ScreenHandlerType<M> type, ScreenFactory<M, U> factory) {
		SCREEN_CALLBACKS.add(event -> event.register(type, factory::create));
	}

	@Override
	public <M extends ScreenHandler, U extends Screen & ScreenHandlerProvider<M>> void registerHandledScreen(
			Supplier<ScreenHandlerType<M>> type, ScreenFactory<M, U> factory) {
		SCREEN_CALLBACKS.add(event -> event.register(type.get(), factory::create));
	}

	@Override
	public void registerHudRender(BiConsumer<DrawContext, Float> handler) {
		HUD_CALLBACKS.add(handler);
	}

	@Override
	public void registerEndClientTick(Consumer<MinecraftClient> handler) {
		NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> handler.accept(MinecraftClient.getInstance()));
	}

	@Override
	public void registerClientJoin(Runnable handler) {
		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> handler.run());
	}

	@Override
	public void registerClientDisconnect(Runnable handler) {
		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> handler.run());
	}

	@Override
	public void registerDiagCommand(Function<String, Integer> diagRunner, Function<Float, Integer> bendRunner) {
		NeoForge.EVENT_BUS.addListener((RegisterClientCommandsEvent event) ->
				event.getDispatcher().register(CommandManager.literal("ballsports")
						.then(CommandManager.literal("diag")
								.executes(ctx -> diagRunner.apply(""))
								.then(CommandManager.argument("note", StringArgumentType.greedyString())
										.executes(ctx -> diagRunner.apply(StringArgumentType.getString(ctx, "note")))))
						.then(CommandManager.literal("bend")
								.then(CommandManager.argument("degrees", FloatArgumentType.floatArg(-1.0F, 180.0F))
										.executes(ctx -> bendRunner.apply(FloatArgumentType.getFloat(ctx, "degrees")))))));
	}

	@Override
	public void registerPaddleModelWrapper() {
		wrapPaddleModel = true;
	}

	@Override
	public void initOptionalMaidClient() {
		com.whale.ballsports.compat.maid.MaidPingPongCompat.registerClient();
	}
}
