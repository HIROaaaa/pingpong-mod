package com.whale.pingpong.client;

import com.whale.pingpong.block.ModBlocks;
import com.whale.pingpong.entity.ModEntities;
import com.whale.pingpong.item.ModItems;
import com.whale.pingpong.item.PingPongPaddleItem;
import com.whale.pingpong.net.ModNetworking;
import com.whale.pingpong.platform.ClientPlatformHelper;
import com.whale.pingpong.platform.PingPongServices;
import com.whale.pingpong.util.PlayerHand;
import com.whale.pingpong.util.StrokeType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

/**
 * 跨加载器客户端入口：实体渲染器、方块渲染层、网络接收、HUD、按键绑定、每 tick 状态更新。
 */
public final class PingPongClient {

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

	private PingPongClient() {
	}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		ClientPlatformHelper clientHelper = PingPongServices.client();

		clientHelper.registerEntityRenderer(() -> ModEntities.PINGPONG_BALL, PingPongBallRenderer::new);
		clientHelper.registerBlockEntityRenderer(() -> ModBlocks.SCOREBOARD_BLOCK_ENTITY, ScoreboardBlockEntityRenderer::new);
		clientHelper.registerHandledScreen(() -> com.whale.pingpong.match.ScoreboardScreenHandler.TYPE, ScoreboardScreen::new);

		// 球网贴图带透明孔，必须走 cutout 渲染层，否则会画成一块实心白板
		clientHelper.registerBlockCutout(() -> ModBlocks.PINGPONG_TABLE);
		clientHelper.registerBlockCutout(() -> ModBlocks.GIANT_PINGPONG_NET);

		ModNetworking.registerClient();
		PingPongHud.register();
		PingPongClientSettings.load();
		registerKeyBindings(clientHelper);
		clientHelper.registerItemColor(
				(stack, tintIndex) -> tintIndex == 0 && stack.getItem() instanceof PingPongPaddleItem
						? (0xFF000000 | ((PingPongPaddleItem) stack.getItem()).getColor(stack))
						: -1,
				() -> ModItems.PINGPONG_PADDLE);

		// 启动时探测 bendy-lib 与前臂辅助部件
		PingPongModelPose.probeBendSupport();
		ForearmPart.probe();
		// 球拍模型几何替换为代码生成的 3D 烘焙模型（支持自定义多色胶皮染色）
		clientHelper.registerPaddleModelWrapper();
		com.whale.pingpong.item.PingPongGuidebookItem.setClientOpener(
				() -> MinecraftClient.getInstance().setScreen(new PingPongGuidebookScreen()));
		// 游戏内诊断：/pingpong diag
		PingPongDiagCommand.register();
		if (PingPongServices.PLATFORM.isModLoaded("touhou_little_maid")) {
			clientHelper.initOptionalMaidClient();
		}

