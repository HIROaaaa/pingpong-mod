package com.whale.ballsports.core.client;

import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.core.util.PlayerHand;
import com.whale.ballsports.core.util.StrokeType;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 球拍姿态 → 矩阵变换，以及第一/第三人称共用的「蓄力引拍 → 挥拍 → 随挥」相位曲线。
 *
 * <h2>关键约定（已与 HUD / 物理统一）</h2>
 * <ul>
 *   <li>{@code tilt > 0}：前倾（拍面上沿朝前方压下 → 上旋）；{@code tilt < 0}：后仰（下旋）；</li>
 *   <li>{@code sideTilt > 0}：拍面右偏；{@code sideTilt < 0}：拍面左偏；</li>
 *   <li>第一人称待机与挥拍明显区分正反手：正手在右侧外张待机并向左扫拍，反手收至胸前中路并向右弹出；</li>
 *   <li>松手瞬间从当前已蓄力到的 {@code startWindup} 直接衔接前挥，再随挥平滑回到准备姿势。</li>
 * </ul>
 */
public final class BallSportsAnimations {

	/** 拍面俯仰的视觉最大角度（度） */
	private static final float TILT_VISUAL_DEGREES = 54.0F;
	/** 拍面侧偏绕 Y 轴（左右朝向）的最大偏转角（度） */
	private static final float SIDE_YAW_DEGREES = 42.0F;
	/** 拍面侧偏附带的轻微腕部侧倾（度） */
	private static final float SIDE_ROLL_DEGREES = 14.0F;
	/** 台内搓球时的躯干前倾角（度） */
	private static final float IN_TABLE_LEAN_DEGREES = 12.0F;
	/** 台内时手臂额外向台内送出的距离（格） */
	private static final float IN_TABLE_LEAN_REACH = 0.06F;

	/**
	 * 第三人称握持位姿配置：显式区分无 Sodium（bendy-lib 弯曲手腕）与有 Sodium 两套握持参数。
	 */
	private static final class GripProfile {
		final float offsetX;
		final float offsetY;
		final float offsetZ;
		final float pitchDeg;
		final float yawDeg;
		final float rollDeg;

		GripProfile(float offsetX, float offsetY, float offsetZ,
					float pitchDeg, float yawDeg, float rollDeg) {
			this.offsetX = offsetX;
			this.offsetY = offsetY;
			this.offsetZ = offsetZ;
			this.pitchDeg = pitchDeg;
			this.yawDeg = yawDeg;
			this.rollDeg = rollDeg;
		}
	}

	// 无 Sodium：围绕 bendy-lib 屈肘后的拳心 (-1/16, 9/16, 0) 居中握柄并沿前臂自然前伸
	private static final GripProfile GRIP_NON_SODIUM_BENT =
			new GripProfile(0.0F, 0.0F, 0.0F, -74.0F, -68.0F, 4.0F);
	private static final GripProfile GRIP_NON_SODIUM_RIGID =
			new GripProfile(0.0F, 0.0F, 0.0F, -52.0F, -68.0F, 4.0F);
	// 有 Sodium：独立设计的 Sodium 握持位姿（兼容弯曲接管激活与刚体回退两条渲染路径）
	private static final GripProfile GRIP_SODIUM_BENT =
			new GripProfile(0.0F, -0.012F, -0.008F, -78.0F, -62.0F, 6.0F);
	private static final GripProfile GRIP_SODIUM_RIGID =
			new GripProfile(0.0F, -0.010F, -0.015F, -52.0F, -66.0F, 4.0F);

	private BallSportsAnimations() {
	}

	/** 第三人称握持是否应跟随 bendy-lib 肘关节弯曲。 */
	public static boolean shouldFollowElbowBend() {
		return BallSportsModelPose.bendAvailable()
				&& (!BendySodiumCompat.isSodiumLoaded() || BendySodiumCompat.isActive());
	}

	private static GripProfile selectThirdPersonGrip(boolean elbowFollowing) {
		if (BendySodiumCompat.isSodiumLoaded()) {
			return elbowFollowing ? GRIP_SODIUM_BENT : GRIP_SODIUM_RIGID;
		}
		return elbowFollowing ? GRIP_NON_SODIUM_BENT : GRIP_NON_SODIUM_RIGID;
	}

	/** 动作四相位权重（都在 0~1 之间，连续无跳变；actionHold 在整个动作及随挥期间保持 1，动作快结束时才平缓转回）。 */
	public static final class Phases {
		public final float windup;
		public final float forward;
		public final float follow;
		public final float actionHold;

		public Phases(float windup, float forward, float follow) {
			this(windup, forward, follow, MathHelper.clamp(windup + forward + follow, 0.0F, 1.0F));
		}

		public Phases(float windup, float forward, float follow, float actionHold) {
			this.windup = windup;
			this.forward = forward;
			this.follow = follow;
			this.actionHold = actionHold;
		}
	}

