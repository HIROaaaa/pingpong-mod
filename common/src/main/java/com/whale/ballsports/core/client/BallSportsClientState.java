package com.whale.ballsports.core.client;

import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.core.util.PlayerHand;
import com.whale.ballsports.core.util.StrokeType;
import com.whale.ballsports.sport.pingpong.physics.TableGeometry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;

import java.util.HashMap;
import java.util.Map;

/**
 * 客户端本地的「球拍状态」：拍面俯仰 / 侧偏 / 手型 / 蓄力 / 跟球视角。
 *
 * 与二期的最大差别：
 * 1. 【不再归零】以前手里没拿球拍就把角度慢慢衰减到 0，用户实测「切物品再切回来拍形就没了」。
 *    现在角度<b>按快捷栏槽位分别保存</b>，切走再切回来原样恢复（需求 2）。
 * 2. 【有手型】正手 / 反手（需求 4），默认正手，切换时拍形回到该手型的准备姿势（需求 4.2）。
 * 3. 【有力度】左键按住时长决定击球力度（需求 1），这里只管攒力度，判定在服务端。
 * 4. 【跟球视角】开关状态（需求 6），相机实现在 CameraMixin。
 *
 * 这些值属于输入状态，服务端不需要每 tick 知道；但拍面角度与手型要<b>发给服务端转发给别人</b>，
 * 否则第三人称和其他玩家看到的永远是固定角度的拍子（这正是用户报的「别的视角看不出变动」）。
 */
public final class BallSportsClientState {

	/**
	 * 滚轮每一格改变多少角度比例。
	 * 取 0.25：滚 4 格到满值。之前是 0.1（要滚 10 格），
	 * 用户实测说「旋转没有任何体现」，有一大半原因就是这个步长太小、根本摸不到满自旋。
	 */
	public static final double SCROLL_STEP = 0.25;
	/** 挥拍动画持续多少 tick（仅用于 HUD 提示与动画相位） */
	public static final int SWING_TICKS = 9;

	/** 左键轻点（不够 MIN 就当没蓄力） */
	private static final int CHARGE_MIN_TICKS = 1;
	/** 左键按住多少 tick 达到满力度。0.8 秒：比真实乒乓球引拍短一点，但游戏里够用了 */
	private static final int CHARGE_FULL_TICKS = 16;

	/** 拍面俯仰：+1 = 极限前倾（上旋），-1 = 极限后仰（下旋/兜球） */
	private static double tilt;
	/** 拍面侧偏：+1 / -1 = 左右极限（侧旋） */
	private static double sideTilt;

	private static PlayerHand hand = PlayerHand.FOREHAND;
	private static float handBlend;
	private static float prevHandBlend;
	private static boolean autoHandMode = true;
	private static int swingTicks;
	private static float swingStartWindup;
	private static int chargeTicks;

	/** 每个快捷栏槽位各存一份拍形，切物品不丢（需求 2） */
	private static final Map<Integer, Pose> POSES = new HashMap<>();
	/** 拍形/手型有变化时置位，BallSportsClient 负责发包（状态类不碰网络） */
	private static boolean poseDirty;
	/** 服务端确认过的拍形，避免每 tick 重复发包 */
	private static double syncedTilt = Double.NaN;
	private static double syncedSide = Double.NaN;
	private static PlayerHand syncedHand = null;
	/** 实时空间快照（玩家、球台、球相对位置）及自动模式预判的最佳上台俯仰/侧偏角 */
	private static TableGeometry.SpatialContext latestContext;
	private static double predictedAutoTilt;
	private static double predictedAutoSide;
	private static float smashMeter = 0.0F;
	private static boolean smashActive = false;

	private BallSportsClientState() {
	}

	/** 一个快捷栏槽位的拍形存档 */
	private static final class Pose {
		double tilt;
		double side;

		Pose(double tilt, double side) {
			this.tilt = tilt;
			this.side = side;
		}
	}

	// ==================================================================
	// 读状态
	// ==================================================================

	public static double tilt() {
		return tilt;
	}

	public static double sideTilt() {
		return sideTilt;
	}

	public static PlayerHand hand() {
		return hand;
	}

	/** 0 = 正手姿态，1 = 反手姿态（客户端插值过渡，使第一人称正反手动作切换平滑清晰）。 */
	public static float handBlend(float tickDelta) {
		return MathHelper.lerp(MathHelper.clamp(tickDelta, 0.0F, 1.0F), prevHandBlend, handBlend);
	}

