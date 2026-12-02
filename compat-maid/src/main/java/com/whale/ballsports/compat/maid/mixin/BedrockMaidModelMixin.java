package com.whale.ballsports.compat.maid.mixin;

import com.github.tartaricacid.touhoulittlemaid.client.model.bedrock.BedrockModel;
import com.whale.ballsports.compat.maid.MaidBoneAnimHelper;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 注入 TLM 默认 BedrockModel#setupAnim 末尾，把女仆挥拍与胜利庆祝写入左右臂及躯干骨骼。
 */
@Mixin(BedrockModel.class)
public abstract class BedrockMaidModelMixin {

	@Inject(method = "setupAnim(Lnet/minecraft/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
	private void ballsports$applyBedrockMaidAnim(LivingEntity entity, float limbSwing, float limbSwingAmount,
												 float ageInTicks, float netHeadYaw, float headPitch,
												 CallbackInfo ci) {
		MaidBoneAnimHelper.applyToBedrock((BedrockModel<?>) (Object) this, entity);
	}
}
