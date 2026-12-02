package com.whale.ballsports.core.client;


import com.whale.ballsports.sport.pingpong.client.PingPongBallRenderer;
import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.core.registry.ModEntities;
import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.sport.pingpong.item.PingPongPaddleItem;
import com.whale.ballsports.core.net.ModNetworking;
import com.whale.ballsports.core.platform.ClientPlatformHelper;
import com.whale.ballsports.core.platform.BallSportsServices;
import com.whale.ballsports.core.util.PlayerHand;
import com.whale.ballsports.core.util.StrokeType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

/**
 * 跨加载器客户端入口：实体渲染器、方块渲染层、网络接收、HUD、按键绑定、每 tick 状态更新。
 */
public final class BallSportsClient {

	/** C：切换正手/反手 */
	public static KeyBinding keySwitchHand;
	/** V：切换辅助模式 / 手动模式 */
	public static KeyBinding keyHandMode;
	/** R：激活必杀模式 */
	public static KeyBinding keySmashMode;
	/** Ctrl+]：打开设置菜单 */
	public static KeyBinding keyOpenSettings;

	/** 左键是否按着（用来识别「松手」那一刻） */
	private static boolean attackKeyWasDown;
	/** 右键是否按着（搓/削，需求 17） */
	private static boolean useKeyWasDown;
	/** 松手后的挥拍冷却，避免连点刷包（服务端还会再限流一次） */
	private static int swingCooldown;
	/** 拍形没被服务端确认的持续 tick 数，用来决定要不要重发 */
	private static int outOfSyncTicks;
	/** 多少 tick 没确认就重发一次拍形 */
	private static final int RESYNC_TICKS = 20;

	private static boolean initialized;

	private BallSportsClient() {
	}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		ClientPlatformHelper clientHelper = BallSportsServices.client();

		clientHelper.registerEntityRenderer(() -> ModEntities.PINGPONG_BALL, PingPongBallRenderer::new);
		clientHelper.registerBlockEntityRenderer(() -> ModBlocks.SCOREBOARD_BLOCK_ENTITY, ScoreboardBlockEntityRenderer::new);
		clientHelper.registerHandledScreen(() -> com.whale.ballsports.core.match.ScoreboardScreenHandler.TYPE, ScoreboardScreen::new);

		// 球网贴图带透明孔，必须走 cutout 渲染层，否则会画成一块实心白板
		clientHelper.registerBlockCutout(() -> ModBlocks.PINGPONG_TABLE);
		clientHelper.registerBlockCutout(() -> ModBlocks.GIANT_PINGPONG_NET);

		ModNetworking.registerClient();
		BallSportsHud.register();
		BallSportsClientSettings.load();
		registerKeyBindings(clientHelper);
		clientHelper.registerItemColor(
				(stack, tintIndex) -> tintIndex == 0 && stack.getItem() instanceof PingPongPaddleItem
						? ((PingPongPaddleItem) stack.getItem()).getColor(stack)
						: -1,
				() -> ModItems.PINGPONG_PADDLE);

		// 启动时探测 bendy-lib 与前臂辅助部件
		BallSportsModelPose.probeBendSupport();
		ForearmPart.probe();
		// 球拍模型几何替换为代码生成的 3D 烘焙模型（支持自定义多色胶皮染色）
		clientHelper.registerPaddleModelWrapper();
		com.whale.ballsports.core.item.BallSportsGuidebookItem.setClientOpener(
				() -> MinecraftClient.getInstance().setScreen(new BallSportsGuidebookScreen()));
		// 游戏内诊断：/ballsports diag
		BallSportsDiagCommand.register();
		if (BallSportsServices.PLATFORM.isModLoaded("touhou_little_maid")) {
			clientHelper.initOptionalMaidClient();
		}

