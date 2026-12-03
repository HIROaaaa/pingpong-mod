package com.whale.ballsports.core.client;

import com.whale.ballsports.core.util.ArmPose;
import com.whale.ballsports.core.util.PlayerHand;
import com.whale.ballsports.core.util.StrokeType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.util.Arm;
import net.minecraft.util.math.MathHelper;

/**
 * 乒乓球动作 → 玩家骨骼姿态与关节弯曲（{@link PingPongPlayerAnimation} 共用）。
 *
 * <p>同时负责计算：
 * <ul>
 *   <li>持拍臂与辅助臂的肩部旋转 + 肘部平滑弯曲（弯矩 + 弯曲轴向角）；</li>
 *   <li>躯干腰部平滑弯曲与转体（配合 playerAnimator 的 upperPart 矩阵同步，头部与双臂随腰部一起弯）；</li>
 *   <li>双膝微屈与身体重心微沉（让发力动作更有乒乓球架势）；</li>
 *   <li>帧率无关的指数缓动（按真实帧间隔折算，30fps 与 240fps 收敛速度一致）。</li>
 * </ul>
 */
public final class BallSportsModelPose {

	/** 每个玩家实例各自持有的一份平滑姿态状态。 */
	public static final class PoseState {
		float armPitch;
		float armYaw;
		float armRoll;
		float elbowBend;
		float elbowAxis;

		float offArmPitch;
		float offArmYaw;
		float offArmRoll;
		float offElbowBend;

		float bodyPitch;
		float bodyYaw;
		float waistBend;
		float waistAxis;
		float legBend;
		float headYaw;
		float bodyOffsetY;

		float curArmPitch;
		float curArmYaw;
		float curArmRoll;
		float curElbowBend;
		float curElbowAxis;

		float curOffArmPitch;
		float curOffArmYaw;
		float curOffArmRoll;
		float curOffElbowBend;

		float curBodyPitch;
		float curBodyYaw;
		float curWaistBend;
		float curWaistAxis;
		float curLegBend;
		float curHeadYaw;
		float curBodyOffsetY;

		boolean active;
		boolean paddleLeftHand;
		boolean bendsActive;
		long lastFrameNanos;

		public boolean isRest() {			return !active
					&& Math.abs(curArmPitch) < 0.05F && Math.abs(curArmYaw) < 0.05F
					&& Math.abs(curArmRoll) < 0.05F && Math.abs(curElbowBend) < 0.05F
					&& Math.abs(curOffArmPitch) < 0.05F && Math.abs(curOffElbowBend) < 0.05F
					&& Math.abs(curBodyPitch) < 0.05F && Math.abs(curBodyYaw) < 0.05F
					&& Math.abs(curWaistBend) < 0.05F && Math.abs(curLegBend) < 0.05F
					&& Math.abs(curHeadYaw) < 0.05F && Math.abs(curBodyOffsetY) < 0.001F;
		}

		void resetTargets() {
			armPitch = 0.0F;
			armYaw = 0.0F;
			armRoll = 0.0F;
			elbowBend = 0.0F;
			elbowAxis = 0.0F;

			offArmPitch = 0.0F;
			offArmYaw = 0.0F;
			offArmRoll = 0.0F;
			offElbowBend = 0.0F;

			bodyPitch = 0.0F;
			bodyYaw = 0.0F;
			waistBend = 0.0F;
			waistAxis = 0.0F;
			legBend = 0.0F;
			headYaw = 0.0F;
			bodyOffsetY = 0.0F;
		}
	}

	private static final float EASE_WINDUP = 0.22F;
	private static final float EASE_FORWARD = 0.48F;
	private static final float EASE_FOLLOW = 0.20F;
	private static final float EASE_IDLE = 0.16F;

	/** 供诊断与脚本校验的基础弯曲量（度） */
	private static final float BEND_BASE = 46.0F;
	private static final float BEND_WINDUP = 28.0F;

	/** 调试弯矩覆盖（度）；< 0 表示关闭覆盖，跟随动作。 */
	private static float bendOverride = -1.0F;

	private static long diagMixinHits;
	private static long diagHoldingFrames;
	private static float diagLastElbowBend;
	private static float diagLastWaistBend;
	private static float diagLastArmPitch;
	private static float diagLastArmYaw;
	private static boolean bendChecked;
	private static boolean bendAvailable;

	/** 每个玩家一份姿态状态（按 UUID 隔离，联机时各算各的）。 */
	private static final java.util.Map<java.util.UUID, PoseState> STATES =
			new java.util.concurrent.ConcurrentHashMap<>();
	/** 已经 {@code initBend} 过的部件（bendy 的 "bend" mutator 只注册一次）。 */
	private static final java.util.Map<net.minecraft.client.model.ModelPart, Boolean> INITIALIZED_PARTS =
			new java.util.WeakHashMap<>();