	public static boolean isSwinging() {
		return swingTicks > 0;
	}

	public static boolean isAutoHandMode() {
		return autoHandMode;
	}

	public static TableGeometry.SpatialContext latestContext() {
		return latestContext;
	}

	public static double predictedAutoTilt() {
		return predictedAutoTilt;
	}

	public static double predictedAutoSide() {
		return predictedAutoSide;
	}

	public static float smashMeter() {
		return smashMeter;
	}

	public static boolean isSmashActive() {
		return smashActive;
	}

	public static void updateSmashState(float meter, boolean active) {
		smashMeter = MathHelper.clamp(meter, 0.0F, 1.0F);
		smashActive = active && smashMeter >= 0.999F;
	}

	/** 挥拍动画进度 0~1，渲染层用它做后摆 → 前挥 → 随挥 */
	public static float swingProgress() {
		return swingProgress(0.0F);
	}

	/** 带帧内插值的挥拍动画进度 0~1（消除 20Hz tick 阶梯感）。 */
	public static float swingProgress(float tickDelta) {
		if (swingTicks <= 0) {
			return 0.0F;
		}
		float elapsed = (SWING_TICKS - swingTicks) + MathHelper.clamp(tickDelta, 0.0F, 1.0F);
		return MathHelper.clamp(elapsed / SWING_TICKS, 0.0F, 1.0F);
	}

	/** 是否正在蓄力（左键按住） */
	public static boolean isCharging() {
		return chargeTicks > 0;
	}

	/** 蓄力进度 0~1，仅用于 HUD 显示 */
	public static double chargeRatio() {
		return chargeRatio(0.0F);
	}

	/** 带帧内插值的蓄力进度 0~1，动画平滑推进。 */
	public static double chargeRatio(float tickDelta) {
		if (chargeTicks <= 0) {
			return 0.0;
		}
		double ticks = chargeTicks < CHARGE_FULL_TICKS
				? chargeTicks + MathHelper.clamp(tickDelta, 0.0F, 1.0F)
				: chargeTicks;
		return MathHelper.clamp(ticks / CHARGE_FULL_TICKS, 0.0, 1.0);
	}

	/**
	 * 实际打出去的力度 0~1。
	 * 曲线取 sqrt：轻点也有约 25% 力度（不然轻点等于把球丢掉），按住越久增长越慢。
	 */
	public static double hitPower() {
		return Math.sqrt(chargeRatio());
	}

	// ==================================================================
	// 修改状态
	// ==================================================================

	/**
	 * 鼠标滚轮回调：直接滚轮调侧偏，Alt+滚轮调俯仰。
	 */
	public static void onScroll(double vertical, boolean alt) {
		double delta = Math.signum(vertical) * SCROLL_STEP;
		if (alt) {
			// Alt + 滚轮 = 调拍面俯仰（滚轮向下得到 tilt 增大=仰角）
			tilt = MathHelper.clamp(tilt - delta, -1.0, 1.0);
		} else {
			// 直接滚轮 = 调拍面侧偏
			sideTilt = MathHelper.clamp(sideTilt + delta, -1.0, 1.0);
		}
		poseDirty = true;
	}

	/** 本次挥拍开始前已经蓄力引拍的程度 0~1（避免蓄满力松手后再重新引拍一遍）。 */
	public static float swingStartWindup() {
		return swingStartWindup;
	}

	/** 开始一次挥拍（不带蓄力前摇，默认从轻点起步）。 */
	public static void startSwing() {
		startSwing(0.0);
	}

	/** 开始一次挥拍，并记录松手瞬间的引拍程度，让前挥从当前引拍位置直接衔接出去。 */
	public static void startSwing(double chargeWindup) {
		swingStartWindup = (float) MathHelper.clamp(chargeWindup, 0.0, 1.0);
		swingTicks = SWING_TICKS;
	}

	/** 最近一次真正打出去的击球类型（第一人称动作要按它选）。 */
	private static StrokeType lastStroke = StrokeType.DRIVE_FOREHAND;

	public static StrokeType lastStroke() {
		return lastStroke;
	}

	public static void setLastStroke(StrokeType stroke) {
		if (stroke != null) {
			lastStroke = stroke;
		}
	}

