package com.whale.ballsports.forge;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.sport.badminton.client.BadmintonRacketBakedModel;
import com.whale.ballsports.sport.pingpong.client.PaddleBakedModel;
import com.whale.ballsports.core.platform.ClientPlatformHelper;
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
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** Forge 1.20.1 客户端平台服务实现。 */
public final class ForgeClientPlatformHelper implements ClientPlatformHelper {

	private static final ModelIdentifier PADDLE_MODEL = new ModelIdentifier("ballsports", "pingpong_paddle", "inventory");
	private static final ModelIdentifier MAID_PADDLE_MODEL = new ModelIdentifier("ballsports", "maid_pingpong_paddle", "inventory");
	private static final ModelIdentifier GIANT_MAID_PADDLE_MODEL = new ModelIdentifier("ballsports", "giant_maid_pingpong_paddle", "inventory");
	private static final ModelIdentifier BADMINTON_RACKET_MODEL = new ModelIdentifier("ballsports", "badminton_racket", "inventory");
	private static final ModelIdentifier MAID_BADMINTON_RACKET_MODEL = new ModelIdentifier("ballsports", "maid_badminton_racket", "inventory");

	private static final List<Supplier<Block>> CUTOUT_BLOCKS = new ArrayList<Supplier<Block>>();
	private static final List<KeyBinding> KEY_BINDINGS = new ArrayList<KeyBinding>();
	private static final List<Consumer<EntityRenderersEvent.RegisterRenderers>> RENDERER_CALLBACKS =
			new ArrayList<Consumer<EntityRenderersEvent.RegisterRenderers>>();
	private static final List<Consumer<RegisterColorHandlersEvent.Item>> ITEM_COLOR_CALLBACKS =
			new ArrayList<Consumer<RegisterColorHandlersEvent.Item>>();
	private static final List<Runnable> CLIENT_SETUP_CALLBACKS = new ArrayList<Runnable>();
	private static final List<BiConsumer<DrawContext, Float>> HUD_CALLBACKS = new ArrayList<BiConsumer<DrawContext, Float>>();

	private static boolean wrapPaddleModel;
	private static boolean busInitialized;

	public static void initModBus(IEventBus modBus) {
		if (busInitialized) {
			return;
		}
		busInitialized = true;
		modBus.addListener(ForgeClientPlatformHelper::onClientSetup);
		modBus.addListener(ForgeClientPlatformHelper::onRegisterRenderers);
		modBus.addListener(ForgeClientPlatformHelper::onRegisterKeyMappings);
		modBus.addListener(ForgeClientPlatformHelper::onRegisterItemColors);
		modBus.addListener(ForgeClientPlatformHelper::onRegisterGuiOverlays);
		modBus.addListener(ForgeClientPlatformHelper::onModifyBakingResult);
	}

	@SuppressWarnings("deprecation")
	private static void onClientSetup(FMLClientSetupEvent event) {
		event.enqueueWork(() -> {
			for (int i = 0; i < CUTOUT_BLOCKS.size(); i++) {
				RenderLayers.setRenderLayer(CUTOUT_BLOCKS.get(i).get(), RenderLayer.getCutout());
			}
			for (int i = 0; i < CLIENT_SETUP_CALLBACKS.size(); i++) {
				CLIENT_SETUP_CALLBACKS.get(i).run();
			}
		});
	}