	private static long diagBendCalls;
	private static long diagBendFailures;
	private static String diagLastBendError = "（无）";
	private static boolean bendReflectionAttempted;
	private static Object bendHelperInstance;
	private static java.lang.reflect.Method initBendMethod;
	private static java.lang.reflect.Method bendAnglesMethod;
	private static java.lang.reflect.Method bendPairMethod;

	private BallSportsModelPose() {
	}

	/** 取得/创建某玩家的姿态状态。 */
	public static PoseState stateFor(java.util.UUID uuid) {
		return STATES.computeIfAbsent(uuid, key -> new PoseState());
	}

	public static PoseState lookup(java.util.UUID uuid) {
		return uuid == null ? null : STATES.get(uuid);
	}

	public static void forget(java.util.UUID uuid) {
		if (uuid != null) {
			STATES.remove(uuid);
		}
	}

	public static void setBendOverride(float degrees) {
		bendOverride = degrees;
	}

	public static float bendOverride() {
		return bendOverride;
	}

	public static void clear() {
		diagHoldingFrames = 0;
		diagLastElbowBend = 0.0F;
		diagLastWaistBend = 0.0F;
		diagLastArmPitch = 0.0F;
		diagLastArmYaw = 0.0F;
		STATES.clear();
	}

	public static void noteMixinHit() {
		diagMixinHits++;
	}

	public static void probeBendSupport() {
		bendAvailable();
	}

	public static boolean bendAvailable() {
		if (bendChecked) {
			return bendAvailable;
		}
		bendChecked = true;
		try {
			Class<?> helperClass = Class.forName("dev.kosmx.playerAnim.impl.Helper");
			Object enabled = helperClass.getMethod("isBendEnabled").invoke(null);
			bendAvailable = Boolean.TRUE.equals(enabled);
			if (!bendAvailable) {
				com.whale.ballsports.BallSportsMod.LOGGER.warn(
						"[ballsports] 未检测到 bendy-lib：动作照常播放，但手臂/躯干的顶点平滑弯曲不会出现。"
								+ "请安装客户端 mod：bendy-lib（4.0.0+）。");
			} else {
				com.whale.ballsports.BallSportsMod.LOGGER.info(
						"[ballsports] 已检测到 bendy-lib：手臂、躯干与膝盖将启用平滑顶点弯曲。");
			}
		} catch (Throwable error) {
			bendAvailable = false;
			com.whale.ballsports.BallSportsMod.LOGGER.info("[ballsports] 未检测到 playerAnimator/bendy-lib，已自动降级为原版刚体动作。");
		}
		return bendAvailable;
	}

	public static String diagnostics() {
		String sodiumStatus = !BendySodiumCompat.isSodiumLoaded()
				? "未加载"
				: (BendySodiumCompat.isActive()
						? "已激活（已接管弯曲部件渲染 " + BendySodiumCompat.compatRenderCount() + " 次）"
						: "未激活（bendy-lib 不可用）");
		return "Mixin 注入命中: " + diagMixinHits + " 次（其中持拍渲染 " + diagHoldingFrames + " 帧）\n"
				+ "bendy-lib 可用: " + (bendAvailable() ? "是" : "否")
				+ " / Sodium 弯曲兼容: " + sodiumStatus + "\n"
				+ "关节弯曲调用: 成功 " + diagBendCalls + " 次 / 失败 " + diagBendFailures + " 次"
				+ (diagBendFailures > 0 ? "（最近错误：" + diagLastBendError + "）" : "") + "\n"
				+ "最近肘部弯矩: " + String.format("%.1f", diagLastElbowBend)
				+ "° / 腰部弯矩: " + String.format("%.1f", diagLastWaistBend)
				+ "° / 大臂俯仰: " + String.format("%.1f", diagLastArmPitch)
				+ "° / 横向偏转: " + String.format("%.1f", diagLastArmYaw) + "°";
	}