	/**
	 * 统一计算「蓄力引拍 / 挥拍 / 随挥」三相权重（第一人称和第三人称共用）。
	 */
	public static Phases computePhases(boolean swinging, float swing,
									   boolean charging, double chargeRatio, float startWindup) {
		if (!swinging) {
			if (charging) {
				float w = (float) Math.sqrt(MathHelper.clamp(chargeRatio, 0.0, 1.0));
				float hold = smoothstep((w - 0.15F) / 0.30F);
				return new Phases(w, 0.0F, 0.0F, hold);
			}
			return new Phases(0.0F, 0.0F, 0.0F, 0.0F);
		}

		float t = MathHelper.clamp(swing, 0.0F, 1.0F);
		float s0 = MathHelper.clamp(startWindup, 0.0F, 1.0F);

		float windup;
		float forward;
		float follow;

		if (s0 >= 0.35F) {
			float blendOutWindup = smoothstep(t / 0.34F);
			windup = s0 * (1.0F - blendOutWindup);

			float fwdIn = smoothstep(t / 0.40F);
			float fwdOut = smoothstep((t - 0.45F) / 0.55F);
			forward = fwdIn * (1.0F - fwdOut);

			follow = smoothstep((t - 0.35F) / 0.35F) * (1.0F - smoothstep((t - 0.72F) / 0.28F));
		} else {
			float wIn = smoothstep(t / 0.20F);
			float wOut = smoothstep((t - 0.20F) / 0.24F);
			windup = MathHelper.lerp(wIn, s0, 0.58F) * (1.0F - wOut);

			float fwdIn = smoothstep((t - 0.16F) / 0.28F);
			float fwdOut = smoothstep((t - 0.50F) / 0.50F);
			forward = fwdIn * (1.0F - fwdOut);

			follow = smoothstep((t - 0.42F) / 0.30F) * (1.0F - smoothstep((t - 0.74F) / 0.26F));
		}

		float actionHold = 1.0F - smoothstep((t - 0.78F) / 0.22F);

		return new Phases(windup, forward, follow, actionHold);
	}

	/** 兼容旧签名（无左手与肘弯信息）。 */
	public static void applyThirdPersonWrist(MatrixStack matrices, double tilt, double sideTilt,
											 float progress, PlayerHand hand,
											 StrokeType stroke, Phases phases) {
		applyThirdPersonWrist(matrices, tilt, sideTilt, progress, hand, stroke, phases,
				false, 0.0F, 0.0F, false);
	}

	/** 从玩家模型的平滑姿态中提取肘关节弯曲角与手别，转调第三人称双模式握持变换。 */
	public static void applyThirdPersonWrist(MatrixStack matrices, double tilt, double sideTilt,
											 float progress, PlayerHand hand,
											 StrokeType stroke, Phases phases,
											 BallSportsModelPose.PoseState pose, boolean leftHanded) {
		boolean isMainHeldArm = pose != null && (leftHanded == pose.paddleLeftHand);
		float elbowBend = pose != null && pose.active
				? (isMainHeldArm ? pose.curElbowBend : pose.curOffElbowBend)
				: 0.0F;
		float elbowAxis = pose != null && pose.active && isMainHeldArm
				? pose.curElbowAxis
				: 0.0F;
		boolean followElbow = pose != null && pose.active && pose.bendsActive
				&& shouldFollowElbowBend();
		applyThirdPersonWrist(matrices, tilt, sideTilt, progress, hand, stroke, phases,
				leftHanded, elbowBend, elbowAxis, followElbow);
	}