	/** 切换正反手，返回切换后的手型。手动换手时退出自动模式，并回到该手型的准备姿势。 */
	public static PlayerHand switchHand() {
		autoHandMode = false;
		hand = hand.flip();
		tilt = hand.readyTilt();
		sideTilt = hand.readySideTilt();
		poseDirty = true;
		return hand;
	}

	/** V 键：切换自动 / 手动正反手模式。 */
	public static boolean toggleAutoHandMode() {
		autoHandMode = !autoHandMode;
		return autoHandMode;
	}

	/** 自动模式击球时由求解器自动调整前倾角。 */
	public static void applyAutoTilt(double value) {
		tilt = MathHelper.clamp(value, -1.0, 1.0);
		poseDirty = true;
	}

	/** 自动模式击球时由求解器联合调整前倾角与侧偏角（A/D 变线并确保上台）。 */
	public static void applyAutoPose(double autoTilt, double autoSide) {
		tilt = MathHelper.clamp(autoTilt, -1.0, 1.0);
		sideTilt = MathHelper.clamp(autoSide, -1.0, 1.0);
		poseDirty = true;
	}

	/** 左键按下：开始蓄力。 */
	public static void startCharge() {
		chargeTicks = CHARGE_MIN_TICKS;
	}

	/** 左键松手：结束蓄力，返回本次力度（0~1）。 */
	public static double endCharge() {
		double power = hitPower();
		chargeTicks = 0;
		return power;
	}

	/** 拍形/手型有未同步的变化时取走标记（取走即清零，避免重复发包）。 */
	public static boolean consumePoseDirty() {
		if (!poseDirty) {
			return false;
		}
		poseDirty = false;
		return true;
	}

	/** 服务端确认同步完成。 */
	public static void markSynced(double tilt, double side, PlayerHand handValue) {
		syncedTilt = tilt;
		syncedSide = side;
		syncedHand = handValue;
	}

	/** 辅助模式下同步服务端挥拍时判定的权威正反手，避免客户端次 tick 用旧手型覆写回去。 */
	public static void applyServerAutoHand(PlayerHand serverHand) {
		if (serverHand == null || !autoHandMode || !BallSportsClientSettings.isAutoHandSwitch()) {
			return;
		}
		hand = serverHand;
		syncedHand = serverHand;
		poseDirty = false;
	}

	/** 辅助模式下立即刷新一次正反手（供每 tick 与松手挥拍前共用，蓄力期间也允许切换）。 */
	public static boolean refreshAutoHand(MinecraftClient client) {
		if (!autoHandMode || client == null || client.world == null || client.player == null) {
			return false;
		}
		com.whale.ballsports.core.match.ScoreboardBlockEntity board =
				com.whale.ballsports.core.match.ScoreboardMatchRegistry.findActiveMatchNear(client.world, client.player.getPos());
		boolean restricted = board != null && board.isParticipant(client.player.getUuid());
		boolean effHand = BallSportsClientSettings.isAutoHandSwitch() && (!restricted || board.isAllowAutoHand());
		if (!effHand) {
			return false;
		}
		PlayerHand detected = TableGeometry.detectAutoHand(client.world, client.player, hand);
		if (detected != hand) {
			hand = detected;
			poseDirty = true;
			return true;
		}
		return false;
	}

	/** 拍形或手型是否与服务端已知值不同。 */
	public static boolean isPoseOutOfSync() {
		return syncedHand != hand
				|| Math.abs(syncedTilt - tilt) > 1.0e-4
				|| Math.abs(syncedSide - sideTilt) > 1.0e-4;
	}

	// ==================================================================
	// 每 tick
	// ==================================================================