	/** 更新目标姿态并按本帧耗时做平滑插值。 */
	public static void updateAndStep(PoseState st, AbstractClientPlayerEntity player, float tickDelta) {
		boolean holdingPingPong = player.getMainHandStack().isOf(com.whale.ballsports.core.registry.ModItems.PINGPONG_PADDLE);
		boolean holdingBadminton = player.getMainHandStack().isOf(com.whale.ballsports.core.registry.ModItems.BADMINTON_RACKET);
		boolean holding = holdingPingPong || holdingBadminton;
		boolean leftMain = player.getMainArm() == Arm.LEFT;
		st.paddleLeftHand = leftMain;

		float swing = 0.0F;
		if (!holding) {
			st.active = false;
			st.resetTargets();
		} else if (holdingBadminton) {
			st.active = true;
			diagHoldingFrames++;

			boolean local = player == MinecraftClient.getInstance().player;
			double sideMirror = leftMain ? -1.0 : 1.0;

			BallSportsClientState.BadmintonMotionType motion;
			BallSportsAnimations.BadmintonPhases bPhases;
			if (local) {
				boolean serveCharging = BallSportsClientState.isBadmintonServePressed();
				boolean charging = serveCharging || BallSportsClientState.isBadmintonPressed();
				boolean swinging = BallSportsClientState.isBadmintonSwinging();
				float chargeRatio = serveCharging
						? BallSportsClientState.badmintonServeVisualChargeRatio()
						: (charging ? BallSportsClientState.badmintonVisualChargeRatio() : 0.0F);
				float progress = BallSportsClientState.badmintonSwingProgress();
				if (serveCharging) {
					motion = BallSportsClientState.badmintonServeStyle() == BallSportsClientState.BadmintonServeStyle.BACKHAND
							? BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
							: BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND;
				} else if (charging) {
					motion = BallSportsClientState.isBadmintonPressRight()
							? BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP
							: (!player.isOnGround()
							? BallSportsClientState.BadmintonMotionType.JUMP_SMASH
							: BallSportsClientState.BadmintonMotionType.HIGH_CLEAR_DRIVE);
				} else if (swinging) {
					motion = BallSportsClientState.badmintonMotionType();
				} else {
					motion = BallSportsClientState.BadmintonMotionType.NONE;
				}
				bPhases = BallSportsAnimations.computeBadmintonPhases(
						swinging, progress, charging, chargeRatio,
						BallSportsClientState.badmintonSwingStartWindup(), motion);
			} else {
				PaddlePoseCache.Pose cached = PaddlePoseCache.get(player.getUuid());
				StrokeType stroke = cached.stroke != null ? cached.stroke : StrokeType.DRIVE_FOREHAND;
				boolean swinging = cached.swingTicks > 0;
				float progress = PaddlePoseCache.swingProgressOf(cached, tickDelta);
				if (stroke == StrokeType.BADMINTON_SERVE_BACKHAND) {
					motion = BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND;
				} else if (stroke == StrokeType.BADMINTON_SERVE_FOREHAND) {
					motion = BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND;
				} else if (stroke.isPush()) {
					motion = BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP;
				} else if (stroke.isChop()) {
					motion = BallSportsClientState.BadmintonMotionType.JUMP_SMASH;
				} else {
					motion = BallSportsClientState.BadmintonMotionType.HIGH_CLEAR_DRIVE;
				}
				bPhases = BallSportsAnimations.computeBadmintonPhases(
						swinging, progress, false, 0.0F, cached.swingStartWindup, motion);
			}

			float w = bPhases.windup;
			float s = bPhases.strike;
			swing = bPhases.swinging ? s : (bPhases.charging ? w : 0.0F);

			float pitch = -28.0F;
			float yaw = 0.0F;
			float roll = 0.0F;
			double targetBend = 32.0;
			double targetAxis = 0.0;
			float bodyPitch = 2.0F;
			float bodyYaw = 0.0F;

			if (w > 1.0e-4F || s > 1.0e-4F) {
				if (motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND) {
					// 第三人称反手发球：右臂屈肘横架于胸腹正前方，松球瞬间果断向前偏外短促推击弹出
					pitch = -40.0F * w - 62.0F * s;
					yaw = 28.0F * w - 16.0F * s;
					roll = 16.0F * w - 8.0F * s;
					targetBend = 68.0 * w + 20.0 * s;
					bodyPitch = 5.0F * w;
				} else if (motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND) {
					// 第三人称正手发球：右大臂大幅向右后下方后摆引拍，随转体送肩从右后下往前上方高高挥起
					pitch = 42.0F * w - 108.0F * s;
					yaw = -26.0F * w + 20.0F * s;
					roll = 24.0F * w - 8.0F * s;
					targetBend = 18.0 * w + 28.0 * s;
					bodyPitch = 8.0F * w - 6.0F * s;
					bodyYaw = -24.0F * w + 22.0F * s;
				} else if (motion == BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP) {
					// 右键低手兜捞：保持拍面正朝前（yaw=0, roll=0），大臂前下深压低探后由下往上大力挑起
					pitch = -14.0F + 38.0F * w - 108.0F * s;
					targetBend = 18.0 - 10.0 * w + 46.0 * s;
					bodyPitch = 18.0F * w - 8.0F * s;
				} else if (motion == BallSportsClientState.BadmintonMotionType.JUMP_SMASH) {
					// 空中跳杀：沿正前方高举过顶 -> 猛烈向前下劈砍
					pitch = -28.0F - 134.0F * w + 10.0F * s;
					targetBend = 40.0 + 44.0 * w - 24.0 * s;
					bodyPitch = -10.0F * w + 20.0F * s;
				} else {
					// 左键高远 / 平抽：沿正前方高位举拍蓄势 -> 快速前下鞭打
					pitch = -28.0F - 118.0F * w - 8.0F * s;
					targetBend = 36.0 + 38.0 * w - 16.0 * s;
					bodyPitch = -8.0F * w + 12.0F * s;
				}
			}
			if (bendOverride >= 0.0F) {
				targetBend = bendOverride;
			}

			st.armPitch = pitch;
			st.armYaw = (float) (yaw * sideMirror);
			st.armRoll = (float) (roll * sideMirror);
			st.elbowBend = (float) MathHelper.clamp(targetBend, 0.0, 125.0);
			st.elbowAxis = (float) (targetAxis * sideMirror);

			// 副臂：反手发球胸前托球、正手发球侧伸向右方水平放球，其余拍型保持平衡张开
			if (motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND && (w > 1.0e-4F || s > 1.0e-4F)) {
				float offHold = MathHelper.clamp(w * 1.25F + s * 0.25F, 0.0F, 1.0F);
				st.offArmPitch = -74.0F * offHold;
				st.offArmYaw = (float) (-28.0F * offHold * sideMirror);
				st.offArmRoll = 0.0F;
				st.offElbowBend = 58.0F * offHold;
			} else if (motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND && (w > 1.0e-4F || s > 1.0e-4F)) {
				float offHold = MathHelper.clamp(w * 1.25F + s * 0.25F, 0.0F, 1.0F);
				st.offArmPitch = -58.0F * offHold + 12.0F * s;
				st.offArmYaw = (float) (-34.0F * offHold * sideMirror);
				st.offArmRoll = 0.0F;
				st.offElbowBend = 34.0F * offHold;
			} else {
				st.offArmPitch = -24.0F - 24.0F * w + 10.0F * s;
				st.offArmYaw = (float) ((14.0F * w - 12.0F * s) * sideMirror);
				st.offArmRoll = (float) ((-14.0F - 14.0F * w - 8.0F * s) * sideMirror);
				st.offElbowBend = 34.0F + 24.0F * w + 10.0F * s;
			}

			st.bodyPitch = bodyPitch;
			st.bodyYaw = (float) (bodyYaw * sideMirror);
			st.waistBend = (float) MathHelper.clamp(12.0F + 14.0F * Math.max(w, s), 0.0F, 32.0F);
			st.waistAxis = (float) ((-18.0F * w + 22.0F * s) * sideMirror);
			st.legBend = (float) MathHelper.clamp(14.0F + 12.0F * Math.max(w, s), 0.0F, 36.0F);
			st.headYaw = (float) (-bodyYaw * 0.55F * sideMirror);
			st.bodyOffsetY = -(st.legBend / 36.0F) * 0.045F;
		} else {
			st.active = true;
			diagHoldingFrames++;

			boolean local = player == MinecraftClient.getInstance().player;
			PaddlePoseCache.Pose cached = PaddlePoseCache.get(player.getUuid());
			PlayerHand hand = holdingBadminton ? PlayerHand.FOREHAND : (local ? BallSportsClientState.hand() : cached.hand);
			swing = local ? BallSportsClientState.swingProgress(tickDelta) : PaddlePoseCache.swingProgressOf(cached, tickDelta);
			StrokeType stroke = local ? BallSportsClientState.lastStroke() : cached.stroke;
			double tiltForPose = holdingBadminton ? 0.0 : (local ? BallSportsClientState.tilt() : cached.tilt);
			boolean isSwinging = local ? BallSportsClientState.isSwinging() : cached.swingTicks > 0;
			boolean isCharging = local && (holdingBadminton
					? BallSportsClientState.isBadmintonHoldActive()
					: BallSportsClientState.isCharging());
			double chargeRatio = local ? (holdingBadminton
					? BallSportsClientState.badmintonHoldChargePower()
					: BallSportsClientState.chargeRatio(tickDelta)) : 0.0;
			float startWindup = local ? BallSportsClientState.swingStartWindup() : cached.swingStartWindup;

			if (local) {
				StrokeType preview = BallSportsClient.previewStroke(MinecraftClient.getInstance());
				if (preview != null) {
					stroke = preview;
				}
			}

			BallSportsAnimations.Phases phases = BallSportsAnimations.computePhases(
					isSwinging, swing, isCharging, chargeRatio, startWindup);
			double windup = phases.windup;
			double forward = phases.forward;
			double follow = phases.follow;

			StrokeType s = stroke == null ? StrokeType.DRIVE_FOREHAND : stroke;
			boolean forehand = hand == PlayerHand.FOREHAND;
			double handed = forehand ? 1.0 : -1.0;
			// 模型镜像符号：右手持拍时 +1，左手持拍时水平方向整体镜像
			double sideMirror = leftMain ? -1.0 : 1.0;

			ArmPose.Angles angles = ArmPose.anglesFor(s, forehand, windup, forward, follow);

			float pitch = (float) angles.pitch;
			if (holdingBadminton && s == StrokeType.PUSH_FOREHAND) {
				// 羽毛球右键低手兜捞：蓄力沉臂低探，前挥由下往上斜前上方兜挑
				pitch = (float) (-16.0 + 38.0 * windup - 96.0 * forward - 42.0 * follow);
			} else if (s == StrokeType.CHOP_FOREHAND) {
				// 正手削球：举手如举斧（肩前上方高位），随后大臂与小臂同时下砸至腰胯低位
				pitch += (float) (56.0 * windup + 44.0 * forward + 36.0 * follow);
			} else if (s == StrokeType.CHOP_BACKHAND) {
				// 反手削球：身前高位引拍，下砸收底位置明显比原先更低
				pitch += (float) (80.0 * windup + 40.0 * forward + 34.0 * follow);
			}
			float yaw = (float) ((holdingBadminton && s == StrokeType.PUSH_FOREHAND ? (-22.0 * forward) : angles.yaw) * sideMirror);
			float roll = (float) (angles.roll * sideMirror);

			// ---- 肘部平滑弯曲与朝向轴 ----
			// 注：playerAnimator 的 HeldItemMixin 对 elbowAxis 取反，非零 axis 会使手臂网格与球拍反向劈叉；
			// 待机与反手全套保持 elbowAxis = 0° 靠 armYaw 收进身体前方，确保小臂与球拍严格同轴不外翻、不偏离手心。
			double targetBend;
			double targetAxis;
			if (holdingBadminton && s == StrokeType.PUSH_FOREHAND) {
				targetBend = 42.0 - 20.0 * windup + 34.0 * forward + 16.0 * follow;
				targetAxis = 10.0 * forward;
			} else if (s == StrokeType.PUSH_FOREHAND || s == StrokeType.PUSH_BACKHAND) {
				targetBend = forehand
						? (46.0 + 12.0 * windup - 22.0 * forward - 10.0 * follow)
						: (62.0 + 4.0 * windup - 18.0 * forward - 8.0 * follow);
				targetAxis = forehand ? (12.0 * forward) : 0.0;
			} else if (s == StrokeType.CHOP_FOREHAND || s == StrokeType.CHOP_BACKHAND) {
				// 削球：高举起手后伸肘往下砸至腰胯前更低位
				targetBend = forehand
						? (62.0 + 12.0 * windup - 42.0 * forward - 30.0 * follow)
						: (68.0 + 4.0 * windup - 42.0 * forward - 32.0 * follow);
				targetAxis = forehand ? (-6.0 * windup + 6.0 * forward) : 0.0;
			} else if (s == StrokeType.LOOP_FOREHAND) {
				// 正手拉弧圈：待机 0° 居中，向上鞭打迎前时屈肘收至额前
				targetBend = 44.0 - 12.0 * windup + 42.0 * forward + 24.0 * follow;
				targetAxis = 18.0 * forward + 14.0 * follow;
			} else if (!forehand) {
				// 反手待机/攻球/拉球：elbowAxis = 0° 锁定小臂与拍子，靠肩部 armYaw=-48° 横收于身体正前方；
				// 反手拉球蓄力时舒展肘部使小臂随蓄力明显下压至膝前，挥出时再往上抽起
				targetBend = s.isLoop()
						? (72.0 - 26.0 * windup - 18.0 * forward - 10.0 * follow)
						: (72.0 + 4.0 * windup - 22.0 * forward - 10.0 * follow);
				targetAxis = 0.0;
			} else {
				// 正手攻球 / 待机：待机时 axis=0° 消除手持劈叉，仅前挥轻微随动
				targetBend = 46.0 - 6.0 * windup + 30.0 * forward + 18.0 * follow;
				targetAxis = 16.0 * forward + 12.0 * follow;
			}
			if (bendOverride >= 0.0F) {
				targetBend = bendOverride;
			}

			st.armPitch = pitch;
			st.armYaw = yaw;
			st.armRoll = roll;
			st.elbowBend = (float) MathHelper.clamp(targetBend, 0.0, 125.0);
			st.elbowAxis = (float) (targetAxis * sideMirror);

			// ---- 辅助臂平衡姿态（也带肘弯，不再僵硬下垂） ----
			st.offArmPitch = (float) (-18.0 - 16.0 * windup - 10.0 * forward);
			st.offArmYaw = (float) ((10.0 * windup - 8.0 * forward) * sideMirror);
			st.offArmRoll = (float) ((-10.0 - 6.0 * windup) * sideMirror);
			st.offElbowBend = (float) (34.0 + 20.0 * windup + 8.0 * forward);

			// ---- 躯干转体 + 腰部平滑弯曲 + 膝盖微屈 ----
			st.bodyPitch = (float) (angles.bodyPitch * 0.45);
			st.bodyYaw = (float) (angles.bodyYaw * 0.90 * sideMirror);
			double baseWaist = (s == StrokeType.CHOP_FOREHAND || s == StrokeType.CHOP_BACKHAND)
					? (6.0 + 2.0 * windup + 18.0 * forward + 10.0 * follow)
					: (10.0 + 12.0 * windup + 12.0 * forward + 6.0 * follow);
			st.waistBend = (float) MathHelper.clamp(baseWaist, 0.0, 32.0);
			st.waistAxis = (float) ((-16.0 * windup + 20.0 * forward) * handed * sideMirror);
			st.legBend = (float) MathHelper.clamp(15.0 + 12.0 * windup + 10.0 * forward, 0.0, 36.0);
			st.headYaw = (float) (-angles.bodyYaw * 0.48 * sideMirror);
			st.bodyOffsetY = -(st.legBend / 36.0F) * 0.045F;
		}

		float k = easeForFrame(st, easeFor(st.active, swing));
		st.curArmPitch = ease(st.curArmPitch, st.armPitch, k);
		st.curArmYaw = ease(st.curArmYaw, st.armYaw, k);
		st.curArmRoll = ease(st.curArmRoll, st.armRoll, k);
		st.curElbowBend = ease(st.curElbowBend, st.elbowBend, k);
		st.curElbowAxis = ease(st.curElbowAxis, st.elbowAxis, k);

		st.curOffArmPitch = ease(st.curOffArmPitch, st.offArmPitch, k);
		st.curOffArmYaw = ease(st.curOffArmYaw, st.offArmYaw, k);
		st.curOffArmRoll = ease(st.curOffArmRoll, st.offArmRoll, k);
		st.curOffElbowBend = ease(st.curOffElbowBend, st.offElbowBend, k);

		st.curBodyPitch = ease(st.curBodyPitch, st.bodyPitch, k);
		st.curBodyYaw = ease(st.curBodyYaw, st.bodyYaw, k);
		st.curWaistBend = ease(st.curWaistBend, st.waistBend, k);
		st.curWaistAxis = ease(st.curWaistAxis, st.waistAxis, k);
		st.curLegBend = ease(st.curLegBend, st.legBend, k);
		st.curHeadYaw = ease(st.curHeadYaw, st.headYaw, k);
		st.curBodyOffsetY = ease(st.curBodyOffsetY, st.bodyOffsetY, k);

		if (st.active) {
			diagLastElbowBend = st.curElbowBend;
			diagLastWaistBend = st.curWaistBend;
			diagLastArmPitch = st.curArmPitch;
			diagLastArmYaw = st.curArmYaw;
		}
	}

