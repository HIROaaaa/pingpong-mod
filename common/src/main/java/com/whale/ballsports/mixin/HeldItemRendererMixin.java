package com.whale.ballsports.mixin;

import com.whale.ballsports.core.client.PaddlePoseCache;
import com.whale.ballsports.core.client.BallSportsAnimations;
import com.whale.ballsports.core.client.BallSportsClient;
import com.whale.ballsports.core.client.BallSportsClientState;
import com.whale.ballsports.core.client.BallSportsModelPose;
import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.core.util.PlayerHand;
import com.whale.ballsports.core.util.StrokeType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 球拍姿态/挥拍动画的渲染注入。
 *
 * <p>第一人称与第三人称都在 {@code HeldItemRenderer.renderItem} 处注入（已处于手部坐标系原点，
 * 不再在摄像机原点旋转而把拍子甩出屏幕）；同时在 {@code renderFirstPersonItem} 中抑制原版挥臂下砍动作，
 * 让第一人称挥拍与拍面角度完全由 {@link BallSportsAnimations} 控制。
 */
@Mixin(HeldItemRenderer.class)
public class HeldItemRendererMixin {

	@Unique
	private boolean ballsports$isPaddleInFirstPerson;

	@Unique
	private float ballsports$firstPersonTickDelta;

	@Unique
	private boolean ballsports$pushedInRenderItem;

	@Inject(method = "renderFirstPersonItem", at = @At("HEAD"))
	private void ballsports$trackFirstPerson(AbstractClientPlayerEntity player, float tickDelta,
											 float pitch, Hand hand, float swingProgress, ItemStack item,
											 float equipProgress, MatrixStack matrices,
											 VertexConsumerProvider vertexConsumers, int light,
											 CallbackInfo ci) {
		this.ballsports$isPaddleInFirstPerson = item.isOf(ModItems.PINGPONG_PADDLE)
				|| item.getItem() instanceof com.whale.ballsports.sport.badminton.item.BadmintonRacketItem;
		this.ballsports$firstPersonTickDelta = tickDelta;
	}

	@Inject(method = "renderFirstPersonItem", at = @At("RETURN"))
	private void ballsports$clearFirstPerson(AbstractClientPlayerEntity player, float tickDelta,
											 float pitch, Hand hand, float swingProgress, ItemStack item,
											 float equipProgress, MatrixStack matrices,
											 VertexConsumerProvider vertexConsumers, int light,
											 CallbackInfo ci) {
		this.ballsports$isPaddleInFirstPerson = false;
	}

	/** 持拍时屏蔽原版的剑砍式 swingOffset，避免它和乒乓球挥拍动作打架。 */
	@Redirect(
			method = "renderFirstPersonItem",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/item/HeldItemRenderer;applySwingOffset(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/util/Arm;F)V")
	)
	private void ballsports$suppressVanillaSwing(HeldItemRenderer instance, MatrixStack matrices,
											   Arm arm, float swingProgress) {
		if (this.ballsports$isPaddleInFirstPerson) {
			return;
		}
		((HeldItemRendererInvoker) instance).ballsports$invokeApplySwingOffset(matrices, arm, swingProgress);
	}