	/**
	 * 第三人称手持球拍变换（完整双模式握持：先叠加与 bendy-lib 一致的肘关节弯曲，
	 * 再按「无 Sodium / 有 Sodium」选择对应握持位置与拍柄朝向，将拍柄精准卡在拳心内）。
	 */
	public static void applyThirdPersonWrist(MatrixStack matrices, double tilt, double sideTilt,
											 float progress, PlayerHand hand,
											 StrokeType stroke, Phases phases,
											 boolean leftHanded, float elbowBendDeg,
											 float elbowAxisDeg, boolean followElbow) {
		int strokeSign = hand == PlayerHand.FOREHAND ? 1 : -1;
		float handSign = leftHanded ? -1.0F : 1.0F;
		boolean elbowActive = followElbow && elbowBendDeg > 0.5F;

		// 1. 撤销 HeldItemFeatureRenderer 的后置偏移，先绕肘部 (0, 0.25, 0) 做与 bendy-lib 同向旋转，再恢复手部原点
		if (elbowActive) {
			matrices.translate(-handSign / 16.0F, -0.125F, 0.625F);
			matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-180.0F));
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0F));

			matrices.translate(0.0F, 0.25F, 0.0F);
			float axisRad = -BallSportsModelPose.toRadians(elbowAxisDeg);
			Vector3f rotAxis = new Vector3f(MathHelper.cos(axisRad), 0.0F, MathHelper.sin(axisRad));
			matrices.multiply(new Quaternionf().rotateAxis(-BallSportsModelPose.toRadians(elbowBendDeg), rotAxis));
			matrices.translate(0.0F, -0.25F, 0.0F);

			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-90.0F));
			matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0F));
			matrices.translate(handSign / 16.0F, 0.125F, -0.625F);
		}

		// 2. 平移到物理拳心（Arm 坐标系 (-s/16, 9/16, 0)），再叠加有/无 Sodium 专属微调
		GripProfile grip = selectThirdPersonGrip(elbowActive);
		matrices.translate(-grip.offsetX * handSign, -0.125F - grip.offsetZ, 0.0625F - grip.offsetY);

		// 3. 绕手心握柄点旋转出自然前指的横拍握姿 + 腕部倾斜/搓削/挥拍瞬间鞭打
		matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(grip.pitchDeg));
		matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(grip.yawDeg * handSign));
		matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(grip.rollDeg * handSign));

		matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) (-sideTilt * SIDE_YAW_DEGREES * handSign)));
		matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) (tilt * (TILT_VISUAL_DEGREES * 0.65F) * strokeSign)));
		float actionHold = phases != null ? phases.actionHold : 0.0F;
		if (actionHold > 1.0e-4F && stroke != null) {
			if (stroke.isChop()) {
				float chopRoll = hand == PlayerHand.FOREHAND ? -36.0F : 46.0F;
				matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(chopRoll * actionHold * handSign));
			} else if (stroke.isPush()) {
				float pushRoll = hand == PlayerHand.FOREHAND ? -52.0F : 52.0F;
				matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(pushRoll * actionHold * handSign));
			}
		}
		float swing = MathHelper.clamp(progress, 0.0F, 1.0F);
		if (swing > 0.0F) {
			float snap = MathHelper.sin(swing * (float) Math.PI);
			if (stroke == null || !stroke.isChop()) {
				matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(14.0F * snap));
			}
			matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(14.0F * snap * strokeSign * handSign));
		}

		// 4. 在原版第三人称基准的基础上先绕拍柄→拍头轴（Y 轴）旋转 180°，再抵消 pingpong_paddle_v7.json
		//    的 thirdperson display 偏移与固定旋转，使红/黑胶皮内外朝向与第一人称一致且拍柄中段稳稳落在拳心
		matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0F));
		matrices.translate(0.0F, 0.1890625F, 0.0F);
		matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(90.0F * handSign));
		matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-90.0F * handSign));
		matrices.translate(-1.8F / 16.0F * handSign, 0.0F, 2.52F / 16.0F);
	}

	/** 兼容无 handBlend 的旧调用。 */
	public static void applyFirstPerson(MatrixStack matrices, double tilt, double sideTilt,
										Phases phases, PlayerHand hand,
										StrokeType stroke, boolean inTable) {
		applyFirstPerson(matrices, tilt, sideTilt, phases, hand,
				hand == PlayerHand.BACKHAND ? 1.0F : 0.0F, stroke, inTable, false);
	}

	/** 兼容旧签名（默认右手）。 */
	public static void applyFirstPerson(MatrixStack matrices, double tilt, double sideTilt,
										Phases phases, PlayerHand hand, float handBlend,
										StrokeType stroke, boolean inTable) {
		applyFirstPerson(matrices, tilt, sideTilt, phases, hand, handBlend, stroke, inTable, false);
	}

	/**
	 * 第一人称手持球拍变换（已在手部坐标系原点，绕手腕转动，不会甩出屏幕）。
	 * 正手保持开放右侧握姿并向左前挥；反手横置拍头向左（-X）、黑面朝己、红面正对前方（-Z）击球。
	 */
	public static void applyFirstPerson(MatrixStack matrices, double tilt, double sideTilt,
										Phases phases, PlayerHand hand, float handBlend,
										StrokeType stroke, boolean inTable, boolean leftHanded) {
		int handedSign = hand == PlayerHand.FOREHAND ? 1 : -1;
		float bh = MathHelper.clamp(handBlend, 0.0F, 1.0F);
		float handMirror = leftHanded ? -1.0F : 1.0F;

		if (inTable) {
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-IN_TABLE_LEAN_DEGREES));
			matrices.translate(0.0F, -0.02F, -IN_TABLE_LEAN_REACH);
		}

		float w = phases.windup;
		float f = phases.forward;
		float fo = phases.follow;
		boolean hasMotion = w > 1.0e-4F || f > 1.0e-4F || fo > 1.0e-4F || phases.actionHold > 1.0e-4F;

		// 待机基准位姿：正手 (bh=0) 向画面内侧微收并抬高前移，确保整把拍面与完整拍柄稳稳落在 70~90 FOV 视野内不被裁切；反手 (bh=1) 收于胸前中下横置
		matrices.translate(
				MathHelper.lerp(bh, 0.06F * handMirror, -0.22F * handMirror),
				MathHelper.lerp(bh, 0.00F, 0.16F),
				0.00F);
		if (hasMotion && bh > 1.0e-4F) {
			applyBackhandFirstPersonOffset(matrices, w, f, fo, bh, stroke);
		}
		matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(MathHelper.lerp(bh, -10.0F, 104.0F) * handMirror));
		matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(MathHelper.lerp(bh, -6.0F, -12.0F) * handMirror));
		matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(MathHelper.lerp(bh, 0.0F, -78.0F)));

		if (hasMotion) {
			if (stroke == null) {
				applyDrive(matrices, w, f, fo, handedSign);
			} else {
				switch (stroke) {
					case LOOP_FOREHAND:
					case LOOP_BACKHAND:
						applyLoop(matrices, w, f, fo, handedSign);
						break;
					case PUSH_FOREHAND:
					case PUSH_BACKHAND:
						applyPush(matrices, w, f, fo, phases.actionHold, handedSign);
						break;
					case CHOP_FOREHAND:
					case CHOP_BACKHAND:
						applyChop(matrices, w, f, fo, phases.actionHold, handedSign);
						break;
					default:
						applyDrive(matrices, w, f, fo, handedSign);
						break;
				}
			}
		}

		applyPaddleAngle(matrices, tilt, sideTilt, bh);
	}

	/** 兼容旧签名（静态摆拍）。 */
	public static void apply(MatrixStack matrices, double tilt, double sideTilt, float progress, PlayerHand hand,
							 StrokeType stroke, boolean inTable) {
		Phases phases = computePhases(progress > 0.0F, progress, false, 0.0, 0.0F);
		applyFirstPerson(matrices, tilt, sideTilt, phases, hand, stroke, inTable);
	}

	private static void applyBackhandFirstPersonOffset(MatrixStack m, float w, float f, float fo,
													   float bh, StrokeType stroke) {
		float sx;
		float sy;
		float sz;
		if (stroke != null && stroke.isLoop()) {
			sx = -0.10F * w + 0.15F * f + 0.07F * fo;
			sy = -0.13F * w + 0.24F * f + 0.12F * fo;
			sz = 0.07F * w - 0.24F * f - 0.08F * fo;
		} else if (stroke != null && stroke.isChop()) {
			sx = -0.07F * w + 0.13F * f + 0.06F * fo;
			sy = 0.14F * w - 0.24F * f - 0.11F * fo;
			sz = 0.04F * w - 0.20F * f - 0.06F * fo;
		} else if (stroke != null && stroke.isPush()) {
			sx = -0.05F * w + 0.11F * f + 0.05F * fo;
			sy = -0.03F * w - 0.07F * f - 0.03F * fo;
			sz = 0.04F * w - 0.22F * f - 0.07F * fo;
		} else {
			sx = -0.09F * w + 0.17F * f + 0.08F * fo;
			sy = -0.05F * w + 0.08F * f + 0.04F * fo;
			sz = 0.08F * w - 0.24F * f - 0.08F * fo;
		}
		m.translate(sx * bh, sy * bh, sz * bh);
	}

	private static void applyPaddleAngle(MatrixStack matrices, double tilt, double sideTilt, float bh) {
		float yRot = MathHelper.lerp(bh,
				(float) (-sideTilt * SIDE_YAW_DEGREES),
				(float) (tilt * (TILT_VISUAL_DEGREES * 0.65F)));
		float zRot = MathHelper.lerp(bh,
				(float) (tilt * (TILT_VISUAL_DEGREES * 0.72F)),
				(float) (sideTilt * 32.0F));
		float xRot = MathHelper.lerp(bh,
				(float) (-sideTilt * (SIDE_ROLL_DEGREES * 0.5F)),
				(float) (sideTilt * 10.0F));
		matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(yRot));
		matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(zRot));
		matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(xRot));
	}

	/** 攻球：正手从右后向左侧横扫；反手在横置拍头向左（+90°左偏）的基础上稳稳前送平击。 */
	private static void applyDrive(MatrixStack m, float windup, float forward, float follow, int sign) {
		if (sign > 0) {
			m.translate(
					0.19F * windup - 0.34F * forward - 0.16F * follow,
					0.02F * windup + 0.06F * forward + 0.06F * follow,
					0.12F * windup - 0.24F * forward - 0.08F * follow);
			m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-38.0F * windup + 54.0F * forward + 26.0F * follow));
			m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(10.0F * windup - 20.0F * forward - 10.0F * follow));
		} else {
			m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-6.0F * windup + 8.0F * forward + 4.0F * follow));
			m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-6.0F * windup + 16.0F * forward + 6.0F * follow));
			m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-8.0F * windup + 10.0F * forward + 4.0F * follow));
		}
	}

	/** 拉弧圈：正手右后低沉再猛拉至左上方；反手腹前下沉再爆发上提收拍，全程保持黑面朝自己绝不翻过红面。 */
	private static void applyLoop(MatrixStack m, float windup, float forward, float follow, int sign) {
		if (sign > 0) {
			m.translate(
					0.20F * windup - 0.32F * forward - 0.16F * follow,
					-0.22F * windup + 0.26F * forward + 0.16F * follow,
					0.10F * windup - 0.22F * forward - 0.06F * follow);
			m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-34.0F * windup + 52.0F * forward + 24.0F * follow));
			m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(20.0F * windup - 48.0F * forward - 24.0F * follow));
		} else {
			m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(10.0F * windup - 4.0F * forward - 2.0F * follow));
			m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(8.0F * windup + 26.0F * forward + 12.0F * follow));
			m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-14.0F * windup + 14.0F * forward + 6.0F * follow));
		}
	}

	/** 搓球：正手旋转黑胶皮向左前平推；反手保持拍头向左前、打开上仰角前送。 */
	private static void applyPush(MatrixStack m, float windup, float forward, float follow,
								  float actionHold, int sign) {
		if (sign > 0) {
			m.translate(
					0.08F * windup - 0.14F * forward - 0.06F * follow,
					-0.06F * windup - 0.07F * forward - 0.03F * follow,
					0.05F * windup - 0.20F * forward - 0.07F * follow);
			m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-16.0F * windup + 26.0F * forward));
			m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(14.0F * windup + 12.0F * forward));
			m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-58.0F * actionHold));
		} else {
			m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(6.0F * windup - 8.0F * forward));
			m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-12.0F * windup - 38.0F * actionHold - 8.0F * forward));
			m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(4.0F * windup - 10.0F * forward));
		}
	}

	/** 削球：正手适度打开黑胶皮向下深切；反手保持拍头向左前、打开击球面向上前迎球深切（不再反转指向镜头）。 */
	private static void applyChop(MatrixStack m, float windup, float forward, float follow,
								  float chopHold, int sign) {
		if (sign > 0) {
			m.translate(
					0.16F * windup - 0.24F * forward - 0.10F * follow,
					0.20F * windup - 0.32F * forward - 0.16F * follow,
					0.02F * windup - 0.18F * forward - 0.05F * follow);
			m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-20.0F * windup + 30.0F * forward + 14.0F * follow));
			m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-18.0F * windup + 48.0F * forward + 22.0F * follow));
			m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-38.0F * chopHold));
		} else {
			m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(4.0F * windup - 6.0F * forward - 2.0F * follow));
			m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-16.0F * windup - 34.0F * chopHold - 10.0F * forward));
			m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(2.0F * windup - 14.0F * forward - 6.0F * follow));
		}
	}

	private static float smoothstep(float t) {
		float x = MathHelper.clamp(t, 0.0F, 1.0F);
		return x * x * (3.0F - 2.0F * x);
	}

	private static float easeOutCubic(float t) {
		float x = 1.0F - MathHelper.clamp(t, 0.0F, 1.0F);
		return 1.0F - x * x * x;
	}

	private static float easeInOutCubic(float t) {
		float x = MathHelper.clamp(t, 0.0F, 1.0F);
		return x < 0.5F ? 4.0F * x * x * x : 1.0F - (float) Math.pow(-2.0 * x + 2.0, 3) * 0.5F;
	}

	private static float easeOutExpo(float t) {
		float x = MathHelper.clamp(t, 0.0F, 1.0F);
		return x >= 1.0F ? 1.0F : 1.0F - (float) Math.pow(2.0, -9.0 * x);
	}

	/** 羽毛球专属三段式非线性动画权重（完全独立于乒乓球）。 */
	public static final class BadmintonPhases {
		public final float windup;
		public final float strike;
		public final float followHold;
		public final float tremor;
		public final boolean charging;
		public final boolean swinging;

		public BadmintonPhases(float windup, float strike, float followHold,
							   float tremor, boolean charging, boolean swinging) {
			this.windup = windup;
			this.strike = strike;
			this.followHold = followHold;
			this.tremor = tremor;
			this.charging = charging;
			this.swinging = swinging;
		}
	}

	/** 第三人称与手持物共享的羽毛球实时动作解算结果（统一本地与联机远端视角）。 */
	public static final class ResolvedBadmintonPose {
		public final BallSportsClientState.BadmintonMotionType motion;
		public final BadmintonPhases phases;
		public final boolean airborne;

		public ResolvedBadmintonPose(BallSportsClientState.BadmintonMotionType motion,
									   BadmintonPhases phases, boolean airborne) {
			this.motion = motion;
			this.phases = phases;
			this.airborne = airborne;
		}
	}

	public static ResolvedBadmintonPose resolveBadmintonPose(LivingEntity entity, boolean isSelf, float tickDelta) {
		if (entity == null) {
			return new ResolvedBadmintonPose(
					BallSportsClientState.BadmintonMotionType.NONE,
					computeBadmintonPhases(false, 0.0F, false, 0.0F, 0.0F,
							BallSportsClientState.BadmintonMotionType.NONE),
					false);
		}
		boolean airborne = !entity.isOnGround();
		BallSportsClientState.BadmintonMotionType motion;
		boolean swinging;
		float progress;
		boolean charging;
		float chargeRatio;
		float startWindup;

		if (isSelf) {
			boolean serveCharging = BallSportsClientState.isBadmintonServePressed();
			charging = serveCharging || BallSportsClientState.isBadmintonPressed();
			swinging = BallSportsClientState.isBadmintonSwinging();
			chargeRatio = serveCharging
					? BallSportsClientState.badmintonServeVisualChargeRatio()
					: (charging ? BallSportsClientState.badmintonVisualChargeRatio() : 0.0F);
			progress = BallSportsClientState.badmintonSwingProgress();
			startWindup = BallSportsClientState.badmintonSwingStartWindup();
			boolean serveReady = !charging && !swinging
					&& entity.getMainHandStack().getItem() instanceof com.whale.ballsports.sport.badminton.item.BadmintonRacketItem
					&& entity.getOffHandStack().isOf(ModItems.SHUTTLECOCK)
					&& entity.getWorld() != null
					&& !com.whale.ballsports.sport.badminton.item.ShuttlecockItem.hasLiveRallyShuttleNear(
					entity.getWorld(), entity.getPos());
			if (serveCharging) {
				motion = BallSportsClientState.badmintonServeStyle() == BallSportsClientState.BadmintonServeStyle.BACKHAND
						? BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
						: BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND;
			} else if (charging) {
				motion = BallSportsClientState.isBadmintonPressRight()
						? BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP
						: (airborne
						? BallSportsClientState.BadmintonMotionType.JUMP_SMASH
						: BallSportsClientState.BadmintonMotionType.HIGH_CLEAR_DRIVE);
			} else if (swinging) {
				motion = BallSportsClientState.badmintonMotionType();
				airborne = airborne || BallSportsClientState.isBadmintonSwingAirborne();
			} else if (serveReady) {
				charging = true;
				motion = BallSportsClientState.badmintonServeStyle() == BallSportsClientState.BadmintonServeStyle.BACKHAND
						? BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
						: BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND;
				chargeRatio = motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
						? 0.42F : 0.26F;
			} else {
				motion = BallSportsClientState.BadmintonMotionType.NONE;
			}
		} else {
			PaddlePoseCache.Pose pose = PaddlePoseCache.get(entity.getUuid());
			StrokeType stroke = pose.stroke != null ? pose.stroke : StrokeType.DRIVE_FOREHAND;
			swinging = pose.swingTicks > 0;
			progress = PaddlePoseCache.swingProgressOf(pose, tickDelta);
			startWindup = pose.swingStartWindup;
			charging = false;
			chargeRatio = 0.0F;
			if (swinging) {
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
			} else if (pose.badmintonHoldState == 2) {
				charging = true;
				motion = pose.badmintonServeBackhand
						? BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
						: BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND;
				chargeRatio = Math.max(0.42F, pose.badmintonHoldCharge);
			} else if (pose.badmintonHoldState == 1 && entity.getOffHandStack().isOf(ModItems.SHUTTLECOCK)) {
				charging = true;
				motion = pose.badmintonServeBackhand
						? BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
						: BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND;
				chargeRatio = pose.badmintonServeBackhand ? 0.42F : 0.26F;
			} else if (pose.badmintonHoldState == 4) {
				charging = true;
				motion = BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP;
				chargeRatio = pose.badmintonHoldCharge;
			} else if (pose.badmintonHoldState == 3) {
				charging = true;
				motion = airborne
						? BallSportsClientState.BadmintonMotionType.JUMP_SMASH
						: BallSportsClientState.BadmintonMotionType.HIGH_CLEAR_DRIVE;
				chargeRatio = pose.badmintonHoldCharge;
			} else {
				motion = BallSportsClientState.BadmintonMotionType.NONE;
			}
		}

		BadmintonPhases phases = computeBadmintonPhases(
				swinging, progress, charging, chargeRatio, startWindup, motion);
		return new ResolvedBadmintonPose(motion, phases, airborne);
	}

	/**
	 * 羽毛球三段式非线性曲线（兼容旧签名，默认按高远/扣杀）。
	 */
	public static BadmintonPhases computeBadmintonPhases(boolean swinging, float progress,
														 boolean charging, float chargeRatio,
														 float startWindup) {
		return computeBadmintonPhases(swinging, progress, charging, chargeRatio, startWindup,
				BallSportsClientState.BadmintonMotionType.HIGH_CLEAR_DRIVE);
	}

	/**
	 * 羽毛球三段式非线性曲线（按动作类型独立分化）：
	 * - {@code UNDERHAND_SCOOP} 不蓄力短按时强制走足：前 30% 快速深探下潜至 w=1.0 -> 30%~65% 由最深低位爆发上兜 -> 后 35% 随挥回正；
	 * - {@code BADMINTON_SERVE}：0~44% 从容沉拍放球 -> 44%~72% 低手钟摆柔和上送 -> 72%~100% 平滑回正；
	 * - {@code HIGH_CLEAR_DRIVE / JUMP_SMASH}：快速架拍后倒 -> 极快爆发鞭打 -> 随挥回正。
	 */
	public static BadmintonPhases computeBadmintonPhases(boolean swinging, float progress,
														 boolean charging, float chargeRatio,
														 float startWindup,
														 BallSportsClientState.BadmintonMotionType motion) {
		if (!swinging) {
			if (!charging) {
				return new BadmintonPhases(0.0F, 0.0F, 0.0F, 0.0F, false, false);
			}
			float c = MathHelper.clamp(chargeRatio, 0.0F, 1.0F);
			float w = easeOutCubic(c);
			float tremor = c > 0.88F
					? (float) Math.sin(System.nanoTime() * 4.5e-8) * ((c - 0.88F) / 0.12F)
					: 0.0F;
			return new BadmintonPhases(w, 0.0F, 0.0F, tremor, true, false);
		}

		float p = MathHelper.clamp(progress, 0.0F, 1.0F);
		float s0 = MathHelper.clamp(startWindup, 0.0F, 1.0F);

		if (motion == BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP) {
			float windup;
			float strike;
			float followHold;
			if (s0 >= 0.30F) {
				// 长按蓄力已沉到低位：松手直接从最深低位爆发由下往上兜捞，不重复下探
				windup = s0 * (1.0F - easeOutCubic(p / 0.28F));
				float up = p <= 0.02F ? 0.0F : easeOutExpo((p - 0.02F) / 0.30F);
				float rec = p <= 0.44F ? 1.0F : (1.0F - easeInOutCubic((p - 0.44F) / 0.56F));
				strike = up * rec;
				followHold = p >= 0.30F && p <= 0.48F ? 1.0F
						: (p > 0.48F ? (1.0F - smoothstep((p - 0.48F) / 0.36F)) : smoothstep(p / 0.30F));
			} else {
				// 不蓄力短按右键：第1段 0~30% 快速深探下潜至完整低位 w=1.0 -> 第2段 30%~65% 爆发上兜 -> 第3段 65%~100% 随挥回正
				if (p < 0.30F) {
					windup = MathHelper.lerp(easeOutCubic(p / 0.26F), s0, 1.0F);
				} else {
					windup = 1.0F - easeOutCubic((p - 0.30F) / 0.24F);
				}
				float snapIn = p <= 0.29F ? 0.0F : easeOutExpo((p - 0.29F) / 0.27F);
				float recoverOut = p <= 0.65F ? 1.0F : (1.0F - easeInOutCubic((p - 0.65F) / 0.35F));
				strike = snapIn * recoverOut;
				followHold = p >= 0.50F && p <= 0.68F ? 1.0F
						: (p > 0.68F ? (1.0F - smoothstep((p - 0.68F) / 0.32F)) : smoothstep((p - 0.28F) / 0.22F));
			}
			return new BadmintonPhases(windup, strike, followHold, 0.0F, false, true);
		}

		if (motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
				|| motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND) {
			float windup;
			float strike;
			float followHold;
			if (s0 >= 0.25F) {
				// 长按蓄力发球：从蓄力姿态直接平顺送出（反手弹击更快，正手大弧线挥拍更舒展）
				windup = s0 * (1.0F - easeOutCubic(p / 0.28F));
				float snapDur = motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND ? 0.24F : 0.34F;
				float up = p <= 0.02F ? 0.0F : easeOutExpo((p - 0.02F) / snapDur);
				float rec = p <= 0.44F ? 1.0F : (1.0F - easeInOutCubic((p - 0.44F) / 0.56F));
				strike = up * rec;
				followHold = p >= 0.34F && p <= 0.52F ? 1.0F
						: (p > 0.52F ? (1.0F - smoothstep((p - 0.52F) / 0.36F)) : smoothstep(p / 0.34F));
			} else {
				// 短按发球：前 38% 放球与引拍到位 -> 38%~72% 释放弹出/正手高挑 -> 后段平滑回正
				windup = p < 0.38F
						? MathHelper.lerp(easeOutCubic(p / 0.34F), s0, 1.0F)
						: 1.0F - easeOutCubic((p - 0.38F) / 0.24F);
				float snapDur = motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND ? 0.22F : 0.30F;
				float pushIn = p <= 0.36F ? 0.0F : easeOutExpo((p - 0.36F) / snapDur);
				float pushOut = p <= 0.68F ? 1.0F : (1.0F - easeInOutCubic((p - 0.68F) / 0.32F));
				strike = pushIn * pushOut;
				followHold = p >= 0.58F && p <= 0.74F ? 1.0F
						: (p > 0.74F ? (1.0F - smoothstep((p - 0.74F) / 0.26F)) : smoothstep((p - 0.36F) / 0.22F));
			}
			return new BadmintonPhases(windup, strike, followHold, 0.0F, false, true);
		}

		float windup;
		if (s0 >= 0.30F) {
			windup = s0 * (1.0F - easeOutCubic(p / 0.22F));
		} else {
			if (p < 0.08F) {
				windup = MathHelper.lerp(easeOutCubic(p / 0.08F), s0, 0.90F);
			} else {
				windup = 0.90F * (1.0F - easeOutCubic((p - 0.08F) / 0.16F));
			}
		}

		float snapIn = p <= 0.06F ? 0.0F : easeOutExpo((p - 0.06F) / 0.20F);
		float recoverOut = p <= 0.34F ? 1.0F : (1.0F - easeInOutCubic((p - 0.34F) / 0.66F));
		float strike = snapIn * recoverOut;
		float followHold = p >= 0.22F && p <= 0.42F
				? 1.0F
				: (p > 0.42F ? (1.0F - smoothstep((p - 0.42F) / 0.38F)) : smoothstep(p / 0.22F));
		return new BadmintonPhases(windup, strike, followHold, 0.0F, false, true);
	}

	/**
	 * 羽毛球拍第一人称完整重构动画（围绕拍柄底端握持锚点旋转，绝不被后续矩阵抵消）：
	 * 1) 待机架拍；2) 左键高位架拍（绝不往下引拍）；3) 左键高位鞭打 / 空中跳杀；
	 * 4) 右键低位沉拍开面；5) 右键由下往上 100°+ 弧线兜捞翻转。
	 */
	public static void applyBadmintonFirstPerson(MatrixStack matrices, BadmintonPhases phases,
												 BallSportsClientState.BadmintonMotionType motion,
												 boolean airborne, boolean leftHanded) {
		float hs = leftHanded ? -1.0F : 1.0F;
		float w = phases != null ? phases.windup : 0.0F;
		float s = phases != null ? phases.strike : 0.0F;
		float trem = phases != null ? phases.tremor : 0.0F;

		// 1. 待机基础姿态（彻底消除多余 Y/Z 偏转：拍面 ±Z 正朝前方对准准星与对手，稳居右下侧不遮视野）
		float dx = 0.04F * hs;
		float dy = -0.06F;
		float dz = -0.10F;

		float rotX = -10.0F;
		float rotY = 0.0F;
		float rotZ = 0.0F;

		if (w > 1.0e-4F || s > 1.0e-4F) {
			if (motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND) {
				// 反手发球（第一人称）：球拍横向架在胸腹正前方（拍头指向左前、拍面微后仰约 16° 对网），
				// 蓄力沿纵轴小幅向胸口微收，松手瞬间果断朝正前方（微偏外侧）短促平推弹出
				dx += -0.16F * w * hs + 0.14F * s * hs;
				dy += 0.04F * w + 0.02F * s;
				dz += 0.06F * w - 0.34F * s;
				rotX += 26.0F * w + 4.0F * s + 1.2F * trem;
				rotY += -14.0F * w * hs + 8.0F * s * hs;
				rotZ += 78.0F * w * hs + 58.0F * s * hs;
			} else if (motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND) {
				// 正手发球（第一人称）：蓄力大幅向右后下方沉拍引拍，松手瞬间由右后下方沿宽大舒展弧线高高扫至左前上方
				dx += 0.14F * w * hs - 0.14F * s * hs;
				dy += -0.26F * w + 0.34F * s;
				dz += 0.12F * w - 0.30F * s;
				rotX += -114.0F * w + 24.0F * s + 2.0F * trem;
				rotY += -12.0F * w * hs + 14.0F * s * hs;
				rotZ += -18.0F * w * hs + 12.0F * s * hs;
			} else if (motion == BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP) {
				// 右键低手兜捞：快速深探沉至低位（dy=-0.28, rotX=-118°），再由最深低位爆发由下往上兜捞扫至 rotX=+2°（总扫幅 120°）
				dx += -0.02F * s * hs;
				dy += -0.22F * w + 0.30F * s;
				dz += -0.06F * w - 0.22F * s;
				rotX += -108.0F * w + 12.0F * s + 2.0F * trem;
			} else if (motion == BallSportsClientState.BadmintonMotionType.JUMP_SMASH || (airborne && motion != BallSportsClientState.BadmintonMotionType.NONE)) {
				// 空中跳杀：高位架拍（向上抬起并略微后仰蓄势） -> 沿正前方爆发向前下方暴劈约 128°
				dy += 0.28F * w - 0.30F * s;
				dz += 0.08F * w - 0.32F * s;
				rotX += 46.0F * w - 82.0F * s + 3.0F * trem;
			} else {
				// 左键高远 / 平抽：向上架拍略后仰 -> 沿正前方爆发向前下甩腕鞭打约 105°
				dy += 0.20F * w - 0.14F * s;
				dz += 0.06F * w - 0.28F * s;
				rotX += 36.0F * w - 70.0F * s + 2.5F * trem;
			}
		}

		matrices.translate(dx, dy, dz);
		// 围绕拍柄底端握持锚点 (0, -0.02, 0) 做纯净俯仰旋转，彻底取消斜角歪扭
		matrices.translate(0.0F, -0.02F, 0.0F);
		matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(rotY));
		matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(rotX));
		matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rotZ));
		matrices.translate(0.0F, 0.02F, 0.0F);
	}

	/**
	 * 羽毛球拍第三人称姿态变换（拍面正朝前方、沿纵向正手平面挥摆，取消侧斜偏转）。
	 */
	public static void applyBadmintonThirdPerson(MatrixStack matrices, BadmintonPhases phases,
												 BallSportsClientState.BadmintonMotionType motion,
												 BallSportsModelPose.PoseState pose, boolean leftHanded) {
		float handSign = leftHanded ? -1.0F : 1.0F;
		boolean isMainHeldArm = pose != null && (leftHanded == pose.paddleLeftHand);
		float elbowBendDeg = pose != null && pose.active
				? (isMainHeldArm ? pose.curElbowBend : pose.curOffElbowBend)
				: 0.0F;
		float elbowAxisDeg = pose != null && pose.active && isMainHeldArm
				? pose.curElbowAxis
				: 0.0F;
		boolean followElbow = pose != null && pose.active && pose.bendsActive && shouldFollowElbowBend();
		if (followElbow && elbowBendDeg > 0.5F) {
			matrices.translate(-handSign / 16.0F, -0.125F, 0.625F);
			matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-180.0F));
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0F));

			matrices.translate(0.0F, 0.25F, 0.0F);
			float axisRad = -BallSportsModelPose.toRadians(elbowAxisDeg);
			Vector3f rotAxis = new Vector3f(MathHelper.cos(axisRad), 0.0F, MathHelper.sin(axisRad));
			matrices.multiply(new Quaternionf().rotateAxis(-BallSportsModelPose.toRadians(elbowBendDeg), rotAxis));
			matrices.translate(0.0F, -0.25F, 0.0F);

			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-90.0F));
			matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0F));
			matrices.translate(handSign / 16.0F, 0.125F, -0.625F);
		}

		float w = phases != null ? phases.windup : 0.0F;
		float s = phases != null ? phases.strike : 0.0F;
		if (w <= 1.0e-4F && s <= 1.0e-4F) {
			return;
		}

		if (motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND) {
			// 第三人称反手发球：拍杆向身前内侧横架胸前、拍面朝网微后仰，松手瞬间干脆向前偏外平推
			float invYaw = followElbow ? -54.0F : -62.0F;
			matrices.translate(-0.03F * w * handSign + 0.03F * s * handSign, 0.02F * w, -0.10F * s);
			matrices.translate(0.0F, -0.06F, 0.0F);
			matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((invYaw * w - 24.0F * s) * handSign));
			matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((-14.0F * w + 6.0F * s) * handSign));
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-16.0F * w - 10.0F * s));
			matrices.translate(0.0F, 0.06F, 0.0F);
			return;
		}
		// 围绕第三人称握柄底端锚点旋转（保持拍面正朝前方，发球按反手/正手分化挥摆角度）
		matrices.translate(0.0F, -0.06F, 0.0F);
		if (motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND) {
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-56.0F * w + 42.0F * s));
		} else if (motion == BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP) {
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-78.0F * w + 48.0F * s));
		} else if (motion == BallSportsClientState.BadmintonMotionType.JUMP_SMASH) {
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(40.0F * w - 92.0F * s));
		} else {
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(30.0F * w - 72.0F * s));
		}
		matrices.translate(0.0F, 0.06F, 0.0F);
	}

	/**
	 * 第 2 层：非玩家实体（车万女仆等，含任意自定义皮肤）第三人称手持球拍甩腕与胜利高举变换。
	 */
	public static void applyMaidThirdPersonRacket(MatrixStack matrices, int entityId, boolean isBadminton,
												   float handSwingProgress, boolean leftHanded) {
		float handSign = leftHanded ? -1.0F : 1.0F;
		EntityAnimCache.BonePose cached = EntityAnimCache.sample(entityId);
		if (cached != null && cached.celebrateActive) {
			return;
		}
		if (cached != null && cached.swingActive) {
			float s = cached.swingEnvelope;
			StrokeType stroke = cached.stroke != null ? cached.stroke : StrokeType.DRIVE_FOREHAND;
			boolean backhand = cached.hand == PlayerHand.BACKHAND || stroke.isBackhand();
			if (isBadminton) {
				float bw = cached.badmintonWindup;
				float bs = cached.badmintonStrike;
				if (stroke == StrokeType.BADMINTON_SERVE_BACKHAND) {
					matrices.translate(-0.03F * bw * handSign + 0.03F * bs * handSign, 0.02F * bw, -0.10F * bs);
					matrices.translate(0.0F, -0.06F, 0.0F);
					matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((-58.0F * bw - 24.0F * bs) * handSign));
					matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((-14.0F * bw + 6.0F * bs) * handSign));
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-16.0F * bw - 10.0F * bs));
					matrices.translate(0.0F, 0.06F, 0.0F);
					return;
				}
				matrices.translate(0.0F, -0.06F, 0.0F);
				if (stroke == StrokeType.BADMINTON_SERVE_FOREHAND) {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-58.0F * bw + 44.0F * bs));
				} else if (stroke == StrokeType.PUSH_FOREHAND || stroke == StrokeType.BADMINTON_WINDUP_SCOOP) {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-78.0F * bw + 50.0F * bs));
				} else if (stroke == StrokeType.CHOP_FOREHAND || stroke == StrokeType.BADMINTON_WINDUP_SMASH) {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(42.0F * bw - 96.0F * bs));
				} else {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(32.0F * bw - 74.0F * bs));
				}
				matrices.translate(0.0F, 0.06F, 0.0F);
			} else {
				// 乒乓球第 2 层手腕增强：严格分离引拍（pw）与前冲随挥（pf/pfo），确保正反手与压拍方向一致
				float pw = cached.pingpongWindup;
				float fwd = MathHelper.clamp(cached.pingpongStrike + 0.65F * cached.pingpongFollow, 0.0F, 1.25F);
				float sideSign = (backhand ? -1.0F : 1.0F) * handSign;
				if (stroke == StrokeType.PINGPONG_WINDUP_FOREHAND || stroke == StrokeType.PINGPONG_WINDUP_BACKHAND) {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(22.0F * pw));
					matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-30.0F * pw * sideSign));
				} else if (stroke.isChop()) {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(30.0F * pw - 62.0F * fwd));
					matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-26.0F * pw * sideSign + 32.0F * fwd * sideSign));
				} else if (stroke.isLoop()) {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(24.0F * pw - 46.0F * fwd));
					matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-34.0F * pw * sideSign + 42.0F * fwd * sideSign));
				} else {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(16.0F * pw - 34.0F * fwd));
					matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-28.0F * pw * sideSign + 34.0F * fwd * sideSign));
				}
			}
			return;
		}
		float p = MathHelper.clamp(handSwingProgress, 0.0F, 1.0F);
		if (p > 1.0e-4F) {
			float snap = MathHelper.sin(p * (float) Math.PI);
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees((isBadminton ? -36.0F : -28.0F) * snap));
			matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(20.0F * snap * handSign));
		}
	}
}
