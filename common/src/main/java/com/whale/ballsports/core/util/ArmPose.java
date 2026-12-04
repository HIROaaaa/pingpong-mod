package com.whale.ballsports.core.util;

import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * 手臂姿态的**纯数学**：由「正反手 + 击球类型 + 相位进度」算出球拍相对眼睛的位置与朝向。
 *
 * <h2>为什么要单独抽出来（用户第 4 条反馈）</h2>
 * 用户原话：「击球点也要相应更改，点位要跟着动画里球拍的位置更改，不要固定在一个地方」。
 * 之前击球点是 {@link TableGeometry#paddlePoint} 里一组**固定偏移**（前 0.55、侧向 ±0.38、上 0.45），
 * 而动画已经把手臂摆到别处了 —— 于是"看到的拍子"和"判定用的拍子"是两回事，
 * 玩家会觉得"明明够到了却没打到"。
 *
 * 现在把姿态算成**同一个函数**：客户端用它摆动画、服务端用它定判定点，
 * 两边只传参数（手型 + 击球类型 + 力度），不传位置 —— 服务端权威保住了，也不会不同步。
 *
 * <h2>模型几何（Yarn 1.20.1 实测）</h2>
 * 手臂只能**绕肩旋转**，手恒在过肩的竖直面内；臂长 11 模型像素 = 0.6875 格，
 * 右肩相对躯干中心 x = −5 像素。球拍再往手外延伸约 0.25 格（真实球拍全长 25cm）。
 * 横向位置只能靠**躯干转体**给 —— 这正是真人打球要转腰的原因。
 */
public final class ArmPose {

	/** 臂长（格）：11 模型像素 / 16 */
	public static final double ARM_LENGTH = 11.0 / 16.0;
	/** 球拍从手心再延伸出去的长度（格）：真实球拍全长约 25cm，扣掉握在手里的部分 */
	public static final double PADDLE_LENGTH = 0.25;
	/** 右肩相对躯干中心的横向偏移（格）：5 像素 / 16 */
	private static final double SHOULDER_OFFSET = 5.0 / 16.0;

	private ArmPose() {
	}

	/**
	 * 一个相位的姿态角度（度）。pitch 以 0 = 手臂自然下垂为原点：
	 * <b>正值 = 手往身后抬，负值 = 手往身前伸</b>。
	 */
	public static final class Angles {
		public final double pitch;
		public final double yaw;
		public final double roll;
		public final double bodyYaw;
		public final double bodyPitch;
		/** 相位进度（用于插值，调用方保留） */
		public final double progress;

		public Angles(double pitch, double yaw, double roll, double bodyYaw, double bodyPitch, double progress) {
			this.pitch = pitch;
			this.yaw = yaw;
			this.roll = roll;
			this.bodyYaw = bodyYaw;
			this.bodyPitch = bodyPitch;
			this.progress = progress;
		}
	}

	/**
	 * 按「击球类型 + 手型 + 相位」给出角度。
	 *
	 * @param stroke   击球类型（决定动作形态：攻球平扫 / 弧圈下沉再上拉 / 搓球低推 / 削球高劈）
	 * @param forehand 是否正手
	 * @param windup   引拍进度 0~1（蓄力时 = 蓄力比例）
	 * @param forward  前挥进度 0~1
	 * @param follow   随挥进度 0~1
	 */
	public static Angles anglesFor(StrokeType stroke, boolean forehand,
								   double windup, double forward, double follow) {
		double handed = forehand ? 1.0 : -1.0;

		// 基准：持拍待机 —— 正手手臂前伸约 30°；反手大臂内转 48°，配合 0° 轴向屈肘把小臂稳稳收到身体前方
		double pitch = -30.0;
		double yaw = forehand ? 0.0 : -48.0;
		double roll = 10.0 * handed;
		double bodyYaw = 0.0;
		double bodyPitch = 0.0;

		// 引拍：往右后上方拉开（bodyYaw > 0 为正手向右转腰蓄力，armRoll > 0 为向外张臂）
		double windupPitch = 90.0;
		double windupRoll = 20.0;
		double windupBodyYaw = 26.0;
		double windupBodyPitch = -6.0;
		double windupArmYaw = 22.0;
		double forwardArmYaw = -28.0;

		// 前挥：向身前左上方挥出
		double forwardPitch = -55.0;
		double forwardBodyYaw = -34.0;
		double forwardBodyPitch = 10.0;

		// 随挥
		double followPitch = -12.0;

		// ---- 击球类型的形态差异（用户第 2、3 条反馈都落在这里）----
		if (stroke != null) {
			switch (stroke) {
				case LOOP_FOREHAND:
				case LOOP_BACKHAND:
					if (forehand) {
						// 正手拉弧圈：引拍时身体微前倾、手臂向右下后方沉到腰膝旁；前挥从下往上朝左前方鞭打拉起
						windupPitch = 58.0;       // 总 pitch +28°：低位沉手在腰臀侧下方
						windupBodyPitch = 10.0;   // 含胸压低重心，再往上蹬转拉球
						windupBodyYaw = 30.0;
						windupArmYaw = 26.0;
						windupRoll = 22.0;
						forwardPitch = -85.0;     // 总 pitch -115°：拉到额前上方
						forwardBodyPitch = -4.0;
						forwardBodyYaw = -36.0;
						forwardArmYaw = -34.0;
						followPitch = -32.0;
					} else {
						// 反手拉弧圈：蓄力越多手臂越朝膝前下方深压，前挥自下而上猛抽至胸脸正前方
						windupPitch = 34.0;       // 总 pitch 从 -30° 往下压至 +4°（随蓄力显著下沉）
						windupBodyPitch = 10.0;   // 俯身压低重心
						windupRoll = 0.0;
						windupBodyYaw = 0.0;
						forwardPitch = -112.0;    // 总 pitch -142°：由低位爆发上拉
						forwardBodyPitch = -4.0;
						forwardBodyYaw = -12.0;   // outBodyYaw = +12°
						windupArmYaw = 6.0;       // -48 + 6*(-1) = -54°
						forwardArmYaw = -18.0;    // -48 + (-18)*(-1) = -30°
						followPitch = -30.0;
					}
					break;
				case PUSH_FOREHAND:
				case PUSH_BACKHAND:
					if (forehand) {
						// 正手搓球：手臂放低到台面上一点，往前下方推
						windupPitch = 18.0;
						windupRoll = -6.0;
						windupBodyYaw = -8.0;
						windupBodyPitch = 6.0;
						forwardPitch = -34.0;
						forwardBodyYaw = 12.0;
						forwardBodyPitch = 8.0;
					} else {
						// 反手搓球：小臂稳收身体前方平推
						windupPitch = 18.0;
						windupRoll = 0.0;
						windupBodyYaw = -4.0;
						windupBodyPitch = 6.0;
						windupArmYaw = 0.0;       // -48°
						forwardPitch = -34.0;
						forwardBodyYaw = 6.0;
						forwardBodyPitch = 8.0;
						forwardArmYaw = -8.0;     // -40°
					}
					break;
				case CHOP_FOREHAND:
				case CHOP_BACKHAND:
					if (forehand) {
						// 正手削球：像拿斧头往下砸 —— 先在右肩上方举起手臂，再从上往下重劈到身前低位
						windupPitch = -134.0;
						windupBodyPitch = -6.0;
						windupRoll = 16.0;
						windupBodyYaw = 20.0;
						windupArmYaw = 14.0;
						forwardPitch = -28.0;
						forwardBodyPitch = 14.0;
						forwardBodyYaw = -18.0;
						forwardArmYaw = -16.0;
						followPitch = 14.0;
					} else {
						// 反手削球：在身前高位举拍，由上往下猛砸到身前更低位
						windupPitch = -134.0;
						windupBodyPitch = -4.0;
						windupRoll = 0.0;
						windupBodyYaw = 6.0;
						windupArmYaw = -6.0;      // -48 + (-6)*(-1) = -42°
						forwardPitch = -28.0;
						forwardBodyPitch = 14.0;
						forwardBodyYaw = -8.0;    // outBodyYaw = +8°
						forwardArmYaw = -10.0;    // -48 + (-10)*(-1) = -38°
						followPitch = 14.0;
					}
					break;
				case DRIVE_BACKHAND:
					// 反手攻球：大臂内收于身前平抽，避免套用正手外甩参数
					windupPitch = 20.0;
					windupRoll = 0.0;
					windupBodyYaw = 8.0;
					windupArmYaw = 8.0;           // -48 + 8*(-1) = -56°
					forwardPitch = -46.0;
					forwardBodyYaw = -12.0;
					forwardArmYaw = -30.0;        // -48 + (-30)*(-1) = -18°
					break;
				default:
					// 攻球：水平平扫
					windupPitch = 84.0;
					forwardPitch = -50.0;
					break;
			}
		}

		double w = MathHelper.clamp(windup, 0.0, 1.0);
		double f = MathHelper.clamp(forward, 0.0, 1.0);
		double fo = MathHelper.clamp(follow, 0.0, 1.0);

		double outPitch = pitch + windupPitch * w + forwardPitch * f + followPitch * fo;
		double outYaw = yaw + (windupArmYaw * w + forwardArmYaw * f) * handed;
		double outRoll = roll + windupRoll * w * handed;
		double outBodyYaw = (windupBodyYaw * w + forwardBodyYaw * f) * handed;
		double outBodyPitch = windupBodyPitch * w + forwardBodyPitch * f;

		return new Angles(outPitch, outYaw, outRoll, outBodyYaw, outBodyPitch, w + f + fo);
	}

	/**
	 * 球拍中心相对**眼睛**的位置（格）。判定与动画共用这一个函数。
	 *
	 * @param angles 姿态角度
	 * @param forehand 是否正手（决定肩在哪一侧）
	 */
	public static Vec3d paddleOffset(Angles angles, boolean forehand) {
		double handed = forehand ? 1.0 : -1.0;

		// 手相对躯干中心：手臂绕肩旋转后，再叠上躯干转体
		double pitch = Math.toRadians(angles.pitch);
		// 竖直/前后分量（模型坐标：y 向下为正）
		double handY = ARM_LENGTH * Math.cos(pitch);
		double handZ = ARM_LENGTH * Math.sin(pitch);
		double handX = -SHOULDER_OFFSET * handed;

		/*
		 * 【2026-09-22 第六次修正：横向位移的真正杠杆是 **手臂自己的 yaw**】
		 * 前面几版我都在调 bodyYaw（躯干转体），但实测算过：躯干转 60° 只能让球拍横移约 0.2 格，
		 * 而且叠加在"肩只偏离躯干中心 1 像素"上，实际到手只有 0.01 格 —— 视觉上等于没动。
		 *
		 * 对照实测（tools/_arm_lateral_sweep.mjs）：
		 *   armYaw −60°→+60°：球拍 x 从 +0.72 移到 −0.40（**满程 1.1 格**）
		 *   bodyYaw 同样范围：x 只在 0.31 ↔ 0.54 之间（约 0.2 格）
		 * 所以"手臂收向胸前"必须靠 armYaw。这里补上这段几何：
		 * 手在过肩平面内旋转后，先绕 Y 转 armYaw（把手甩到身体内侧/外侧），再叠躯干。
		 */
		double armYaw = Math.toRadians(angles.yaw);
		double armRoll = Math.toRadians(angles.roll);
		double rollX = handX * Math.cos(armRoll) - handY * Math.sin(armRoll);
		double rollY = handX * Math.sin(armRoll) + handY * Math.cos(armRoll);
		double yawX = rollX * Math.cos(armYaw) + handZ * Math.sin(armYaw);
		double yawZ = -rollX * Math.sin(armYaw) + handZ * Math.cos(armYaw);

		// 躯干转体：把手臂整体绕竖直轴转
		double bodyYaw = Math.toRadians(angles.bodyYaw);
		double cosB = Math.cos(bodyYaw);
		double sinB = Math.sin(bodyYaw);
		double rotX = yawX * cosB + yawZ * sinB;
		double rotZ = -yawX * sinB + yawZ * cosB;

		// 躯干前倾/后仰
		double bodyPitch = Math.toRadians(angles.bodyPitch);
		double y2 = rollY * Math.cos(bodyPitch) - rotZ * Math.sin(bodyPitch);
		double z2 = rollY * Math.sin(bodyPitch) + rotZ * Math.cos(bodyPitch);

		// 球拍再往手外延伸：沿手臂方向继续出去
		double dirY = Math.sin(pitch + bodyPitch);
		double dirZ = Math.cos(pitch + bodyPitch);
		double paddleOut = PADDLE_LENGTH;

		// 游戏坐标：玩家面朝 -Z（forward），模型 z 后为正 → 游戏 z 取反
		double gameX = rotX;
		double gameZ = -(z2 + dirZ * paddleOut);
		double gameY = -(y2 + dirY * paddleOut);

		return new Vec3d(gameX, gameY, gameZ);
	}

	/** 球拍中心的世界坐标：眼睛位置 + 按视线与球台朝向旋转后的偏移。 */
	public static Vec3d paddleWorld(Vec3d eyePos, Vec3d forward, Vec3d outward, Angles angles, boolean forehand) {
		Vec3d flat = new Vec3d(forward.x, 0.0, forward.z);
		flat = flat.lengthSquared() < 1.0e-8 ? new Vec3d(0.0, 0.0, 1.0) : flat.normalize();
		// 以"朝向球台"为基准方向，而不是玩家视线 —— 与需求 6（击球点由球台与站位决定）一致
		Vec3d toward = outward.lengthSquared() < 1.0e-8 ? flat : outward.multiply(-1.0);
		Vec3d right = new Vec3d(toward.x, 0.0, toward.z).crossProduct(new Vec3d(0.0, 1.0, 0.0)).normalize();

		Vec3d offset = paddleOffset(angles, forehand);
		return eyePos
				.add(toward.multiply(-offset.z))    // 模型 z 为"后"，取反成朝前
				.add(right.multiply(offset.x))
				.add(0.0, offset.y, 0.0);
	}
}