	/** 每客户端 tick 调一次。 */
	public static void tick(MinecraftClient client) {
		prevHandBlend = handBlend;
		float targetBlend = (hand == PlayerHand.BACKHAND) ? 1.0F : 0.0F;
		handBlend += MathHelper.clamp(targetBlend - handBlend, -0.45F, 0.45F);
		if (swingTicks > 0) {
			swingTicks--;
		}
		if (client.player == null) {
			return;
		}

		ItemStack main = client.player.getMainHandStack();
		boolean holdingPaddle = main.isOf(ModItems.PINGPONG_PADDLE);

		// 换槽位：先把旧槽位的拍形存好，再读新槽位的（需求 2 的核心）
		updateSlot(client.player.getInventory().selectedSlot);

		if (holdingPaddle) {
			if (client.world != null) {
				latestContext = TableGeometry.captureContext(client.world, client.player, null);
				if (autoHandMode) {
					com.whale.ballsports.core.match.ScoreboardBlockEntity board =
							com.whale.ballsports.core.match.ScoreboardMatchRegistry.findActiveMatchNear(client.world, client.player.getPos());
					boolean restricted = board != null && board.isParticipant(client.player.getUuid());
					boolean effTilt = BallSportsClientSettings.isAutoTilt() && (!restricted || board.isAllowAutoTilt());
					boolean effSide = BallSportsClientSettings.isAutoSideStrafe() && (!restricted || board.isAllowAutoSide());
					boolean effPower = BallSportsClientSettings.isAutoPower() && (!restricted || board.isAllowAutoPower());
					// 蓄力期与挥拍后半段均允许自动切换正反手，避免快速多拍时被 isCharging / 9tick 挥拍锁死
					if (swingTicks <= 5) {
						refreshAutoHand(client);
					}
					if (latestContext.hasBall && !latestContext.isServe && (effTilt || effSide || effPower)) {
						StrokeType preStroke = StrokeType.select(
								hand == PlayerHand.BACKHAND,
								client.options.useKey.isPressed() && !client.player.getOffHandStack().isOf(ModItems.PINGPONG_BALL),
								isCharging() ? hitPower() : 0.6);
						int strafeDir = (client.options.leftKey.isPressed() ? -1 : 0)
								+ (client.options.rightKey.isPressed() ? 1 : 0);
						TableGeometry.AutoAimResult aim = TableGeometry.solveAutoAim(
								latestContext, preStroke, isCharging() ? hitPower() : 0.6,
								tilt, sideTilt, strafeDir, effTilt, effSide, effPower, 1.0);
						predictedAutoTilt = aim.tilt;
						predictedAutoSide = aim.sideTilt;
					} else {
						predictedAutoTilt = tilt;
						predictedAutoSide = sideTilt;
					}
				}
			}
			// 从当前槽位读回拍形。只在「这一 tick 没改过」时读，否则会把刚滚出来的角度冲掉
			if (!poseDirty) {
				Pose pose = POSES.get(client.player.getInventory().selectedSlot);
				if (pose != null) {
					tilt = pose.tilt;
					sideTilt = pose.side;
				}
			} else {
				// 【bug 修复：切回来之后改不了拍形（需求 26）】
				// 滚轮刚改过的这一 tick 就得把值写回槽位存档。原来只在「手里不是球拍」的分支里保存，
				// 于是「滚完立刻切槽位」的最后一格会丢：切槽那一 tick 走的是 else 分支，
				// 而本 tick 开头的 updateSlot() 已经用**旧存档**覆盖了 tilt/sideTilt，
				// 保存下去的自然是旧值 —— 再切回球拍槽位读到的还是旧值，看起来就像拍形改不动了。
				// savePose 幂等，重复写没有副作用。
				savePose(client.player.getInventory().selectedSlot);
			}
			// 蓄力：左键（拍击/弧圈）或右键（搓/削）按住时每 tick 累加，到满值封顶。
			//
			// 【2026-09-22 修 bug：右键蓄力「没做」的真因】原来这里**只判断了左键**：
			//     if (client.options.attackKey.isPressed()) { chargeTicks++; }
			// 于是按住右键搓/削时 chargeTicks 一直是 0，BallSportsClient.handleSwing 松手时
			// 拿到的 power 恒定 ≈0，击球永远是"最轻的一档"，服务端与客户端动画也都收到 0 ——
			// 玩家感受就是"右键蓄力功能没做"（其实右键的击球状态机、发包、服务端处理都在）。
			//
			// 右键的条件与 handleSwing 里的判定保持一致：副手没举球（举球时右键归抛球）、
			// 且没有潜行（潜行右键是回收球）。
			boolean holdingBallOffhand = client.player.getOffHandStack().isOf(ModItems.PINGPONG_BALL)
					|| client.player.getOffHandStack().isOf(ModItems.SHUTTLECOCK);
			boolean rightCharging = client.options.useKey.isPressed()
					&& !holdingBallOffhand && !client.player.isSneaking();
			if (client.options.attackKey.isPressed() || rightCharging) {
				chargeTicks = Math.min(chargeTicks + 1, CHARGE_FULL_TICKS);
			}
		} else {
			// 手里不是球拍：把当前角度写回原槽位存档，绝不归零（需求 2）
			savePose(client.player.getInventory().selectedSlot);
			chargeTicks = 0;
		}
	}