	@Inject(method = "renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;"
			+ "Lnet/minecraft/client/render/model/json/ModelTransformationMode;Z"
			+ "Lnet/minecraft/client/util/math/MatrixStack;"
			+ "Lnet/minecraft/client/render/VertexConsumerProvider;I)V", at = @At("HEAD"), cancellable = true)
	private void ballsports$beforeRenderItem(LivingEntity entity, ItemStack item,
										   ModelTransformationMode mode,
										   boolean leftHanded, MatrixStack matrices,
										   VertexConsumerProvider vertexConsumers, int light,
										   CallbackInfo ci) {
		boolean isPingPong = item.isOf(ModItems.PINGPONG_PADDLE)
				|| item.isOf(ModItems.MAID_PINGPONG_PADDLE)
				|| item.isOf(ModItems.GIANT_MAID_PINGPONG_PADDLE);
		boolean isBadminton = item.getItem() instanceof com.whale.ballsports.sport.badminton.item.BadmintonRacketItem
				|| item.getItem() instanceof com.whale.ballsports.sport.badminton.item.MaidBadmintonRacketItem;
		MinecraftClient mc = MinecraftClient.getInstance();
		AbstractClientPlayerEntity localPlayer = mc.player;
		boolean servePressedOffhand = localPlayer == entity && BallSportsClientState.isBadmintonServePressed();
		boolean serveSwingingOffhand = localPlayer == entity && BallSportsClientState.isBadmintonSwinging()
				&& (BallSportsClientState.badmintonMotionType() == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
				|| BallSportsClientState.badmintonMotionType() == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND);
		boolean serveReadyStance = localPlayer == entity && !servePressedOffhand && !serveSwingingOffhand
				&& entity.getMainHandStack().getItem() instanceof com.whale.ballsports.sport.badminton.item.BadmintonRacketItem
				&& mc.world != null
				&& !com.whale.ballsports.sport.badminton.item.ShuttlecockItem.hasLiveRallyShuttleNear(mc.world, entity.getPos());
		boolean isOffhandShuttle = item.isOf(ModItems.SHUTTLECOCK)
				&& (mode == ModelTransformationMode.FIRST_PERSON_LEFT_HAND || mode == ModelTransformationMode.FIRST_PERSON_RIGHT_HAND)
				&& (servePressedOffhand || serveSwingingOffhand || serveReadyStance);
		if (!isPingPong && !isBadminton && !isOffhandShuttle) {
			return;
		}
		if (isOffhandShuttle) {
			matrices.push();
			this.ballsports$pushedInRenderItem = true;
			BallSportsClientState.BadmintonMotionType sm = serveSwingingOffhand
					? BallSportsClientState.badmintonMotionType()
					: (BallSportsClientState.badmintonServeStyle() == BallSportsClientState.BadmintonServeStyle.BACKHAND
					? BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
					: BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND);
			BallSportsAnimations.BadmintonPhases bp = BallSportsAnimations.computeBadmintonPhases(
					serveSwingingOffhand, BallSportsClientState.badmintonSwingProgress(),
					servePressedOffhand,
					servePressedOffhand ? BallSportsClientState.badmintonServeVisualChargeRatio() : 0.0F,
					serveSwingingOffhand ? BallSportsClientState.badmintonSwingStartWindup() : 0.0F,
					sm);
			float sign = leftHanded ? 1.0F : -1.0F;
			if (sm == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND) {
				// 反手发球副手：在胸前横向拍面正前方轻捏羽毛球羽尖，蓄力稳住，松手瞬间微微前松下让
				float readyW = serveReadyStance ? 0.62F : Math.max(0.62F * (1.0F - bp.strike), bp.windup);
				matrices.translate(0.26F * sign * readyW, -0.01F * readyW - 0.08F * bp.strike,
						-0.25F * Math.max(readyW, 0.22F * bp.strike));
			} else {
				// 正手发球副手：伸向持拍手一侧（屏幕偏右）水平持球，松手瞬间向右下明显放球下落
				float readyW = serveReadyStance ? 0.50F : Math.max(0.50F * (1.0F - bp.strike), bp.windup);
				matrices.translate(0.44F * sign * readyW + 0.08F * sign * bp.strike,
						-0.06F * readyW - 0.20F * bp.strike,
						-0.24F * Math.max(readyW, 0.30F * bp.strike));
			}
			return;
		}
		// 胜利庆祝期间纯客户端跳过女仆手持羽毛球拍渲染（同时覆盖 Bedrock 与 GeckoLib 手持渲染层，不改动服务端物品栏）
		if (entity != null && !(entity instanceof AbstractClientPlayerEntity) && isBadminton
				&& com.whale.ballsports.core.client.EntityAnimCache.isCelebrating(entity.getId())) {
			ci.cancel();
			return;
		}

		boolean firstPerson = mode == ModelTransformationMode.FIRST_PERSON_LEFT_HAND
				|| mode == ModelTransformationMode.FIRST_PERSON_RIGHT_HAND;
		boolean thirdPerson = mode == ModelTransformationMode.THIRD_PERSON_LEFT_HAND
				|| mode == ModelTransformationMode.THIRD_PERSON_RIGHT_HAND;
		if (!firstPerson && !thirdPerson) {
			return;
		}

		matrices.push();
		this.ballsports$pushedInRenderItem = true;

		float tickDelta = firstPerson ? this.ballsports$firstPersonTickDelta : mc.getTickDelta();
		ClientPlayerEntity self = mc.player;
		boolean isSelf = entity == self;

		if (thirdPerson && !(entity instanceof AbstractClientPlayerEntity)) {
			BallSportsAnimations.applyMaidThirdPersonRacket(
					matrices, entity.getId(), isBadminton, entity.getHandSwingProgress(tickDelta), leftHanded);
			return;
		}

		if (isBadminton) {
			BallSportsClientState.BadmintonMotionType motion;
			BallSportsAnimations.BadmintonPhases bPhases;
			float progress;
			boolean airborne = !entity.isOnGround();
			if (isSelf) {
				boolean serveCharging = BallSportsClientState.isBadmintonServePressed();
				boolean charging = serveCharging || BallSportsClientState.isBadmintonPressed();
				boolean swinging = BallSportsClientState.isBadmintonSwinging();
				float chargeRatio = serveCharging
						? BallSportsClientState.badmintonServeVisualChargeRatio()
						: (charging ? BallSportsClientState.badmintonVisualChargeRatio() : 0.0F);
				progress = BallSportsClientState.badmintonSwingProgress();
				if (serveCharging) {
					motion = BallSportsClientState.badmintonServeStyle() == BallSportsClientState.BadmintonServeStyle.BACKHAND
							? BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
							: BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND;
				} else if (charging) {
					motion = BallSportsClientState.isBadmintonPressRight()
							? BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP
							: (!entity.isOnGround()
							? BallSportsClientState.BadmintonMotionType.JUMP_SMASH
							: BallSportsClientState.BadmintonMotionType.HIGH_CLEAR_DRIVE);
				} else if (swinging) {
					motion = BallSportsClientState.badmintonMotionType();
					airborne = airborne || BallSportsClientState.isBadmintonSwingAirborne();
				} else if (serveReadyStance) {
					// 持拍 + 副手持球待机时直接微显当前选定发球准备姿（反手胸前横架 / 正手右侧沉降）
					charging = true;
					motion = BallSportsClientState.badmintonServeStyle() == BallSportsClientState.BadmintonServeStyle.BACKHAND
							? BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
							: BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_FOREHAND;
					chargeRatio = motion == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE_BACKHAND
							? 0.42F : 0.26F;
				} else {
					motion = BallSportsClientState.BadmintonMotionType.NONE;
				}
				bPhases = BallSportsAnimations.computeBadmintonPhases(
						swinging, progress, charging, chargeRatio,
						BallSportsClientState.badmintonSwingStartWindup(), motion);
			} else {
				PaddlePoseCache.Pose pose = PaddlePoseCache.get(entity.getUuid());
				StrokeType stroke = pose.stroke != null ? pose.stroke : StrokeType.DRIVE_FOREHAND;
				boolean swinging = pose.swingTicks > 0;
				progress = PaddlePoseCache.swingProgressOf(pose, tickDelta);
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
						swinging, progress, false, 0.0F, pose.swingStartWindup, motion);
			}
			if (firstPerson) {
				BallSportsAnimations.applyBadmintonFirstPerson(matrices, bPhases, motion, airborne, leftHanded);
			} else {
				BallSportsModelPose.PoseState pose = entity instanceof AbstractClientPlayerEntity
						? BallSportsModelPose.lookup(entity.getUuid())
						: null;
				BallSportsAnimations.applyBadmintonThirdPerson(matrices, bPhases, motion, pose, leftHanded);
			}
			return;
		}

