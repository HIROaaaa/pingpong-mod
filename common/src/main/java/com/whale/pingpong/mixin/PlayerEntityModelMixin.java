package com.whale.pingpong.mixin;

import com.whale.pingpong.client.PingPongModelPose;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.entity.Entity;
import net.minecraft.util.Arm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 把乒乓球动作写进玩家模型骨骼（MC 1.21.4 PlayerEntityRenderState 版本）。
 */
@Mixin(value = PlayerEntityModel.class, priority = 1500)
public class PlayerEntityModelMixin {

	@Inject(method = "setAngles(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;)V", at = @At("RETURN"))
	private void pingpong$applyPaddlePose(PlayerEntityRenderState state, CallbackInfo ci) {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.world == null) {
			return;
		}
		Entity entity = mc.world.getEntityById(state.id);
		if (!(entity instanceof AbstractClientPlayerEntity player)) {
			return;
		}
		PingPongModelPose.noteMixinHit();

		PingPongModelPose.PoseState st = PingPongModelPose.stateFor(player.getUuid());
		PingPongModelPose.updateAndStep(st, player, mc.getRenderTickCounter().getTickDelta(false));
		PlayerEntityModel model = (PlayerEntityModel) (Object) this;
		if (st.isRest()) {
			if (PingPongModelPose.clearModelBendsIfNeeded(st,
					model.rightArm, model.leftArm, model.body, model.rightLeg, model.leftLeg)) {
				model.rightSleeve.copyTransform(model.rightArm);
				model.leftSleeve.copyTransform(model.leftArm);
				model.jacket.copyTransform(model.body);
				model.rightPants.copyTransform(model.rightLeg);
				model.leftPants.copyTransform(model.leftLeg);
			}
			return;
		}

		boolean leftMain = player.getMainArm() == Arm.LEFT;
		PingPongModelPose.applyToModel(st,
				model.rightArm, model.leftArm, model.body, model.head, model.hat,
				model.rightLeg, model.leftLeg, leftMain);

		model.rightSleeve.copyTransform(model.rightArm);
		model.leftSleeve.copyTransform(model.leftArm);
		model.jacket.copyTransform(model.body);
		model.rightPants.copyTransform(model.rightLeg);
		model.leftPants.copyTransform(model.leftLeg);
	}
}