	/** 把当前拍形写进指定槽位的存档。 */
	public static void savePose(int slot) {
		if (slot < 0) {
			return;
		}
		POSES.put(slot, new Pose(tilt, sideTilt));
	}

	/** 切槽位时调用：先存旧槽位，再读新槽位。 */
	public static void onSlotChanged(int newSlot) {
		if (previousSlot >= 0) {
			savePose(previousSlot);
		}
		previousSlot = newSlot;
		Pose pose = POSES.get(newSlot);
		if (pose != null) {
			tilt = pose.tilt;
			sideTilt = pose.side;
		} else {
			// 新槽位还没调过拍形：用当前手型的准备姿势起步
			tilt = hand.readyTilt();
			sideTilt = hand.readySideTilt();
		}
		poseDirty = true;
	}

	private static int previousSlot = -1;

	/** 记住当前槽位（tick 里发现换槽位时用）。 */
	public static void updateSlot(int slot) {
		if (slot != previousSlot) {
			onSlotChanged(slot);
		}
	}

	/** 退出世界/换维度：清掉本地状态，但保留存档的拍形习惯。 */
	public static void reset() {
		autoHandMode = true;
		handBlend = hand == PlayerHand.BACKHAND ? 1.0F : 0.0F;
		prevHandBlend = handBlend;
		tilt = hand.readyTilt();
		sideTilt = hand.readySideTilt();
		swingTicks = 0;
		chargeTicks = 0;
		poseDirty = true;
		syncedTilt = Double.NaN;
		syncedSide = Double.NaN;
		syncedHand = null;
		latestContext = null;
		predictedAutoTilt = 0.0;
		predictedAutoSide = 0.0;
		smashMeter = 0.0F;
		smashActive = false;
		badmintonTier = 5;
		badmintonServeStyle = BadmintonServeStyle.BACKHAND;
		badmintonServePressed = false;
		badmintonServePressStartNanos = 0L;
		badmintonPressed = false;
		badmintonPressRight = false;
		badmintonPressStartNanos = 0L;
		badmintonSwingActive = false;
		badmintonSwingStartNanos = 0L;
		badmintonSwingDurationNanos = BADMINTON_CLEAR_SWING_NANOS;
		badmintonMotionType = BadmintonMotionType.NONE;
		badmintonSwingStartWindup = 0.0F;
		badmintonSwingAirborne = false;
		matchStamina = com.whale.ballsports.core.match.MatchStamina.MAX_STAMINA;
		matchStaminaActive = false;
	}

	// ==================================================================
	// 羽毛球独立动作类型 / 1~9 档位 / 专属非线性动画计时（严禁与乒乓球共用引拍/挥拍曲线）
	// ==================================================================

	public enum BadmintonServeStyle {
		BACKHAND,
		FOREHAND
	}

	public enum BadmintonMotionType {
		NONE,
		HIGH_CLEAR_DRIVE,
		JUMP_SMASH,
		UNDERHAND_SCOOP,
		BADMINTON_SERVE_BACKHAND,
		BADMINTON_SERVE_FOREHAND
	}

	public static final long BADMINTON_TAP_THRESHOLD_NANOS = 150_000_000L;
	public static final long BADMINTON_HOLD_FULL_NANOS = 900_000_000L;
	public static final long BADMINTON_SERVE_TAP_NANOS = 140_000_000L;
	public static final long BADMINTON_SERVE_FULL_NANOS = 750_000_000L;
	private static final long BADMINTON_VISUAL_CHARGE_NANOS = 420_000_000L;
	private static final long BADMINTON_CLEAR_SWING_NANOS = 420_000_000L;
	private static final long BADMINTON_SMASH_SWING_NANOS = 480_000_000L;
	private static final long BADMINTON_SCOOP_SWING_NANOS = 360_000_000L;
	private static final long BADMINTON_SERVE_SWING_NANOS = 520_000_000L;