	private static float ease(float currentValue, float target, float k) {
		return currentValue + (target - currentValue) * k;
	}

	/**
	 * 把当前平滑姿态**直接写进玩家模型**（在 {@code setAngles} 末尾执行）。
	 *
	 * <h2>为什么回到「直接改 ModelPart」这条路（2026-11-28 回归）</h2>
	 * 11/26 的一次重构把玩家动作改成「注册 playerAnimator 的 {@code IAnimation} 层、
	 * 由它调 {@code get3DTransform} 来做」——结果用户实测「玩家的平滑弯曲动作渲染没了」。
	 * 1.9.16（committed）里同一套动作是**我们自己**在 mixin 里加旋转 + 直接调
	 * {@code IBendHelper.initBend/bend} 做关节弯曲的，那是被验证过可用的路径。
	 * 现在保留新版调好的姿态参数（{@link #updateAndStep}），但渲染改回自己动手：
	 * 少一层外部依赖，出问题也不需要用户重启一轮才知道。
	 *
	 * <p>注意：这里只做**加法**，因为原版 {@code setAngles} 每帧都会**重新赋值**
	 * pitch/yaw/roll；但 pivot（枢轴）不会每帧重置，所以这里绝不改 pivot，
	 * 否则每帧累加会把模型拖走。</p>
	 */
	public static void applyToModel(PoseState st, net.minecraft.client.model.ModelPart rightArm,
									net.minecraft.client.model.ModelPart leftArm,
									net.minecraft.client.model.ModelPart body,
									net.minecraft.client.model.ModelPart head,
									net.minecraft.client.model.ModelPart hat,
									net.minecraft.client.model.ModelPart rightLeg,
									net.minecraft.client.model.ModelPart leftLeg,
									boolean leftMain) {
		if (st == null || rightArm == null || leftArm == null || body == null || head == null) {
			return;
		}
		net.minecraft.client.model.ModelPart paddleArm = leftMain ? leftArm : rightArm;
		net.minecraft.client.model.ModelPart otherArm = leftMain ? rightArm : leftArm;

		paddleArm.pitch += toRadians(st.curArmPitch);
		paddleArm.yaw += toRadians(st.curArmYaw);
		paddleArm.roll += toRadians(st.curArmRoll);
		diagLastArmPitch = st.curArmPitch;
		diagLastArmYaw = st.curArmYaw;

		otherArm.pitch += toRadians(st.curOffArmPitch);
		otherArm.yaw += toRadians(st.curOffArmYaw);
		otherArm.roll += toRadians(st.curOffArmRoll);

		body.pitch += toRadians(st.curBodyPitch);
		body.yaw += toRadians(st.curBodyYaw);

		// 【头和头发必须一起转】原版把 hat 的旋转复制自 head，我们改 head 之后不带上 hat
		// 就会出现「只有头和头发分离了」。hat 枢轴与 head 相同，加同样的增量即可。
		float headDelta = toRadians(st.curHeadYaw - st.curBodyYaw * 0.5F);
		head.yaw += headDelta;
		if (hat != null) {
			hat.yaw += headDelta;
		}

		st.bendsActive = true;
		// ---- 关节弯曲（顶点级形变，底层 bendy-lib）----
		// playerAnimator 对手臂/腿以 Direction.UP 初始化，对躯干以 Direction.DOWN 初始化；
		// IBendHelper.bend 签名是 (ModelPart, bendAxisRad, bendValueRad)，正负号遵循：
		// - 手臂（UP）：负值 bend 让小臂向身前（-Z）自然屈肘
		// - 躯干（DOWN）：正值 bend 让上半身在腰部向身前（-Z）前倾
		// - 腿部（UP）：正值 bend 让小腿向身后（+Z）自然曲膝
		applyJointBend(paddleArm, st.curElbowBend, st.curElbowAxis, -1.0F,
				net.minecraft.util.math.Direction.UP, true);
		applyJointBend(otherArm, st.curOffElbowBend, 0.0F, -1.0F,
				net.minecraft.util.math.Direction.UP, false);
		applyJointBend(body, Math.min(st.curWaistBend, 30.0F), st.curWaistAxis, 1.0F,
				net.minecraft.util.math.Direction.DOWN, false);
		if (rightLeg != null && leftLeg != null) {
			applyJointBend(rightLeg, st.curLegBend, 0.0F, 1.0F,
					net.minecraft.util.math.Direction.UP, false);
			applyJointBend(leftLeg, st.curLegBend, 0.0F, 1.0F,
					net.minecraft.util.math.Direction.UP, false);
		}
	}