		clientHelper.registerEndClientTick(PingPongClient::onEndClientTick);
		clientHelper.registerClientJoin(PingPongClientSettings::syncToServerIfConnected);
		clientHelper.registerClientDisconnect(() -> {
			PingPongClientState.reset();
			PaddlePoseCache.clear();
			PingPongModelPose.clear();
			com.whale.pingpong.match.ScoreboardMatchRegistry.clearClient();
			com.whale.pingpong.util.TableGeometry.clearClientGiantTables();
			attackKeyWasDown = false;
			useKeyWasDown = false;
			swingCooldown = 0;
			outOfSyncTicks = 0;
		});
	}

	private static void registerKeyBindings(ClientPlatformHelper clientHelper) {
		keySwitchHand = new KeyBinding(
				"key.pingpong.switch_hand", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_C, "key.categories.pingpong");
		keyHandMode = new KeyBinding(
				"key.pingpong.hand_mode", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_V, "key.categories.pingpong");
		keySmashMode = new KeyBinding(
				"key.pingpong.smash_mode", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, "key.categories.pingpong");
		keyOpenSettings = new KeyBinding(
				"key.pingpong.open_settings", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_BRACKET, "key.categories.pingpong");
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
		PingPongClientState.startCharge();
	}

	private static void onEndClientTick(MinecraftClient client) {
		PingPongClientState.tick(client);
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
			PlayerHand hand = PingPongClientState.switchHand();
			ModNetworking.sendHandMode(false);
			Text label = Text.translatable(hand.translationKey()).formatted(
					hand == PlayerHand.FOREHAND ? Formatting.AQUA : Formatting.LIGHT_PURPLE);
			client.inGameHud.setOverlayMessage(
					Text.translatable("hud.pingpong.hand.switched", label), false);
		}

		while (keyHandMode.wasPressed()) {
			if (!holdingPaddle) {
				continue;
			}
			boolean autoEnabled = PingPongClientState.toggleAutoHandMode();
			ModNetworking.sendHandMode(autoEnabled);
			client.inGameHud.setOverlayMessage(
					Text.translatable(autoEnabled ? "hud.pingpong.autohand.on" : "hud.pingpong.autohand.off")
							.formatted(autoEnabled ? Formatting.GREEN : Formatting.GOLD), false);
		}

		while (keySmashMode.wasPressed()) {
			if (holdingPaddle) {
				if (PingPongClientState.smashMeter() >= 0.999F && !PingPongClientState.isSmashActive()) {
					ModNetworking.sendSmashActivate();
					client.inGameHud.setOverlayMessage(
							Text.translatable("message.pingpong.smash.activated").formatted(Formatting.RED, Formatting.BOLD),
							false);
				} else if (!PingPongClientState.isSmashActive()) {
					client.inGameHud.setOverlayMessage(
							Text.translatable("message.pingpong.smash.not_ready",
									Math.round(PingPongClientState.smashMeter() * 100.0F)).formatted(Formatting.YELLOW),
							false);
				}
			}
		}

		while (keyOpenSettings.wasPressed()) {
			if ((!keyOpenSettings.isDefault() || net.minecraft.client.gui.screen.Screen.hasControlDown()) && client.currentScreen == null) {
				client.setScreen(new PingPongSettingsScreen(null));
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
		double windup = Math.sqrt(PingPongClientState.chargeRatio());
		double power = PingPongClientState.endCharge();
		PingPongClientState.refreshAutoHand(client);
		StrokeType stroke = StrokeType.select(
				PingPongClientState.hand() == PlayerHand.BACKHAND, rightButton, power);
		int strafeDir = (client.options.leftKey.isPressed() ? -1 : 0)
				+ (client.options.rightKey.isPressed() ? 1 : 0);
		if (PingPongClientState.isAutoHandMode() && client.world != null && client.player != null) {
			com.whale.pingpong.match.ScoreboardBlockEntity board =
					com.whale.pingpong.match.ScoreboardMatchRegistry.findActiveMatchNear(client.world, client.player.getPos());
			boolean restricted = board != null && board.isParticipant(client.player.getUuid());
			boolean effTilt = PingPongClientSettings.isAutoTilt() && (!restricted || board.isAllowAutoTilt());
			boolean effSide = PingPongClientSettings.isAutoSideStrafe() && (!restricted || board.isAllowAutoSide());
			boolean effPower = PingPongClientSettings.isAutoPower() && (!restricted || board.isAllowAutoPower());
			com.whale.pingpong.util.TableGeometry.SpatialContext ctx =
					com.whale.pingpong.util.TableGeometry.captureContext(client.world, client.player, null);
			if (ctx.hasBall && !ctx.isServe && (effTilt || effSide || effPower)) {
				com.whale.pingpong.util.TableGeometry.AutoAimResult aim =
						com.whale.pingpong.util.TableGeometry.solveAutoAim(
								ctx, stroke, power, PingPongClientState.tilt(), PingPongClientState.sideTilt(),
								strafeDir, effTilt, effSide, effPower, 1.0);
				power = aim.power;
				PingPongClientState.applyAutoPose(aim.tilt, aim.sideTilt);
				syncPose();
			} else if (effSide && strafeDir != 0) {
				PingPongClientState.applyAutoPose(PingPongClientState.tilt(), strafeDir);
				syncPose();
			}
		}
		PingPongClientState.setLastStroke(stroke);
		PingPongClientState.startSwing(windup);
		ModNetworking.sendSwing(power, rightButton, strafeDir);
		swingCooldown = 4;
	}

	/** HUD 预览用：当前会打出哪一类击球（null = 没在蓄力）。 */
	public static StrokeType previewStroke(MinecraftClient client) {
		if (client.player == null) {
			return null;
		}
		boolean backhand = PingPongClientState.hand() == PlayerHand.BACKHAND;
		if (attackKeyWasDown) {
			return StrokeType.select(backhand, false, PingPongClientState.hitPower());
		}
		if (useKeyWasDown) {
			return StrokeType.select(backhand, true, PingPongClientState.hitPower());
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
		boolean dirty = PingPongClientState.consumePoseDirty() || PingPongClientState.isPoseOutOfSync();
		if (!dirty) {
			outOfSyncTicks = 0;
			return;
		}
		if (outOfSyncTicks == 0 || outOfSyncTicks >= RESYNC_TICKS) {
			ModNetworking.sendPose(
					PingPongClientState.tilt(), PingPongClientState.sideTilt(), PingPongClientState.hand());
			outOfSyncTicks = 1;
		} else {
			outOfSyncTicks++;
		}
	}
}
