package com.whale.pingpong.mixin;

import com.whale.pingpong.client.PaddlePoseCache;
import com.whale.pingpong.client.PingPongAnimations;
import com.whale.pingpong.client.PingPongClient;
import com.whale.pingpong.client.PingPongClientState;
import com.whale.pingpong.client.PingPongModelPose;
import com.whale.pingpong.item.ModItems;
import com.whale.pingpong.util.PlayerHand;
import com.whale.pingpong.util.StrokeType;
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
 * 让第一人称挥拍与拍面角度完全由 {@link PingPongAnimations} 控制。
 */
@Mixin(HeldItemRenderer.class)
public class HeldItemRendererMixin {

	@Unique
	private boolean pingpong$isPaddleInFirstPerson;

	@Unique
	private float pingpong$firstPersonTickDelta;

	@Unique
	private boolean pingpong$pushedInRenderItem;

	@Inject(method = "renderFirstPersonItem", at = @At("HEAD"))
	private void pingpong$trackFirstPerson(AbstractClientPlayerEntity player, float tickDelta,
											 float pitch, Hand hand, float swingProgress, ItemStack item,
											 float equipProgress, MatrixStack matrices,
											 VertexConsumerProvider vertexConsumers, int light,
											 CallbackInfo ci) {
		this.pingpong$isPaddleInFirstPerson = item.isOf(ModItems.PINGPONG_PADDLE);
		this.pingpong$firstPersonTickDelta = tickDelta;
	}

	@Inject(method = "renderFirstPersonItem", at = @At("RETURN"))
	private void pingpong$clearFirstPerson(AbstractClientPlayerEntity player, float tickDelta,
											 float pitch, Hand hand, float swingProgress, ItemStack item,
											 float equipProgress, MatrixStack matrices,
											 VertexConsumerProvider vertexConsumers, int light,
											 CallbackInfo ci) {
		this.pingpong$isPaddleInFirstPerson = false;
	}

	/** 持拍时屏蔽原版的剑砍式 swingOffset，避免它和乒乓球挥拍动作打架。 */
	@Redirect(
			method = "renderFirstPersonItem",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/item/HeldItemRenderer;applySwingOffset(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/util/Arm;F)V")
	)
	private void pingpong$suppressVanillaSwing(HeldItemRenderer instance, MatrixStack matrices,
											   Arm arm, float swingProgress) {
		if (this.pingpong$isPaddleInFirstPerson) {
			return;
		}
		((HeldItemRendererInvoker) instance).pingpong$invokeApplySwingOffset(matrices, arm, swingProgress);
	}

	@Inject(method = "renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;"
			+ "Lnet/minecraft/client/render/model/json/ModelTransformationMode;Z"
			+ "Lnet/minecraft/client/util/math/MatrixStack;"
			+ "Lnet/minecraft/client/render/VertexConsumerProvider;I)V", at = @At("HEAD"))
	private void pingpong$beforeRenderItem(LivingEntity entity, ItemStack item,
										   ModelTransformationMode mode,
										   boolean leftHanded, MatrixStack matrices,
										   VertexConsumerProvider vertexConsumers, int light,
										   CallbackInfo ci) {
		if (!item.isOf(ModItems.PINGPONG_PADDLE)) {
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
		this.pingpong$pushedInRenderItem = true;

		MinecraftClient mc = MinecraftClient.getInstance();
		float tickDelta = firstPerson ? this.pingpong$firstPersonTickDelta : mc.getRenderTickCounter().getTickDelta(false);
		ClientPlayerEntity self = mc.player;
		boolean isSelf = entity == self;

		double tilt;
		double sideTilt;
		PlayerHand hand;
		StrokeType stroke;
		PingPongAnimations.Phases phases;

		if (isSelf) {
			tilt = PingPongClientState.tilt();
			sideTilt = PingPongClientState.sideTilt();
			hand = PingPongClientState.hand();
			StrokeType preview = PingPongClient.previewStroke(mc);
			stroke = preview != null ? preview : PingPongClientState.lastStroke();
			phases = PingPongAnimations.computePhases(
					PingPongClientState.isSwinging(),
					PingPongClientState.swingProgress(tickDelta),
					PingPongClientState.isCharging(),
					PingPongClientState.chargeRatio(tickDelta),
					PingPongClientState.swingStartWindup());
		} else {
			PaddlePoseCache.Pose pose = PaddlePoseCache.get(entity.getUuid());
			tilt = pose.tilt;
			sideTilt = pose.sideTilt;
			hand = pose.hand;
			stroke = pose.stroke;
			phases = PingPongAnimations.computePhases(
					pose.swingTicks > 0,
					PaddlePoseCache.swingProgressOf(pose, tickDelta),
					false, 0.0, pose.swingStartWindup);
		}

		if (firstPerson) {
			boolean inTable = entity instanceof AbstractClientPlayerEntity
					&& pingpong$isInTable((AbstractClientPlayerEntity) entity);
			float handBlend = isSelf
					? PingPongClientState.handBlend(tickDelta)
					: (hand == PlayerHand.BACKHAND ? 1.0F : 0.0F);
			PingPongAnimations.applyFirstPerson(matrices, tilt, sideTilt, phases, hand, handBlend, stroke, inTable);
		} else {
			float progress = isSelf
					? (PingPongClientState.isSwinging() ? PingPongClientState.swingProgress(tickDelta) : 0.0F)
					: PaddlePoseCache.swingProgressOf(PaddlePoseCache.get(entity.getUuid()), tickDelta);
			PingPongModelPose.PoseState pose = entity instanceof AbstractClientPlayerEntity
					? PingPongModelPose.lookup(entity.getUuid())
					: null;
			PingPongAnimations.applyThirdPersonWrist(
					matrices, tilt, sideTilt, progress, hand, stroke, phases, pose, leftHanded);
		}
	}

	@Inject(method = "renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;"
			+ "Lnet/minecraft/client/render/model/json/ModelTransformationMode;Z"
			+ "Lnet/minecraft/client/util/math/MatrixStack;"
			+ "Lnet/minecraft/client/render/VertexConsumerProvider;I)V", at = @At("RETURN"))
	private void pingpong$afterRenderItem(LivingEntity entity, ItemStack item,
										  ModelTransformationMode mode,
										  boolean leftHanded, MatrixStack matrices,
										  VertexConsumerProvider vertexConsumers, int light,
										  CallbackInfo ci) {
		if (this.pingpong$pushedInRenderItem) {
			matrices.pop();
			this.pingpong$pushedInRenderItem = false;
		}
	}

	@Unique
	private static boolean pingpong$isInTable(AbstractClientPlayerEntity player) {
		double eyeY = player.getEyePos().y;
		return eyeY > 1.25 && eyeY < 1.62;
	}
}
