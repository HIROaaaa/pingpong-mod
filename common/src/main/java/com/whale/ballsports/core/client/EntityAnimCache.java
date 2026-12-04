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
		public boolean windupActive;
		public boolean celebrateActive;
		public float swingProgress;
		public float swingEnvelope;
		public float badmintonWindup;
		public float badmintonStrike;
		public float pingpongWindup;
		public float pingpongStrike;
		public float pingpongFollow;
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
		float swingStartWindup = 0.0F;
		boolean windupActive = false;
		StrokeType windupStroke = StrokeType.BADMINTON_WINDUP_HIGH;
		float windupPower = 0.6F;
		long windupStartNanos = 0L;
		long windupUntilNanos = 0L;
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
			StrokeType parsedStroke = StrokeType.byId(strokeId);
			float clampedPower = MathHelper.clamp(power, 0.1F, 1.0F);
			long durNanos = Math.max(4, swingDurationTicks) * 50_000_000L;
			if (parsedStroke.isWindup()) {
				boolean continuingSame = entry.windupActive && entry.windupStroke == parsedStroke && entry.windupUntilNanos >= now;
				entry.sportType = sportType;
				entry.hand = PlayerHand.byId(handId);
				entry.windupStroke = parsedStroke;
				entry.windupPower = clampedPower;
				if (!continuingSame) {
					entry.windupStartNanos = now;
				}
				entry.windupUntilNanos = now + durNanos;
				entry.windupActive = true;
			} else {
				float carriedWindup = 0.0F;
				if (entry.windupActive && now <= entry.windupUntilNanos + 120_000_000L) {
					float ramp = (float) MathHelper.clamp((now - entry.windupStartNanos) / 220_000_000.0, 0.0, 1.0);
					carriedWindup = Math.max(0.45F, smoothstep(ramp));
				}
				entry.windupActive = false;
				entry.sportType = sportType;
				entry.hand = PlayerHand.byId(handId);
				entry.stroke = parsedStroke;
				entry.power = clampedPower;
				entry.swingStartWindup = carriedWindup;
				entry.swingStartNanos = now;
				entry.swingDurationNanos = durNanos;
			}
		}
		if (celebrationTicks < 0) {
			entry.celebrateUntilNanos = 0L;
			entry.celebrateStartNanos = 0L;
		} else if (celebrationTicks > 0) {
			entry.celebrateStartNanos = now;
			entry.celebrateUntilNanos = now + celebrationTicks * 50_000_000L;
			entry.windupActive = false;
		}
	}

	private static float smoothstep(float t) {
		float c = MathHelper.clamp(t, 0.0F, 1.0F);
		return c * c * (3.0F - 2.0F * c);
	}

	private static void cleanupExpired(long now) {
		Iterator<Map.Entry<Integer, Entry>> it = ENTRIES.entrySet().iterator();
		while (it.hasNext()) {
			Entry e = it.next().getValue();
			boolean swingAlive = (now - e.swingStartNanos) < e.swingDurationNanos + 500_000_000L;
			boolean windupAlive = e.windupActive && now < e.windupUntilNanos + 500_000_000L;
			boolean celebAlive = e.celebrateUntilNanos > now;
			if (!swingAlive && !windupAlive && !celebAlive) {
				it.remove();
			}
		}
	}

	public static boolean isCelebrating(int entityId) {
		Entry e = ENTRIES.get(entityId);
		return e != null && e.celebrateUntilNanos > System.nanoTime();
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
		if (e.swingStartNanos > 0L && (now - e.swingStartNanos) <= e.swingDurationNanos) {
			return true;
		}
		return e.windupActive && now <= e.windupUntilNanos;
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
		boolean windingUp = !swinging && e.windupActive && now >= e.windupStartNanos && now <= e.windupUntilNanos;
		if (!celebrating && !swinging && !windingUp) {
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

		float deg2Rad = (float) (Math.PI / 180.0);

		// 击球前提前蓄力引拍阶段：独立渲染高位架拍 / 跳杀过顶蓄力 / 低手兜捞 / 乒乓正反手引拍，并在击球瞬间无缝切入爆发挥拍
		if (windingUp) {
			out.swingActive = true;
			out.windupActive = true;
			out.stroke = e.windupStroke;
			out.power = e.windupPower;
			double secW = Math.max(0.0, (now - e.windupStartNanos) * 1.0e-9);
			float ramp = smoothstep((float) MathHelper.clamp(secW / 0.22, 0.0, 1.0));
			float breath = 0.96F + 0.04F * (float) Math.sin(secW * 8.5);
			float bw = MathHelper.clamp(ramp * breath, 0.0F, 1.0F);
			out.swingEnvelope = bw;
			out.badmintonWindup = bw;
			out.badmintonStrike = 0.0F;
			out.pingpongWindup = bw;
			out.pingpongStrike = 0.0F;
			out.pingpongFollow = 0.0F;

			// 规范 Bedrock 坐标系：-X 前抬/前屈（前臂始终 <=0），+X 后摆；+Y 右转开肩，-Y 左转前甩；RightArm +Z 外展
			if (e.windupStroke == StrokeType.BADMINTON_WINDUP_SMASH) {
				out.rightArmRotX = (-178.0F * bw) * deg2Rad;
				out.rightArmRotY = (14.0F * bw) * deg2Rad;
				out.rightArmRotZ = (16.0F * bw) * deg2Rad;
				out.rightForeArmRotX = (-76.0F * bw) * deg2Rad;
				out.leftArmRotX = (-68.0F * bw) * deg2Rad;
				out.leftArmRotZ = (-26.0F * bw) * deg2Rad;
				out.leftForeArmRotX = (-26.0F * bw) * deg2Rad;
				out.bodyRotX = (-16.0F * bw) * deg2Rad;
				out.bodyRotY = (14.0F * bw) * deg2Rad;
			} else if (e.windupStroke == StrokeType.BADMINTON_WINDUP_SCOOP) {
				out.rightArmRotX = (26.0F * bw) * deg2Rad;
				out.rightArmRotY = (8.0F * bw) * deg2Rad;
				out.rightArmRotZ = (14.0F * bw) * deg2Rad;
				out.rightForeArmRotX = (-14.0F * bw) * deg2Rad;
				out.leftArmRotX = (-30.0F * bw) * deg2Rad;
				out.leftArmRotZ = (-22.0F * bw) * deg2Rad;
				out.leftForeArmRotX = (-18.0F * bw) * deg2Rad;
				out.bodyRotX = (24.0F * bw) * deg2Rad;
				out.bodyRotY = (8.0F * bw) * deg2Rad;
			} else if (e.windupStroke == StrokeType.BADMINTON_WINDUP_HIGH) {
				out.rightArmRotX = (-156.0F * bw) * deg2Rad;
				out.rightArmRotY = (14.0F * bw) * deg2Rad;
				out.rightArmRotZ = (20.0F * bw) * deg2Rad;
				out.rightForeArmRotX = (-84.0F * bw) * deg2Rad;
				out.leftArmRotX = (-68.0F * bw) * deg2Rad;
				out.leftArmRotZ = (-18.0F * bw) * deg2Rad;
				out.leftForeArmRotX = (-16.0F * bw) * deg2Rad;
				out.bodyRotX = (-10.0F * bw) * deg2Rad;
				out.bodyRotY = (18.0F * bw) * deg2Rad;
			} else if (e.windupStroke == StrokeType.PINGPONG_WINDUP_BACKHAND) {
				out.rightArmRotX = (-36.0F * bw) * deg2Rad;
				out.rightArmRotY = (-38.0F * bw) * deg2Rad;
				out.rightArmRotZ = (-22.0F * bw) * deg2Rad;
				out.rightForeArmRotX = (-80.0F * bw) * deg2Rad;
				out.leftArmRotX = (-24.0F * bw) * deg2Rad;
				out.leftArmRotZ = (-16.0F * bw) * deg2Rad;
				out.bodyRotY = (-20.0F * bw) * deg2Rad;
				out.bodyRotX = (8.0F * bw) * deg2Rad;
			} else {
				out.rightArmRotX = (22.0F * bw) * deg2Rad;
				out.rightArmRotY = (36.0F * bw) * deg2Rad;
				out.rightArmRotZ = (32.0F * bw) * deg2Rad;
				out.rightForeArmRotX = (-24.0F * bw) * deg2Rad;
				out.leftArmRotX = (-26.0F * bw) * deg2Rad;
				out.leftArmRotZ = (-18.0F * bw) * deg2Rad;
				out.bodyRotY = (30.0F * bw) * deg2Rad;
				out.bodyRotX = (12.0F * bw) * deg2Rad;
			}
			return out;
		}

		out.swingActive = true;
		float p = MathHelper.clamp((float) elapsedSwing / (float) e.swingDurationNanos, 0.0F, 1.0F);
		out.swingProgress = p;
		float env = MathHelper.sin(p * (float) Math.PI);
		out.swingEnvelope = env;

		// 分割相位：若刚经历提前蓄力引拍，则直接从引拍最深处无缝切入爆发前挥；否则走三段引拍->挥拍->随挥
		float w;
		float f;
		float fo;
		if (e.swingStartWindup > 0.05F) {
			w = e.swingStartWindup * (1.0F - smoothstep(p / 0.34F));
			f = smoothstep(p / 0.36F) * (1.0F - smoothstep((p - 0.45F) / 0.55F));
			fo = smoothstep((p - 0.35F) / 0.35F) * (1.0F - smoothstep((p - 0.72F) / 0.28F));
		} else if (p < 0.28F) {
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

		float pwr = 0.65F + 0.35F * e.power;

		if (e.sportType == SPORT_BADMINTON) {
			BallSportsClientState.BadmintonMotionType bMotion =
					e.stroke == StrokeType.BADMINTON_SERVE_BACKHAND
							? BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
							: (e.stroke == StrokeType.BADMINTON_SERVE_FOREHAND
							? BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND
							: (e.stroke == StrokeType.PUSH_FOREHAND
							? BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP
							: (e.stroke == StrokeType.CHOP_FOREHAND
							? BallSportsClientState.BadmintonMotionType.JUMP_SMASH
							: BallSportsClientState.BadmintonMotionType.HIGH_CLEAR_DRIVE)));
			BallSportsAnimations.BadmintonPhases bp = BallSportsAnimations.computeBadmintonPhases(
					true, p, false, 0.0F, e.swingStartWindup, bMotion);
			float bw = bp.windup;
			float bs = bp.strike;
			out.badmintonWindup = bw;
			out.badmintonStrike = bs;
			if (e.stroke == StrokeType.BADMINTON_SERVE_BACKHAND) {
				// 反手发球（Bedrock & GeckoLib 通用）：左手胸前稳持球托，右臂屈肘横架胸前，击球瞬间平推弹出
				float offHold = MathHelper.clamp(bw * 1.25F + bs * 0.25F, 0.0F, 1.0F);
				out.rightArmRotX = (-40.0F * bw - 62.0F * bs) * deg2Rad;
				out.rightArmRotY = (-30.0F * bw + 16.0F * bs) * deg2Rad;
				out.rightArmRotZ = (-16.0F * bw + 10.0F * bs) * deg2Rad;
				out.rightForeArmRotX = (-58.0F * bw - 18.0F * bs) * deg2Rad;
				out.leftArmRotX = (-72.0F * offHold) * deg2Rad;
				out.leftArmRotY = (28.0F * offHold) * deg2Rad;
				out.leftArmRotZ = (-10.0F * offHold) * deg2Rad;
				out.leftForeArmRotX = (-56.0F * offHold) * deg2Rad;
				out.bodyRotX = (5.0F * bw) * deg2Rad;
				out.bodyRotY = 0.0F;
			} else if (e.stroke == StrokeType.BADMINTON_SERVE_FOREHAND) {
				// 正手发球：左手向中前侧伸展水平放球，右大臂向右后下方后摆，随即转体送肩从下往前左上方挥起
				float offHold = MathHelper.clamp(bw * 1.25F + bs * 0.25F, 0.0F, 1.0F);
				out.rightArmRotX = (44.0F * bw - 112.0F * bs) * deg2Rad;
				out.rightArmRotY = (24.0F * bw - 20.0F * bs) * deg2Rad;
				out.rightArmRotZ = (24.0F * bw - 10.0F * bs) * deg2Rad;
				out.rightForeArmRotX = (-14.0F * bw - 34.0F * bs) * deg2Rad;
				out.leftArmRotX = (-56.0F * offHold + 10.0F * bs) * deg2Rad;
				out.leftArmRotY = (28.0F * offHold) * deg2Rad;
				out.leftArmRotZ = (-12.0F * offHold) * deg2Rad;
				out.leftForeArmRotX = (-30.0F * offHold) * deg2Rad;
				out.bodyRotX = (8.0F * bw - 6.0F * bs) * deg2Rad;
				out.bodyRotY = (22.0F * bw - 20.0F * bs) * deg2Rad;
			} else if (e.stroke == StrokeType.PUSH_FOREHAND) {
				// 羽毛球低手捞球：上身前倾压低，右臂先沉至腰膝低位，再由下往上大弧度兜起，左臂外展平衡
				out.rightArmRotX = (24.0F * bw - 132.0F * bs) * deg2Rad;
				out.rightArmRotY = (8.0F * bw - 10.0F * bs) * deg2Rad;
				out.rightArmRotZ = (14.0F * bw) * deg2Rad;
				out.rightForeArmRotX = (-12.0F * bw - 56.0F * bs) * deg2Rad;
				out.leftArmRotX = (-26.0F * bw - 22.0F * bs) * deg2Rad;
				out.leftArmRotZ = (-24.0F * Math.max(bw, bs)) * deg2Rad;
				out.leftForeArmRotX = (-22.0F * Math.max(bw, bs)) * deg2Rad;
				out.bodyRotX = (22.0F * bw - 10.0F * bs) * deg2Rad;
				out.bodyRotY = (8.0F * bw - 8.0F * bs) * deg2Rad;
			} else if (e.stroke == StrokeType.CHOP_FOREHAND) {
				// 羽毛球空中跳杀：高举过头顶后倒右展蓄势 -> 爆发向前下方下劈（终点留在胸前 -24° 而非甩到身后），躯干前倾压下
				out.rightArmRotX = (-178.0F * bw - 24.0F * bs) * deg2Rad;
				out.rightArmRotY = (14.0F * bw - 16.0F * bs) * deg2Rad;
				out.rightArmRotZ = (16.0F * bw - 6.0F * bs) * deg2Rad;
				out.rightForeArmRotX = (-76.0F * bw - 14.0F * bs) * deg2Rad;
				out.leftArmRotX = (-64.0F * bw + 14.0F * bs) * deg2Rad;
				out.leftArmRotZ = (-28.0F * Math.max(bw, bs)) * deg2Rad;
				out.leftForeArmRotX = (-30.0F * bw) * deg2Rad;
				out.bodyRotX = (-16.0F * bw + 26.0F * bs) * deg2Rad;
				out.bodyRotY = (14.0F * bw - 18.0F * bs) * deg2Rad;
			} else {
				// 羽毛球高远 / 平抽：右臂高举右展后引，干脆向前左下方甩臂鞭打，左臂外展、上身自然转体
				out.rightArmRotX = (-158.0F * bw - 26.0F * bs) * pwr * deg2Rad;
				out.rightArmRotY = (14.0F * bw - 18.0F * bs) * deg2Rad;
				out.rightArmRotZ = (20.0F * bw) * deg2Rad;
				out.rightForeArmRotX = (-86.0F * bw - 16.0F * bs) * deg2Rad;
				out.leftArmRotX = (-42.0F * Math.max(bw, bs)) * deg2Rad;
				out.leftArmRotZ = (-26.0F * Math.max(bw, bs)) * deg2Rad;
				out.leftForeArmRotX = (-24.0F * Math.max(bw, bs)) * deg2Rad;
				out.bodyRotX = (-10.0F * bw + 16.0F * bs) * deg2Rad;
				out.bodyRotY = (18.0F * bw - 18.0F * bs) * deg2Rad;
			}
			return out;
		}

		// 乒乓球：规范 Bedrock 符号契约（+Y 右转引拍，-Y 左挥随挥；反手 -Y 胸前内收蓄力，+Y 向右前外侧爆发快拨）
		out.pingpongWindup = w;
		out.pingpongStrike = f;
		out.pingpongFollow = fo;
		boolean backhand = e.hand == PlayerHand.BACKHAND || e.stroke.isBackhand();
		if (e.stroke == StrokeType.CHOP_FOREHAND || e.stroke == StrokeType.CHOP_BACKHAND) {
			// 重杀 / 削切：高举蓄势后干脆劈向身前（-26°），严禁越过竖直摆至背后
			out.rightArmRotX = (-148.0F * w - 26.0F * f - 10.0F * fo) * deg2Rad;
			out.rightArmRotY = ((backhand ? -28.0F : 32.0F) * w + (backhand ? 36.0F : -40.0F) * f) * deg2Rad;
			out.rightArmRotZ = (backhand ? -18.0F : 26.0F) * env * deg2Rad;
			out.rightForeArmRotX = (-70.0F * w - 28.0F * f) * deg2Rad;
			out.bodyRotY = ((backhand ? -22.0F : 28.0F) * w + (backhand ? 28.0F : -34.0F) * f) * deg2Rad;
			out.bodyRotX = (-8.0F * w + 18.0F * f) * deg2Rad;
		} else if (backhand) {
			// 反手快拨 / 横撕：右肘先横收胸前左腰蓄力（-Y 内收 -Z），随即向前右外侧爆发拨出（+Y 外展）
			out.rightArmRotX = (-36.0F * w - 92.0F * f - 30.0F * fo) * pwr * deg2Rad;
			out.rightArmRotY = (-40.0F * w + 36.0F * f + 14.0F * fo) * deg2Rad;
			out.rightArmRotZ = (-24.0F * w + 20.0F * f) * deg2Rad;
			out.rightForeArmRotX = (-82.0F * w - 26.0F * f) * deg2Rad;
			out.bodyRotY = (-20.0F * w + 24.0F * f) * deg2Rad;
			out.bodyRotX = (6.0F * w + 10.0F * f) * deg2Rad;
		} else if (e.stroke == StrokeType.LOOP_FOREHAND) {
			// 正手侧身大弧圈：右转沉肩向右后下方大幅拉手（+Y/+X/+Z），随后左转蹬跨自右后下方拉向左前上方眉梢（-Y/-X）
			out.rightArmRotX = (24.0F * w - 122.0F * f - 48.0F * fo) * pwr * deg2Rad;
			out.rightArmRotY = (38.0F * w - 44.0F * f - 18.0F * fo) * deg2Rad;
			out.rightArmRotZ = (34.0F * w - 14.0F * f) * deg2Rad;
			out.rightForeArmRotX = (-24.0F * w - 86.0F * f) * deg2Rad;
			out.bodyRotY = (32.0F * w - 36.0F * f) * deg2Rad;
			out.bodyRotX = (14.0F * w - 6.0F * f) * deg2Rad;
		} else {
			// 正手快攻 / 搓球：干脆向右后引拍转体（+Y），随即向左前上方迎前快带（-Y/-X）
			out.rightArmRotX = (10.0F * w - 98.0F * f - 38.0F * fo) * pwr * deg2Rad;
			out.rightArmRotY = (28.0F * w - 34.0F * f - 14.0F * fo) * deg2Rad;
			out.rightArmRotZ = (26.0F * w - 6.0F * f) * deg2Rad;
			out.rightForeArmRotX = (-46.0F * w - 64.0F * f) * deg2Rad;
			out.bodyRotY = (22.0F * w - 26.0F * f) * deg2Rad;
			out.bodyRotX = (8.0F * env) * deg2Rad;
		}
		out.leftArmRotX = (-26.0F * env) * deg2Rad;
		out.leftArmRotZ = (-18.0F * env) * deg2Rad;
		out.leftForeArmRotX = (-24.0F * env) * deg2Rad;
		return out;
	}
}
