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
		boolean isOffhandShuttle = item.isOf(ModItems.SHUTTLECOCK)
				&& (mode == ModelTransformationMode.FIRST_PERSON_LEFT_HAND || mode == ModelTransformationMode.FIRST_PERSON_RIGHT_HAND)
				&& entity == MinecraftClient.getInstance().player
				&& BallSportsClientState.isBadmintonSwinging()
				&& BallSportsClientState.badmintonMotionType() == BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE;
		if (!isPingPong && !isBadminton && !isOffhandShuttle) {
			return;
		}
		if (isOffhandShuttle) {
			matrices.push();
			this.ballsports$pushedInRenderItem = true;
			BallSportsAnimations.BadmintonPhases bp = BallSportsAnimations.computeBadmintonPhases(
					true, BallSportsClientState.badmintonSwingProgress(), false, 0.0F, 0.0F,
					BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE);
			float sign = leftHanded ? 1.0F : -1.0F;
			matrices.translate(0.18F * sign * bp.windup, -0.14F * bp.windup + 0.06F * bp.strike,
					-0.16F * Math.max(bp.windup, 0.35F * bp.strike));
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

		MinecraftClient mc = MinecraftClient.getInstance();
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
				boolean charging = BallSportsClientState.isBadmintonPressed();
				boolean swinging = BallSportsClientState.isBadmintonSwinging();
				float chargeRatio = charging ? BallSportsClientState.badmintonVisualChargeRatio() : 0.0F;
				progress = BallSportsClientState.badmintonSwingProgress();
				if (charging) {
					motion = BallSportsClientState.isBadmintonPressRight()
							? BallSportsClientState.BadmintonMotionType.UNDERHAND_SCOOP
							: (!entity.isOnGround()
							? BallSportsClientState.BadmintonMotionType.JUMP_SMASH
							: BallSportsClientState.BadmintonMotionType.HIGH_CLEAR_DRIVE);
				} else if (swinging) {
					motion = BallSportsClientState.badmintonMotionType();
					airborne = airborne || BallSportsClientState.isBadmintonSwingAirborne();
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
				if (stroke == StrokeType.BADMINTON_SERVE) {
					motion = BallSportsClientState.BadmintonMotionType.BADMINTON_SERVE;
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
