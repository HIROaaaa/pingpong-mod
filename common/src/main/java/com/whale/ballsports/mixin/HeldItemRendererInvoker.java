package com.whale.ballsports.mixin;

import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Arm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** 调用原版 {@code HeldItemRenderer#applySwingOffset}（仅当手持非球拍物品时放行）。 */
@Mixin(HeldItemRenderer.class)
public interface HeldItemRendererInvoker {

	@Invoker("applySwingOffset")
	void ballsports$invokeApplySwingOffset(MatrixStack matrices, Arm arm, float swingProgress);
}
