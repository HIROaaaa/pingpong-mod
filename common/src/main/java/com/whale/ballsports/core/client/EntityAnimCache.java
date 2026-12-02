package com.whale.ballsports.core.client;

import com.whale.ballsports.core.util.PlayerHand;
import com.whale.ballsports.core.util.StrokeType;
import net.minecraft.util.math.MathHelper;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 客户端非玩家实体（车万女仆等）的球类挥拍动作与胜利庆祝动画缓存（零第三方软依赖）。
 *
 * <p>同时服务于双层动作渲染管线：
 * 第 1 层（TLM Bedrock / GeckoLib 骨骼覆盖）与第 2 层（HeldItemRenderer 手持球拍甩腕增强）。</p>
 */
public final class EntityAnimCache {

	public static final byte SPORT_PINGPONG = 0;
	public static final byte SPORT_BADMINTON = 1;

	/** 供第 1 层骨骼驱动使用的平滑关节角（弧度，直接叠加到 TLM Bedrock/GeckoLib 骨骼）。 */
	public static final class BonePose {
		public boolean swingActive;
		public boolean celebrateActive;
		public float swingProgress;
		public float swingEnvelope;
		public float badmintonWindup;
		public float badmintonStrike;
		public byte sportType;
		public PlayerHand hand = PlayerHand.FOREHAND;
		public StrokeType stroke = StrokeType.DRIVE_FOREHAND;
		public float power;

		// 主持拍手（右臂）相对基准骨架姿态的旋转（弧度，rotateZYX 坐标系）
		public float rightArmRotX;
		public float rightArmRotY;
		public float rightArmRotZ;
		public float rightForeArmRotX;

		// 副手（左臂，庆祝或挥拍平衡）
		public float leftArmRotX;
		public float leftArmRotY;
		public float leftArmRotZ;
		public float leftForeArmRotX;

		// 上半身/躯干微幅转体与俯仰
		public float bodyRotX;
		public float bodyRotY;
		public float bodyRotZ;
	}

	private static final class Entry {
		byte sportType = SPORT_PINGPONG;
		PlayerHand hand = PlayerHand.FOREHAND;
		StrokeType stroke = StrokeType.DRIVE_FOREHAND;
		float power = 0.6F;
		long swingStartNanos = 0L;
		long swingDurationNanos = 450_000_000L;
		long celebrateStartNanos = 0L;
		long celebrateUntilNanos = 0L;
	}

	private static final Map<Integer, Entry> ENTRIES = new ConcurrentHashMap<Integer, Entry>();

	private EntityAnimCache() {
	}

	public static void clear() {
		ENTRIES.clear();
	}

	public static void applyPacket(int entityId, byte sportType, byte handId, byte strokeId,
								   float power, int swingDurationTicks, int celebrationTicks) {
		long now = System.nanoTime();
		if (ENTRIES.size() > 512) {
			cleanupExpired(now);
		}
		Entry entry = ENTRIES.computeIfAbsent(entityId, k -> new Entry());
		if (swingDurationTicks > 0) {
			entry.sportType = sportType;
			entry.hand = PlayerHand.byId(handId);
			entry.stroke = StrokeType.byId(strokeId);
			entry.power = MathHelper.clamp(power, 0.1F, 1.0F);
			entry.swingStartNanos = now;
			entry.swingDurationNanos = Math.max(4, swingDurationTicks) * 50_000_000L;
		}
		if (celebrationTicks < 0) {
			entry.celebrateUntilNanos = 0L;
			entry.celebrateStartNanos = 0L;
		} else if (celebrationTicks > 0) {
			entry.celebrateStartNanos = now;
			entry.celebrateUntilNanos = now + celebrationTicks * 50_000_000L;
		}
	}

	private static void cleanupExpired(long now) {
		Iterator<Map.Entry<Integer, Entry>> it = ENTRIES.entrySet().iterator();
		while (it.hasNext()) {
			Entry e = it.next().getValue();
			boolean swingAlive = (now - e.swingStartNanos) < e.swingDurationNanos + 500_000_000L;
			boolean celebAlive = e.celebrateUntilNanos > now;
			if (!swingAlive && !celebAlive) {
				it.remove();
			}
		}
	}

	public static boolean hasActiveAnim(int entityId) {
		Entry e = ENTRIES.get(entityId);
		if (e == null) {
			return false;
		}
		long now = System.nanoTime();
		if (e.celebrateUntilNanos > now) {
			return true;
		}
		return e.swingStartNanos > 0L && (now - e.swingStartNanos) <= e.swingDurationNanos;
	}

