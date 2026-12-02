package com.whale.ballsports.mixin;

import com.whale.ballsports.core.client.BendySodiumCompat;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;

/**
 * 修复 Sodium（钠）下 bendy-lib 关节弯曲失效的问题。
 *
 * <p>Sodium（及 Iris 的 copyEntity）在 {@code ModelPart.render} 的 {@code HEAD} 处（默认优先级 1000）
 * 取消原版渲染并改走刚体 {@code EntityRenderer.render}。在 SpongeMixin 中，{@code @At("HEAD")}
 * 每次都插入到当前指令序列的最前面，因此后应用的较高优先级（{@code priority = 1500}）才会在运行时
 * 排在优先级 1000 的 Sodium / Iris 注入<b>之前</b>执行：若该部件正处于 bendy-lib 弯曲状态，
 * 则使用 {@code cuboid.renderCuboid(...)} 走回 bendy-lib 的 {@code BendableCuboid} 渲染并取消本帧后续刚体路径。</p>
 */
// SpongeMixin (JAVA_17 multi-pass): lower priority injects earlier at HEAD and executes first; 500 runs before Sodium/Iris (1000).
@Mixin(value = ModelPart.class, priority = 500)
public abstract class ModelPartBendCompatMixin {

	@Shadow
	public boolean visible;

	@Shadow
	public boolean hidden;

	@Shadow
	@Final
	private List<ModelPart.Cuboid> cuboids;

	@Shadow
	@Final
	private Map<String, ModelPart> children;

	@Shadow
	public abstract void rotate(MatrixStack matrices);

	@Inject(
			method = "render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;IIFFFF)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void ballsports$renderBentWithSodium(MatrixStack matrices, VertexConsumer vertices,
											   int light, int overlay,
											   float red, float green, float blue, float alpha,
											   CallbackInfo ci) {
		if (!this.visible) {
			return;
		}
		if (this.cuboids.isEmpty() && this.children.isEmpty()) {
			return;
		}
		if (!BendySodiumCompat.shouldRenderVanilla((ModelPart) (Object) this)) {
			return;
		}

		matrices.push();
		this.rotate(matrices);
		if (!this.hidden) {
			MatrixStack.Entry entry = matrices.peek();
			for (int i = 0, n = this.cuboids.size(); i < n; i++) {
				this.cuboids.get(i).renderCuboid(entry, vertices, light, overlay, red, green, blue, alpha);
			}
		}
		for (ModelPart child : this.children.values()) {
			child.render(matrices, vertices, light, overlay, red, green, blue, alpha);
		}
		matrices.pop();
		ci.cancel();
	}
}