	private static int badmintonTier = 5;
	private static BadmintonServeStyle badmintonServeStyle = BadmintonServeStyle.BACKHAND;
	private static boolean badmintonServePressed = false;
	private static long badmintonServePressStartNanos = 0L;
	private static boolean badmintonPressed = false;
	private static boolean badmintonPressRight = false;
	private static long badmintonPressStartNanos = 0L;
	private static boolean badmintonSwingActive = false;
	private static long badmintonSwingStartNanos = 0L;
	private static long badmintonSwingDurationNanos = BADMINTON_CLEAR_SWING_NANOS;
	private static BadmintonMotionType badmintonMotionType = BadmintonMotionType.NONE;
	private static float badmintonSwingStartWindup = 0.0F;
	private static boolean badmintonSwingAirborne = false;
	private static float matchStamina = com.whale.ballsports.core.match.MatchStamina.MAX_STAMINA;
	private static boolean matchStaminaActive = false;

	public static BadmintonServeStyle badmintonServeStyle() {
		return badmintonServeStyle;
	}

	public static BadmintonServeStyle toggleBadmintonServeStyle() {
		badmintonServeStyle = (badmintonServeStyle == BadmintonServeStyle.BACKHAND)
				? BadmintonServeStyle.FOREHAND
				: BadmintonServeStyle.BACKHAND;
		return badmintonServeStyle;
	}

	public static void startBadmintonServePress() {
		badmintonPressed = false;
		badmintonPressStartNanos = 0L;
		badmintonSwingActive = false;
		badmintonServePressed = true;
		badmintonServePressStartNanos = System.nanoTime();
		badmintonMotionType = badmintonServeStyle == BadmintonServeStyle.BACKHAND
				? BadmintonMotionType.BADMINTON_SERVE_BACKHAND
				: BadmintonMotionType.BADMINTON_SERVE_FOREHAND;
	}

	public static boolean isBadmintonServePressed() {
		return badmintonServePressed;
	}

	public static boolean isBadmintonServeHoldActive() {
		return badmintonServePressed && badmintonServePressStartNanos > 0L
				&& (System.nanoTime() - badmintonServePressStartNanos) >= BADMINTON_SERVE_TAP_NANOS;
	}

	public static float badmintonServeVisualChargeRatio() {
		if (!badmintonServePressed || badmintonServePressStartNanos <= 0L) {
			return 0.0F;
		}
		long elapsed = Math.max(0L, System.nanoTime() - badmintonServePressStartNanos);
		return MathHelper.clamp((float) elapsed / (float) BADMINTON_SERVE_FULL_NANOS, 0.0F, 1.0F);
	}

	public static float badmintonServeHoldPower() {
		if (!badmintonServePressed || badmintonServePressStartNanos <= 0L) {
			return 0.0F;
		}
		long elapsed = Math.max(0L, System.nanoTime() - badmintonServePressStartNanos);
		if (elapsed < BADMINTON_SERVE_TAP_NANOS) {
			return -1.0F;
		}
		float frac = MathHelper.clamp(
				(float) (elapsed - BADMINTON_SERVE_TAP_NANOS) / (float) (BADMINTON_SERVE_FULL_NANOS - BADMINTON_SERVE_TAP_NANOS),
				0.0F, 1.0F);
		return MathHelper.lerp(frac, 0.08F, 1.00F);
	}

	public static float endBadmintonServePress() {
		float p = badmintonServeHoldPower();
		badmintonServePressed = false;
		badmintonServePressStartNanos = 0L;
		return p;
	}

	public static int badmintonTier() {
		return badmintonTier;
	}

	public static void setBadmintonTier(int tier) {
		badmintonTier = MathHelper.clamp(tier, 1, 9);
	}

	public static int adjustBadmintonTier(int delta) {
		setBadmintonTier(badmintonTier + delta);
		return badmintonTier;
	}

	public static void startBadmintonPress(boolean rightButton) {
		badmintonPressed = true;
		badmintonPressRight = rightButton;
		badmintonPressStartNanos = System.nanoTime();
		badmintonSwingActive = false;
		badmintonMotionType = rightButton ? BadmintonMotionType.UNDERHAND_SCOOP : BadmintonMotionType.HIGH_CLEAR_DRIVE;
	}

	public static boolean isBadmintonPressed() {
		return badmintonPressed;
	}

	public static boolean isBadmintonPressRight() {
		return badmintonPressRight;
	}

	public static boolean isBadmintonHoldActive() {
		return badmintonPressed && (System.nanoTime() - badmintonPressStartNanos) >= BADMINTON_TAP_THRESHOLD_NANOS;
	}