		clientHelper.registerEndClientTick(BallSportsClient::onEndClientTick);
		clientHelper.registerClientJoin(BallSportsClientSettings::syncToServerIfConnected);
		clientHelper.registerClientDisconnect(() -> {
			BallSportsClientState.reset();
			PaddlePoseCache.clear();
			BallSportsModelPose.clear();
			com.whale.ballsports.core.match.ScoreboardMatchRegistry.clearClient();
			com.whale.ballsports.sport.pingpong.physics.TableGeometry.clearClientGiantTables();
			attackKeyWasDown = false;
			useKeyWasDown = false;
			swingCooldown = 0;
			outOfSyncTicks = 0;
		});
	}

	private static void registerKeyBindings(ClientPlatformHelper clientHelper) {
		keySwitchHand = new KeyBinding(
				"key.ballsports.switch_hand", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_C, "key.categories.ballsports");
		keyHandMode = new KeyBinding(
				"key.ballsports.hand_mode", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_V, "key.categories.ballsports");
		keySmashMode = new KeyBinding(
				"key.ballsports.smash_mode", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, "key.categories.ballsports");
		keyOpenSettings = new KeyBinding(
				"key.ballsports.open_settings", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_BRACKET, "key.categories.ballsports");
		clientHelper.registerKeyBinding(keySwitchHand);
		clientHelper.registerKeyBinding(keyHandMode);
		clientHelper.registerKeyBinding(keySmashMode);
		clientHelper.registerKeyBinding(keyOpenSettings);
	}

	/**
	 * 左键按下（由 MinecraftClientMixin 在本回合最开头调用）：
	 * 立刻进入蓄力，力度由「按住多久」决定（需求 1）。
	 */
	public static void onAttackPressed() {
		BallSportsClientState.startCharge();
	}

	private static void onEndClientTick(MinecraftClient client) {
		BallSportsClientState.tick(client);
		PaddlePoseCache.tick();

		if (client.player == null) {
			attackKeyWasDown = false;
			useKeyWasDown = false;
			return;
		}

		handleKeyBindings(client);
		handleSwing(client);
		syncPose();
	}

	/** 正反手切换 / 辅助模式切换（仅主手持有乒乓球拍时生效）。 */
	private static void handleKeyBindings(MinecraftClient client) {
		boolean holdingPaddle = client.player.getMainHandStack().getItem() instanceof PingPongPaddleItem;

		while (keySwitchHand.wasPressed()) {
			if (!holdingPaddle) {
				continue;
			}
			PlayerHand hand = BallSportsClientState.switchHand();
			ModNetworking.sendHandMode(false);
			Text label = Text.translatable(hand.translationKey()).formatted(
					hand == PlayerHand.FOREHAND ? Formatting.AQUA : Formatting.LIGHT_PURPLE);
			client.inGameHud.setOverlayMessage(
					Text.translatable("hud.ballsports.hand.switched", label), false);
		}

		while (keyHandMode.wasPressed()) {
			if (!holdingPaddle) {
				continue;
			}
			boolean autoEnabled = BallSportsClientState.toggleAutoHandMode();
			ModNetworking.sendHandMode(autoEnabled);
			client.inGameHud.setOverlayMessage(
					Text.translatable(autoEnabled ? "hud.ballsports.autohand.on" : "hud.ballsports.autohand.off")
							.formatted(autoEnabled ? Formatting.GREEN : Formatting.GOLD), false);
		}

		while (keySmashMode.wasPressed()) {
			if (holdingPaddle) {
				if (BallSportsClientState.smashMeter() >= 0.999F && !BallSportsClientState.isSmashActive()) {
					ModNetworking.sendSmashActivate();
					client.inGameHud.setOverlayMessage(
							Text.translatable("message.ballsports.smash.activated").formatted(Formatting.RED, Formatting.BOLD),
							false);
				} else if (!BallSportsClientState.isSmashActive()) {
					client.inGameHud.setOverlayMessage(
							Text.translatable("message.ballsports.smash.not_ready",
									Math.round(BallSportsClientState.smashMeter() * 100.0F)).formatted(Formatting.YELLOW),
							false);
				}
			}
		}

		while (keyOpenSettings.wasPressed()) {
			if ((!keyOpenSettings.isDefault() || net.minecraft.client.gui.screen.Screen.hasControlDown()) && client.currentScreen == null) {
				client.setScreen(new BallSportsSettingsScreen(null));
			}
		}
	}

	/**
	 * 松手 → 一次挥拍，力度来自蓄力时长。按住时不重复发包，松手才打出去，
	 * 这样「点一下」和「按住蓄力」的手感才分得开。
	 *
	 * 【左右键各一套（需求 17/20b）】
	 * - 左键：蓄力大 → 拉弧圈，否则 → 攻球
	 * - 右键：蓄力 ≥ 57% → 削球，否则 → 搓球
	 * 选择规则在服务端复算一遍（{@link StrokeType#select}），客户端这份只用于 HUD 预览与发包。
	 */
	private static void handleSwing(MinecraftClient client) {
		boolean holdingPaddle = client.player.getMainHandStack().getItem() instanceof PingPongPaddleItem;
		boolean noScreen = client.currentScreen == null;
		boolean attackDown = client.options.attackKey.isPressed() && holdingPaddle && noScreen;
		// 右键：手里拿球拍、副手没举着球时才是"搓/削"；举着球的时候右键归抛球（需求 16）
		boolean holdingBallOffhand = client.player.getOffHandStack().isOf(ModItems.PINGPONG_BALL);
		boolean useDown = client.options.useKey.isPressed() && holdingPaddle && noScreen
				&& !holdingBallOffhand && !client.player.isSneaking();

		if (swingCooldown > 0) {
			swingCooldown--;
		}

		// --- 左键：攻球 / 弧圈 ---
		if (attackDown && !attackKeyWasDown && swingCooldown <= 0) {
			attackKeyWasDown = true;
		} else if (!attackDown && attackKeyWasDown) {
			attackKeyWasDown = false;
			releaseSwing(client, false);
		} else if (!attackDown) {
			attackKeyWasDown = false;
		}

		// --- 右键：搓球 / 削球 ---
		if (useDown && !useKeyWasDown && swingCooldown <= 0) {
			useKeyWasDown = true;
		} else if (!useDown && useKeyWasDown) {
			useKeyWasDown = false;
			releaseSwing(client, true);
		} else if (!useDown) {
			useKeyWasDown = false;
		}
	}

	/** 统一处理挥拍松手：自动模式下击球瞬间（非发球）按 A/D 与球台位置联合求解上台前倾与侧偏变线。 */
	private static void releaseSwing(MinecraftClient client, boolean rightButton) {
		double windup = Math.sqrt(BallSportsClientState.chargeRatio());
		double power = BallSportsClientState.endCharge();
		BallSportsClientState.refreshAutoHand(client);
		StrokeType stroke = StrokeType.select(
				BallSportsClientState.hand() == PlayerHand.BACKHAND, rightButton, power);
		int strafeDir = (client.options.leftKey.isPressed() ? -1 : 0)
				+ (client.options.rightKey.isPressed() ? 1 : 0);
		if (BallSportsClientState.isAutoHandMode() && client.world != null && client.player != null) {
			com.whale.ballsports.core.match.ScoreboardBlockEntity board =
					com.whale.ballsports.core.match.ScoreboardMatchRegistry.findActiveMatchNear(client.world, client.player.getPos());
			boolean restricted = board != null && board.isParticipant(client.player.getUuid());
			boolean effTilt = BallSportsClientSettings.isAutoTilt() && (!restricted || board.isAllowAutoTilt());
			boolean effSide = BallSportsClientSettings.isAutoSideStrafe() && (!restricted || board.isAllowAutoSide());
			boolean effPower = BallSportsClientSettings.isAutoPower() && (!restricted || board.isAllowAutoPower());
			com.whale.ballsports.sport.pingpong.physics.TableGeometry.SpatialContext ctx =
					com.whale.ballsports.sport.pingpong.physics.TableGeometry.captureContext(client.world, client.player, null);
			if (ctx.hasBall && !ctx.isServe && (effTilt || effSide || effPower)) {
				com.whale.ballsports.sport.pingpong.physics.TableGeometry.AutoAimResult aim =
						com.whale.ballsports.sport.pingpong.physics.TableGeometry.solveAutoAim(
								ctx, stroke, power, BallSportsClientState.tilt(), BallSportsClientState.sideTilt(),
								strafeDir, effTilt, effSide, effPower, 1.0);
				power = aim.power;
				BallSportsClientState.applyAutoPose(aim.tilt, aim.sideTilt);
				syncPose();
			} else if (effSide && strafeDir != 0) {
				BallSportsClientState.applyAutoPose(BallSportsClientState.tilt(), strafeDir);
				syncPose();
			}
		}
		BallSportsClientState.setLastStroke(stroke);
		BallSportsClientState.startSwing(windup);
		ModNetworking.sendSwing(power, rightButton, strafeDir);
		swingCooldown = 4;
	}

	/** HUD 预览用：当前会打出哪一类击球（null = 没在蓄力）。 */
	public static StrokeType previewStroke(MinecraftClient client) {
		if (client.player == null) {
			return null;
		}
		boolean backhand = BallSportsClientState.hand() == PlayerHand.BACKHAND;
		if (attackKeyWasDown) {
			return StrokeType.select(backhand, false, BallSportsClientState.hitPower());
		}
		if (useKeyWasDown) {
			return StrokeType.select(backhand, true, BallSportsClientState.hitPower());
		}
		return null;
	}

	/**
	 * 拍形/手型有变化就同步给服务端（服务端再转给别的玩家做第三人称渲染）。
	 *
	 * 未确认的时间超过 RESYNC_TICKS 才重发一次：发包 → 服务端广播回来 → 我们在
	 * {@code applyPose} 里标记已同步。既不会每 tick 刷包，丢包了也能自动补上。
	 */
	private static void syncPose() {
		boolean dirty = BallSportsClientState.consumePoseDirty() || BallSportsClientState.isPoseOutOfSync();
		if (!dirty) {
			outOfSyncTicks = 0;
			return;
		}
		if (outOfSyncTicks == 0 || outOfSyncTicks >= RESYNC_TICKS) {
			ModNetworking.sendPose(
					BallSportsClientState.tilt(), BallSportsClientState.sideTilt(), BallSportsClientState.hand());
			outOfSyncTicks = 1;
		} else {
			outOfSyncTicks++;
		}
	}
}
