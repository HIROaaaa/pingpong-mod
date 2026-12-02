package com.whale.ballsports.core.client;

import com.whale.ballsports.core.util.PlayerHand;
import com.whale.ballsports.core.util.StrokeType;
import net.minecraft.client.util.math.MatrixStack;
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
				MathHelper.lerp(bh, -0.04F * handMirror, -0.20F * handMirror),
				MathHelper.lerp(bh, 0.05F, 0.16F),
				MathHelper.lerp(bh, -0.07F, -0.06F));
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

	/**
	 * 羽毛球三段式非线性曲线：
	 * 1) 蓄力/引拍段：easeOutCubic 平滑拉到位，蓄满带轻微发力颤动；
	 * 2) 击球爆发段（约 0%~26%）：easeOutExpo 极快鞭打扫过大幅度；
	 * 3) 随挥与回正段（约 26%~100%）：短暂随挥定格后柔和回正待机。
	 */
	public static BadmintonPhases computeBadmintonPhases(boolean swinging, float progress,
														 boolean charging, float chargeRatio,
														 float startWindup) {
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

		float windup;
		if (s0 >= 0.30F) {
			windup = s0 * (1.0F - easeOutCubic(p / 0.22F));
		} else {
			if (p < 0.08F) {
				windup = MathHelper.lerp(easeOutCubic(p / 0.08F), s0, 0.72F);
			} else {
				windup = 0.72F * (1.0F - easeOutCubic((p - 0.08F) / 0.16F));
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

		// 1. 待机基础姿态（自然架在右前下方，拍框斜前上方完整清晰不遮准星）
		float dx = -0.02F * hs;
		float dy = -0.03F;
		float dz = -0.08F;

		float rotX = -14.0F;
		float rotY = 8.0F * hs;
		float rotZ = 10.0F * hs;

		if (w > 1.0e-4F || s > 1.0e-4F) {
			if (motion == BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP) {
				// 右键低位沉拍蓄势（-56°向下倾斜开面） -> 由下往上爆发兜捞（-56° 迅速翻转到 +48°，总弧线 ~104°）
				dx += (0.03F * w - 0.14F * s) * hs;
				dy += -0.22F * w + 0.28F * s;
				dz += -0.06F * w - 0.24F * s;
				rotX += -56.0F * w + 48.0F * s + 2.0F * trem;
				rotY += (-28.0F * w + 30.0F * s) * hs;
				rotZ += (-26.0F * w + 24.0F * s) * hs;
			} else if (motion == BallSportsClientState.BadmintonMotionType.JUMP_SMASH || (airborne && motion != BallSportsClientState.BadmintonMotionType.NONE)) {
				// 空中跳杀：更高高位架拍后倒 -> 爆发 135°+ 猛烈下劈重砸
				dx += (0.12F * w - 0.28F * s) * hs;
				dy += 0.28F * w - 0.30F * s;
				dz += 0.12F * w - 0.30F * s;
				rotX += 66.0F * w - 72.0F * s + 3.0F * trem;
				rotY += (-26.0F * w + 44.0F * s) * hs;
				rotZ += (-18.0F * w + 32.0F * s) * hs;
			} else {
				// 左键高远 / 平抽：高位举拍后倒 -> 约 110° 甩腕向前下猛抽鞭打
				dx += (0.10F * w - 0.24F * s) * hs;
				dy += 0.20F * w - 0.10F * s;
				dz += 0.10F * w - 0.26F * s;
				rotX += 50.0F * w - 60.0F * s + 2.5F * trem;
				rotY += (-20.0F * w + 38.0F * s) * hs;
				rotZ += (-14.0F * w + 26.0F * s) * hs;
			}
		}

		matrices.translate(dx, dy, dz);
		// 围绕拍柄底端握持锚点 (0, -0.02, 0) 做纯净旋转（保证甩腕绕握柄，绝不脱手绕空气打转）
		matrices.translate(0.0F, -0.02F, 0.0F);
		matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(rotY));
		matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(rotX));
		matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rotZ));
		matrices.translate(0.0F, 0.02F, 0.0F);
	}

	/**
	 * 羽毛球拍第三人称姿态变换（玩家第三人称共用，绕底柄握持点施加清晰兜捞/高远/跳杀甩腕）。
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

		// 围绕第三人称握柄底端锚点旋转
		matrices.translate(0.0F, -0.06F, 0.0F);
		if (motion == BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP) {
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-52.0F * w + 56.0F * s));
			matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((14.0F * w + 24.0F * s) * handSign));
			matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((-12.0F * w + 18.0F * s) * handSign));
		} else if (motion == BallSportsClientState.BadmintonMotionType.JUMP_SMASH) {
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(42.0F * w - 88.0F * s));
			matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(22.0F * s * handSign));
		} else {
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(28.0F * w - 68.0F * s));
			matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(22.0F * s * handSign));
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
			matrices.translate(0.0F, 0.06F, -0.04F);
			matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(22.0F));
			matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-12.0F * handSign));
			return;
		}
		if (cached != null && cached.swingActive) {
			float s = cached.swingEnvelope;
			StrokeType stroke = cached.stroke != null ? cached.stroke : StrokeType.DRIVE_FOREHAND;
			boolean backhand = cached.hand == PlayerHand.BACKHAND || stroke.isBackhand();
			if (isBadminton) {
				float bw = cached.badmintonWindup;
				float bs = cached.badmintonStrike;
				matrices.translate(0.0F, -0.06F, 0.0F);
				if (stroke == StrokeType.PUSH_FOREHAND) {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-50.0F * bw + 56.0F * bs));
					matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((12.0F * bw + 24.0F * bs) * handSign));
				} else if (stroke == StrokeType.CHOP_FOREHAND) {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(38.0F * bw - 86.0F * bs));
					matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(24.0F * bs * handSign));
				} else {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(26.0F * bw - 66.0F * bs));
					matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(24.0F * bs * handSign));
				}
				matrices.translate(0.0F, 0.06F, 0.0F);
			} else {
				float sideSign = (backhand ? -1.0F : 1.0F) * handSign;
				if (stroke.isChop()) {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-54.0F * s));
					matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(28.0F * s * sideSign));
				} else {
					matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-32.0F * s));
					matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(32.0F * s * sideSign));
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