	/** 供羽毛球专属视觉动画使用的即时蓄力比例（按下即平滑起势，无 150ms 死区，与乒乓球完全独立）。 */
	public static float badmintonVisualChargeRatio() {
		if (!badmintonPressed || badmintonPressStartNanos <= 0L) {
			return 0.0F;
		}
		long elapsed = Math.max(0L, System.nanoTime() - badmintonPressStartNanos);
		return MathHelper.clamp((float) elapsed / (float) BADMINTON_VISUAL_CHARGE_NANOS, 0.0F, 1.0F);
	}

	public static double badmintonHoldChargePower() {
		if (!badmintonPressed) {
			return com.whale.ballsports.sport.badminton.physics.BadmintonPhysics.powerForTier(badmintonTier);
		}
		long elapsed = System.nanoTime() - badmintonPressStartNanos;
		if (elapsed < BADMINTON_TAP_THRESHOLD_NANOS) {
			return com.whale.ballsports.sport.badminton.physics.BadmintonPhysics.powerForTier(badmintonTier);
		}
		double frac = MathHelper.clamp(
				(double) (elapsed - BADMINTON_TAP_THRESHOLD_NANOS) / (double) (BADMINTON_HOLD_FULL_NANOS - BADMINTON_TAP_THRESHOLD_NANOS),
				0.0, 1.0);
		return MathHelper.lerp(frac, 0.15, 1.00);
	}

	public static double endBadmintonPress() {
		double power = badmintonHoldChargePower();
		badmintonPressed = false;
		badmintonPressStartNanos = 0L;
		return power;
	}

	public static void startBadmintonSwing(BadmintonMotionType motion, float startWindup, boolean airborne) {
		badmintonMotionType = motion != null ? motion : BadmintonMotionType.HIGH_CLEAR_DRIVE;
		badmintonSwingStartWindup = MathHelper.clamp(startWindup, 0.0F, 1.0F);
		badmintonSwingAirborne = airborne;
		if (badmintonMotionType == BadmintonMotionType.JUMP_SMASH) {
			badmintonSwingDurationNanos = BADMINTON_SMASH_SWING_NANOS;
		} else if (badmintonMotionType == BadmintonMotionType.UNDERHAND_SCOOP) {
			badmintonSwingDurationNanos = BADMINTON_SCOOP_SWING_NANOS;
		} else if (badmintonMotionType == BadmintonMotionType.BADMINTON_SERVE_BACKHAND
				|| badmintonMotionType == BadmintonMotionType.BADMINTON_SERVE_FOREHAND) {
			badmintonSwingDurationNanos = BADMINTON_SERVE_SWING_NANOS;
		} else {
			badmintonSwingDurationNanos = BADMINTON_CLEAR_SWING_NANOS;
		}
		badmintonSwingStartNanos = System.nanoTime();
		badmintonSwingActive = true;
	}

	public static boolean isBadmintonSwinging() {
		if (!badmintonSwingActive) {
			return false;
		}
		long elapsed = System.nanoTime() - badmintonSwingStartNanos;
		if (elapsed < 0L || elapsed > badmintonSwingDurationNanos) {
			badmintonSwingActive = false;
			return false;
		}
		return true;
	}

	public static float badmintonSwingProgress() {
		if (!isBadmintonSwinging()) {
			return 0.0F;
		}
		long elapsed = System.nanoTime() - badmintonSwingStartNanos;
		return MathHelper.clamp((float) elapsed / (float) badmintonSwingDurationNanos, 0.0F, 1.0F);
	}

	public static BadmintonMotionType badmintonMotionType() {
		return badmintonMotionType;
	}

	public static float badmintonSwingStartWindup() {
		return badmintonSwingStartWindup;
	}

	public static boolean isBadmintonSwingAirborne() {
		return badmintonSwingAirborne;
	}

	public static void cancelBadmintonPress() {
		badmintonPressed = false;
		badmintonPressStartNanos = 0L;
		badmintonServePressed = false;
		badmintonServePressStartNanos = 0L;
		badmintonSwingActive = false;
		badmintonMotionType = BadmintonMotionType.NONE;
	}

	public static float matchStamina() {
		return matchStamina;
	}

	public static boolean isMatchStaminaActive() {
		return matchStaminaActive;
	}

	public static void updateStaminaState(float stamina, boolean active) {
		matchStamina = com.whale.ballsports.core.match.MatchStamina.clamp(stamina);
		matchStaminaActive = active;
	}
}