	private static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
		for (int i = 0; i < RENDERER_CALLBACKS.size(); i++) {
			RENDERER_CALLBACKS.get(i).accept(event);
		}
	}

	private static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
		for (int i = 0; i < KEY_BINDINGS.size(); i++) {
			event.register(KEY_BINDINGS.get(i));
		}
	}

	private static void onRegisterItemColors(RegisterColorHandlersEvent.Item event) {
		for (int i = 0; i < ITEM_COLOR_CALLBACKS.size(); i++) {
			ITEM_COLOR_CALLBACKS.get(i).accept(event);
		}
	}

	private static void onRegisterGuiOverlays(RegisterGuiOverlaysEvent event) {
		event.registerAboveAll("ballsports_hud", (gui, graphics, partialTick, width, height) -> {
			for (int i = 0; i < HUD_CALLBACKS.size(); i++) {
				HUD_CALLBACKS.get(i).accept(graphics, partialTick);
			}
		});
	}

	private static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
		if (!wrapPaddleModel) {
			return;
		}
		Map<Identifier, BakedModel> models = event.getModels();
		BakedModel mainPaddle = models.get(PADDLE_MODEL);
		if (mainPaddle != null) {
			models.put(PADDLE_MODEL, new PaddleBakedModel(mainPaddle, true));
			BallSportsMod.LOGGER.info("[ballsports] Forge 球拍模型已替换为 3D 烘焙模型（pingpong_paddle）");
		}
		BakedModel maidPaddle = models.get(MAID_PADDLE_MODEL);
		if (maidPaddle != null) {
			models.put(MAID_PADDLE_MODEL, new PaddleBakedModel(maidPaddle, false));
			BallSportsMod.LOGGER.info("[ballsports] Forge 女仆球拍模型已替换为 3D 烘焙模型（maid_pingpong_paddle）");
		}
		BakedModel giantMaidPaddle = models.get(GIANT_MAID_PADDLE_MODEL);
		if (giantMaidPaddle != null) {
			models.put(GIANT_MAID_PADDLE_MODEL, new PaddleBakedModel(
					giantMaidPaddle, false, com.whale.ballsports.sport.pingpong.item.GiantMaidPingPongPaddleItem.MODEL_SCALE));
			BallSportsMod.LOGGER.info("[ballsports] Forge 大型女仆球拍模型已替换为 2.8x 3D 烘焙模型（giant_maid_pingpong_paddle）");
		}
		BakedModel badmintonRacket = models.get(BADMINTON_RACKET_MODEL);
		if (badmintonRacket != null) {
			models.put(BADMINTON_RACKET_MODEL, new BadmintonRacketBakedModel(badmintonRacket, true));
			BallSportsMod.LOGGER.info("[ballsports] Forge 羽毛球拍模型已替换为 3D 烘焙模型（badminton_racket）");
		}
		BakedModel maidBadmintonRacket = models.get(MAID_BADMINTON_RACKET_MODEL);
		if (maidBadmintonRacket != null) {
			models.put(MAID_BADMINTON_RACKET_MODEL, new BadmintonRacketBakedModel(maidBadmintonRacket, false));
			BallSportsMod.LOGGER.info("[ballsports] Forge 女仆羽毛球拍模型已替换为 3D 烘焙模型（maid_badminton_racket）");
		}
	}

	@Override
	public void registerS2C(Identifier channel, Consumer<PacketByteBuf> handler) {
		ForgePlatformHelper.registerS2CHandler(channel, handler);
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
		CLIENT_SETUP_CALLBACKS.add(() -> HandledScreens.register(type, factory::create));
	}

	@Override
	public <M extends ScreenHandler, U extends Screen & ScreenHandlerProvider<M>> void registerHandledScreen(
			Supplier<ScreenHandlerType<M>> type, ScreenFactory<M, U> factory) {
		CLIENT_SETUP_CALLBACKS.add(() -> HandledScreens.register(type.get(), factory::create));
	}

	@Override
	public void registerHudRender(BiConsumer<DrawContext, Float> handler) {
		HUD_CALLBACKS.add(handler);
	}

	@Override
	public void registerEndClientTick(Consumer<MinecraftClient> handler) {
		MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> {
			if (event.phase == TickEvent.Phase.END) {
				handler.accept(MinecraftClient.getInstance());
			}
		});
	}

	@Override
	public void registerClientJoin(Runnable handler) {
		MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> handler.run());
	}

	@Override
	public void registerClientDisconnect(Runnable handler) {
		MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> handler.run());
	}

	@Override
	public void registerDiagCommand(Function<String, Integer> diagRunner, Function<Float, Integer> bendRunner) {
		MinecraftForge.EVENT_BUS.addListener((RegisterClientCommandsEvent event) ->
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