		double tilt;
		double sideTilt;
		PlayerHand hand;
		StrokeType stroke;
		BallSportsAnimations.Phases phases;

		if (isSelf) {
			tilt = BallSportsClientState.tilt();
			sideTilt = BallSportsClientState.sideTilt();
			hand = BallSportsClientState.hand();
			StrokeType preview = BallSportsClient.previewStroke(mc);
			stroke = preview != null ? preview : BallSportsClientState.lastStroke();
			phases = BallSportsAnimations.computePhases(
					BallSportsClientState.isSwinging(),
					BallSportsClientState.swingProgress(tickDelta),
					BallSportsClientState.isCharging(),
					BallSportsClientState.chargeRatio(tickDelta),
					BallSportsClientState.swingStartWindup());
		} else {
			PaddlePoseCache.Pose pose = PaddlePoseCache.get(entity.getUuid());
			tilt = pose.tilt;
			sideTilt = pose.sideTilt;
			hand = pose.hand;
			stroke = pose.stroke;
			phases = BallSportsAnimations.computePhases(
					pose.swingTicks > 0,
					PaddlePoseCache.swingProgressOf(pose, tickDelta),
					false, 0.0, pose.swingStartWindup);
		}

		if (firstPerson) {
			boolean inTable = entity instanceof AbstractClientPlayerEntity
					&& ballsports$isInTable((AbstractClientPlayerEntity) entity);
			float handBlend = isSelf
					? BallSportsClientState.handBlend(tickDelta)
					: (hand == PlayerHand.BACKHAND ? 1.0F : 0.0F);
			BallSportsAnimations.applyFirstPerson(matrices, tilt, sideTilt, phases, hand, handBlend, stroke, inTable, leftHanded);
		} else {
			float progress = isSelf
					? (BallSportsClientState.isSwinging() ? BallSportsClientState.swingProgress(tickDelta) : 0.0F)
					: PaddlePoseCache.swingProgressOf(PaddlePoseCache.get(entity.getUuid()), tickDelta);
			BallSportsModelPose.PoseState pose = entity instanceof AbstractClientPlayerEntity
					? BallSportsModelPose.lookup(entity.getUuid())
					: null;
			BallSportsAnimations.applyThirdPersonWrist(
					matrices, tilt, sideTilt, progress, hand, stroke, phases, pose, leftHanded);
		}
	}

	@Inject(method = "renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;"
			+ "Lnet/minecraft/client/render/model/json/ModelTransformationMode;Z"
			+ "Lnet/minecraft/client/util/math/MatrixStack;"
			+ "Lnet/minecraft/client/render/VertexConsumerProvider;I)V", at = @At("RETURN"))
	private void ballsports$afterRenderItem(LivingEntity entity, ItemStack item,
										  ModelTransformationMode mode,
										  boolean leftHanded, MatrixStack matrices,
										  VertexConsumerProvider vertexConsumers, int light,
										  CallbackInfo ci) {
		if (this.ballsports$pushedInRenderItem) {
			matrices.pop();
			this.ballsports$pushedInRenderItem = false;
		}
	}

	@Unique
	private static boolean ballsports$isInTable(AbstractClientPlayerEntity player) {
		double eyeY = player.getEyePos().y;
		return eyeY > 1.25 && eyeY < 1.62;
	}
}