	/** 采样指定实体当前帧的平滑骨架角与挥拍状态；无活动动画时返回 null。 */
	public static BonePose sample(int entityId) {
		Entry e = ENTRIES.get(entityId);
		if (e == null) {
			return null;
		}
		long now = System.nanoTime();
		boolean celebrating = e.celebrateUntilNanos > now;
		long elapsedSwing = now - e.swingStartNanos;
		boolean swinging = e.swingStartNanos > 0L && elapsedSwing >= 0L && elapsedSwing <= e.swingDurationNanos;
		if (!celebrating && !swinging) {
			return null;
		}

		BonePose out = new BonePose();
		out.sportType = e.sportType;
		out.hand = e.hand;
		out.stroke = e.stroke;
		out.power = e.power;

		if (celebrating) {
			out.celebrateActive = true;
			double sec = Math.max(0.0, (now - e.celebrateStartNanos) * 1.0e-9);
			float remainSec = (float) Math.max(0.0, (e.celebrateUntilNanos - now) * 1.0e-9);
			float fadeIn = (float) MathHelper.clamp(sec / 0.25, 0.0, 1.0);
			float fadeOut = MathHelper.clamp(remainSec / 0.35F, 0.0F, 1.0F);
			float blend = Math.min(fadeIn, fadeOut);
			float wave = (float) Math.sin(sec * 7.2);
			float bounce = (float) Math.abs(Math.sin(sec * 3.6));

			// 双手高举过头呈外展 V 字，严格外张躲开头饰与狐耳，随跳跃节奏轻快摆动
			out.rightArmRotX = blend * (-2.62F + 0.14F * bounce);
			out.rightArmRotY = blend * 0.10F;
			out.rightArmRotZ = blend * (-0.48F - 0.16F * wave);
			out.rightForeArmRotX = blend * -0.10F;

			out.leftArmRotX = blend * (-2.62F + 0.14F * bounce);
			out.leftArmRotY = blend * -0.10F;
			out.leftArmRotZ = blend * (0.48F - 0.16F * wave);
			out.leftForeArmRotX = blend * -0.10F;

			out.bodyRotX = blend * (-0.06F * bounce);
			out.bodyRotY = blend * (0.14F * wave);
			out.bodyRotZ = blend * (0.05F * wave);
			return out;
		}

		out.swingActive = true;
		float p = MathHelper.clamp((float) elapsedSwing / (float) e.swingDurationNanos, 0.0F, 1.0F);
		out.swingProgress = p;
		float env = MathHelper.sin(p * (float) Math.PI);
		out.swingEnvelope = env;

		// 分割相位：0..0.28 引拍蓄势，0.28..0.68 爆发挥拍，0.68..1.00 随挥回位
		float w;
		float f;
		float fo;
		if (p < 0.28F) {
			w = p / 0.28F;
			f = 0.0F;
			fo = 0.0F;
		} else if (p < 0.68F) {
			float k = (p - 0.28F) / 0.40F;
			w = 1.0F - k;
			f = k;
			fo = 0.0F;
		} else {
			float k = (p - 0.68F) / 0.32F;
			w = 0.0F;
			f = 1.0F - k;
			fo = MathHelper.sin((1.0F - k) * (float) (Math.PI * 0.5));
		}

		float deg2Rad = (float) (Math.PI / 180.0);
		float pwr = 0.65F + 0.35F * e.power;

		if (e.sportType == SPORT_BADMINTON) {
			BallSportsAnimations.BadmintonPhases bp = BallSportsAnimations.computeBadmintonPhases(
					true, p, false, 0.0F, 0.55F);
			float bw = bp.windup;
			float bs = bp.strike;
			out.badmintonWindup = bw;
			out.badmintonStrike = bs;
			if (e.stroke == StrokeType.PUSH_FOREHAND) {
				// 女仆右键低手兜捞：大臂前伸压低后由下往上大幅挥起，副臂张开平衡
				out.rightArmRotX = (-14.0F * bw - 122.0F * bs) * deg2Rad;
				out.rightArmRotY = (-12.0F * bw + 26.0F * bs) * deg2Rad;
				out.rightArmRotZ = (14.0F * bw - 8.0F * bs) * deg2Rad;
				out.rightForeArmRotX = (-18.0F * bw - 56.0F * bs) * deg2Rad;
				out.leftArmRotX = (-26.0F * bw - 18.0F * bs) * deg2Rad;
				out.leftArmRotZ = (-18.0F * bw - 14.0F * bs) * deg2Rad;
				out.bodyRotX = (14.0F * bw - 8.0F * bs) * deg2Rad;
				out.bodyRotY = (-14.0F * bw + 20.0F * bs) * deg2Rad;
			} else if (e.stroke == StrokeType.CHOP_FOREHAND) {
				// 女仆跳杀/重扣：右臂高举过顶向后架拍（不往下缩），随即猛力向前下方暴劈
				out.rightArmRotX = (-168.0F * bw - 34.0F * bs) * deg2Rad;
				out.rightArmRotY = (-24.0F * bw + 38.0F * bs) * deg2Rad;
				out.rightArmRotZ = (-16.0F * bw + 24.0F * bs) * deg2Rad;
				out.rightForeArmRotX = (-76.0F * bw - 18.0F * bs) * deg2Rad;
				out.leftArmRotX = (-56.0F * bw + 18.0F * bs) * deg2Rad;
				out.leftArmRotZ = (-28.0F * bw - 16.0F * bs) * deg2Rad;
				out.bodyRotX = (-12.0F * bw + 22.0F * bs) * deg2Rad;
				out.bodyRotY = (-26.0F * bw + 32.0F * bs) * deg2Rad;
			} else {
				// 女仆高远/平抽：高举架拍再斜前下方高速鞭打甩腕
				out.rightArmRotX = (-148.0F * bw - 56.0F * bs) * pwr * deg2Rad;
				out.rightArmRotY = (-22.0F * bw + 34.0F * bs) * deg2Rad;
				out.rightArmRotZ = (20.0F * bw - 12.0F * bs) * deg2Rad;
				out.rightForeArmRotX = (-64.0F * bw - 32.0F * bs) * deg2Rad;
				out.leftArmRotX = (-38.0F * Math.max(bw, bs)) * deg2Rad;
				out.leftArmRotZ = (-24.0F * Math.max(bw, bs)) * deg2Rad;
				out.bodyRotX = (-8.0F * bw + 14.0F * bs) * deg2Rad;
				out.bodyRotY = (-22.0F * bw + 28.0F * bs) * deg2Rad;
			}
			return out;
		}

		// 乒乓球：区分正反手攻球 / 拉弧圈 / 挑搓 / 必杀爆冲
		boolean backhand = e.hand == PlayerHand.BACKHAND || e.stroke.isBackhand();
		if (e.stroke == StrokeType.CHOP_FOREHAND || e.stroke == StrokeType.CHOP_BACKHAND) {
			// 必杀 / 重劈：高举大臂猛烈下压暴扣
			out.rightArmRotX = (-142.0F * w - 34.0F * f - 16.0F * fo) * deg2Rad;
			out.rightArmRotY = ((backhand ? 24.0F : -26.0F) * w + (backhand ? -34.0F : 36.0F) * f) * deg2Rad;
			out.rightArmRotZ = (backhand ? -14.0F : 24.0F) * env * deg2Rad;
			out.rightForeArmRotX = (-64.0F * w - 42.0F * f) * deg2Rad;
			out.bodyRotY = ((backhand ? 18.0F : -24.0F) * w + (backhand ? -24.0F : 32.0F) * f) * deg2Rad;
			out.bodyRotX = (14.0F * f) * deg2Rad;
		} else if (backhand) {
			// 反手快撕 / 反手横拨：手臂横收胸前向外前摆打
			out.rightArmRotX = (-42.0F * w - 92.0F * f - 36.0F * fo) * pwr * deg2Rad;
			out.rightArmRotY = (36.0F * w - 30.0F * f - 12.0F * fo) * deg2Rad;
			out.rightArmRotZ = (-18.0F * w + 16.0F * f) * deg2Rad;
			out.rightForeArmRotX = (-78.0F * w - 38.0F * f) * deg2Rad;
			out.bodyRotY = (16.0F * w - 20.0F * f) * deg2Rad;
			out.bodyRotX = (8.0F * f) * deg2Rad;
		} else if (e.stroke == StrokeType.LOOP_FOREHAND) {
			// 正手拉弧圈：沉肩下引后斜前上方大幅提拉
			out.rightArmRotX = (-14.0F * w - 122.0F * f - 52.0F * fo) * pwr * deg2Rad;
			out.rightArmRotY = (-32.0F * w + 38.0F * f + 16.0F * fo) * deg2Rad;
			out.rightArmRotZ = (30.0F * w - 8.0F * f) * deg2Rad;
			out.rightForeArmRotX = (-28.0F * w - 82.0F * f) * deg2Rad;
			out.bodyRotY = (-26.0F * w + 32.0F * f) * deg2Rad;
			out.bodyRotX = (10.0F * w - 4.0F * f) * deg2Rad;
		} else {
			// 正手快攻 / 台内短挑：干脆前摆迎击
			out.rightArmRotX = (-34.0F * w - 96.0F * f - 38.0F * fo) * pwr * deg2Rad;
			out.rightArmRotY = (-24.0F * w + 30.0F * f + 12.0F * fo) * deg2Rad;
			out.rightArmRotZ = (22.0F * w) * deg2Rad;
			out.rightForeArmRotX = (-42.0F * w - 62.0F * f) * deg2Rad;
			out.bodyRotY = (-18.0F * w + 22.0F * f) * deg2Rad;
			out.bodyRotX = (6.0F * env) * deg2Rad;
		}
		out.leftArmRotX = (-20.0F * env) * deg2Rad;
		out.leftArmRotZ = (-14.0F * env) * deg2Rad;
		return out;
	}
}
