package com.whale.ballsports.compat.maid.mixin;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.AnimatableEntity;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.event.predicate.AnimationEvent;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.molang.context.AnimationContext;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.GeoReplacedEntityRenderer;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.whale.ballsports.compat.maid.MaidBoneAnimHelper;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 注入 TLM GeckoLib 渲染管线在 setCustomAnimations 之后、实际绘制骨骼与手持物之前，
 * 驱动酒狐/雪狐等高精 GeckoLib 模型的大小臂与上半身挥拍、胜利举手动作。
 */
@Mixin(GeoReplacedEntityRenderer.class)
public abstract class GeckoMaidRendererMixin {

	@Inject(
			method = "render(Lnet/minecraft/entity/LivingEntity;Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/AnimatableEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
			at = @At(
					value = "INVOKE",
					target = "Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/AnimatableEntity;setCustomAnimations(Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/molang/context/AnimationContext;Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/event/predicate/AnimationEvent;)Z",
					shift = At.Shift.AFTER,
					remap = false
			)
	)
	private void ballsports$applyGeckoMaidAnim(LivingEntity entity, AnimatableEntity<?> animatable,
											   float entityYaw, float partialTicks, MatrixStack stack,
											   VertexConsumerProvider bufferIn, int packedLightIn,
											   CallbackInfo ci) {
		if (animatable == null) {
			return;
		}
		AnimatedGeoModel model = animatable.getCurrentModel();
		if (model != null) {
			MaidBoneAnimHelper.applyToGecko(model, entity);
		}
	}
}