	/** 回到静止姿态后清理一次残留的 bendy-lib 激活态，避免空闲玩家继续走逐立方体慢路径。 */
	public static boolean clearModelBendsIfNeeded(PoseState st,
												  net.minecraft.client.model.ModelPart rightArm,
												  net.minecraft.client.model.ModelPart leftArm,
												  net.minecraft.client.model.ModelPart body,
												  net.minecraft.client.model.ModelPart rightLeg,
												  net.minecraft.client.model.ModelPart leftLeg) {
		if (st == null || !st.bendsActive) {
			return false;
		}
		st.bendsActive = false;
		clearJointBend(rightArm);
		clearJointBend(leftArm);
		clearJointBend(body);
		clearJointBend(rightLeg);
		clearJointBend(leftLeg);
		return true;
	}

	private static boolean ensureBendReflection() {
		if (!bendAvailable()) {
			return false;
		}
		if (bendReflectionAttempted) {
			return bendHelperInstance != null && initBendMethod != null && bendAnglesMethod != null;
		}
		bendReflectionAttempted = true;
		try {
			Class<?> helperClass = Class.forName("dev.kosmx.playerAnim.impl.animation.IBendHelper");
			bendHelperInstance = helperClass.getField("INSTANCE").get(null);
			initBendMethod = helperClass.getMethod("initBend",
					net.minecraft.client.model.ModelPart.class,
					net.minecraft.util.math.Direction.class);
			bendAnglesMethod = helperClass.getMethod("bend",
					net.minecraft.client.model.ModelPart.class,
					float.class, float.class);
			Class<?> pairClass = Class.forName("dev.kosmx.playerAnim.core.util.Pair");
			bendPairMethod = helperClass.getMethod("bend",
					net.minecraft.client.model.ModelPart.class, pairClass);
			return true;
		} catch (Throwable error) {
			diagBendFailures++;
			diagLastBendError = error.getClass().getSimpleName() + ": " + error.getMessage();
			return false;
		}
	}

	private static void clearJointBend(net.minecraft.client.model.ModelPart part) {
		if (part == null || !INITIALIZED_PARTS.containsKey(part) || !ensureBendReflection() || bendPairMethod == null) {
			return;
		}
		try {
			bendPairMethod.invoke(bendHelperInstance, part, (Object) null);
		} catch (Throwable ignored) {
		}
	}

	/**
	 * 让部件在**中部**弯折（大臂/小臂的折角、腰胯之间、膝盖）。
	 *
	 * <p>注意 {@code IBendHelper.bend(part, bendAxis, bendValue)} 的第 1 个浮点参数是
	 * 弯曲轴方位角、第 2 个浮点参数才是实际弯矩（弧度）。</p>
	 */
	private static void applyJointBend(net.minecraft.client.model.ModelPart part,
									   float bendDegrees, float axisDegrees, float sign,
									   net.minecraft.util.math.Direction initDir, boolean isArm) {
		if (isArm && bendOverride >= 0.0F) {
			bendDegrees = bendOverride;   // 调试覆盖：/ballsports bend <度数>
		}
		if (part == null || !ensureBendReflection()) {
			return;
		}
		if (Math.abs(bendDegrees) < 0.5F) {
			clearJointBend(part);
			return;
		}
		try {
			if (INITIALIZED_PARTS.put(part, Boolean.TRUE) == null) {
				initBendMethod.invoke(bendHelperInstance, part, initDir);
			}
			float signedBend = bendDegrees * sign;
			bendAnglesMethod.invoke(bendHelperInstance, part, toRadians(axisDegrees), toRadians(signedBend));
			diagBendCalls++;
			if (isArm) {
				diagLastElbowBend = bendDegrees;
			}
		} catch (Throwable error) {
			// playerAnimator 换了实现/签名：动作照常，只是不弯。可选依赖的正常降级。
			// 但要把失败记下来 —— 静默失败正是这类问题最耗时间的地方。
			diagBendFailures++;
			String message = error.getClass().getSimpleName() + ": " + error.getMessage();
			if (error.getCause() != null) {
				message += " ← " + error.getCause().getClass().getSimpleName() + ": " + error.getCause().getMessage();
			}
			diagLastBendError = message;
		}
	}

	public static float toRadians(float degrees) {
		return degrees * 0.017453292F;
	}

	private static double smoothstep(double t) {
		double x = MathHelper.clamp(t, 0.0, 1.0);
		return x * x * (3.0 - 2.0 * x);
	}

	private static float easeForFrame(PoseState st, float perTickRatio) {
		float ratio = MathHelper.clamp(perTickRatio, 0.01F, 1.0F);
		long now = System.nanoTime();
		long last = st.lastFrameNanos;
		st.lastFrameNanos = now;
		if (last == 0L) {
			return ratio;
		}
		float frameSeconds = MathHelper.clamp((now - last) / 1.0e9F, 0.002F, 0.1F);
		return (float) (1.0 - Math.pow(1.0 - ratio, frameSeconds * 20.0));
	}

	private static float easeFor(boolean active, float swingProgress) {
		if (!active) {
			return EASE_IDLE;
		}
		if (swingProgress <= 0.0F) {
			return EASE_WINDUP;
		}
		if (swingProgress < 0.72F) {
			return EASE_FORWARD;
		}
		return EASE_FOLLOW;
	}
}
