package com.whale.ballsports.mixin;

import com.whale.ballsports.core.client.BallSportsClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 拦截左键：手里拿着球拍时，把「左键按下」转成一次蓄力开始（需求 1）。
 *
 * <h2>五期 M6：取消原版攻击动作</h2>
 * 用户实测原话：「现在左键会先攻击一下然后再蓄力，这个原版攻击的动作不能有」。
 * 之前这里只发通知、不取消原版逻辑，于是左键**先播一次原版挥臂**（还带着攻击判定），
 * 再进入我们的蓄力 —— 两个动作叠在一起，看起来就是"先抡一拳再说"。
 *
 * 现在手持球拍时直接 {@code cancel}：
 * <ul>
 *   <li>不再有原版挥手动画（动作全部交给 M6 的模型骨骼系统）；</li>
 *   <li>不再对实体/方块产生攻击判定（拿着球拍本来就不该打人）；</li>
 *   <li>玩家视角完全不动（我们的挥拍从不改视线朝向）；</li>
 *   <li>蓄力照常：{@code onAttackPressed()} 在 cancel 之前已经调用了，
 *       而出球（{@code BallSportsClient.handleSwing}）只看按键状态、不看返回值。</li>
 * </ul>
 */
@Mixin(MinecraftClient.class)
public class MinecraftClientMixin {

	@Inject(method = "handleInputEvents", at = @At("HEAD"))
	private void ballsports$handleBadmintonTierHotkeys(CallbackInfo ci) {
		MinecraftClient client = (MinecraftClient) (Object) this;
		if (client.player == null || client.currentScreen != null || client.player.isSneaking()) {
			return;
		}
		if (!(client.player.getMainHandStack().getItem() instanceof com.whale.ballsports.sport.badminton.item.BadmintonRacketItem)) {
			return;
		}
		BallSportsClient.processBadmintonTierHotkeys(client);
	}

	@Inject(method = "doAttack", at = @At("HEAD"), cancellable = true)
	private void ballsports$onAttack(CallbackInfoReturnable<Boolean> cir) {
		MinecraftClient client = (MinecraftClient) (Object) this;
		if (client.player == null || client.currentScreen != null) {
			return;
		}
		ItemStack stack = client.player.getMainHandStack();
		boolean holdingPingPong = stack.getItem() instanceof com.whale.ballsports.sport.pingpong.item.PingPongPaddleItem;
		boolean holdingBadminton = stack.getItem() instanceof com.whale.ballsports.sport.badminton.item.BadmintonRacketItem;
		if (!holdingPingPong && !holdingBadminton) {
			return;
		}
		if (holdingPingPong) {
			BallSportsClient.onAttackPressed();
		}
		// 取消原版攻击：不做攻击判定、不播原版挥手动画。返回 false 表示"这一下没有攻击"。
		cir.setReturnValue(false);
		cir.cancel();
	}

	/**
	 * 手持球拍时**彻底禁止挖方块**。
	 *
	 * <p>【为什么上面那个注入挡不住】原版挖方块是两段：
	 * {@code doAttack()} 只管"按下那一瞬间的第一次 attackBlock"，而持续挖掘进度是
	 * {@code handleBlockBreaking(true)} 每 tick 调
	 * {@code ClientPlayerInteractionManager.updateBlockBreakingProgress} 推的 ——
	 * 只取消 doAttack，按住左键蓄力时方块依然会被一点点挖掉。
	 * 用户实测原话：「拿着球拍的时候不能有破坏方块的能力，不然可能会直接把乒乓球台撸掉」。</p>
	 *
	 * <p>【注入点已用 javap 核对】1.20.1 yarn 的实际签名是
	 * {@code private void handleBlockBreaking(boolean)}：参数 false 是"松手/未触发"分支
	 * （内部 {@code attackCooldown = 0} + {@code cancelBlockBreaking()}），必须放行，
	 * 否则挖掘状态和攻击冷却会卡住；参数 true 才是真正推进挖掘，这里 cancel 掉并主动清一次进度。</p>
	 */
	@Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
	private void ballsports$blockBreaking(boolean breaking, CallbackInfo ci) {
		if (!breaking) {
			return;
		}
		MinecraftClient client = (MinecraftClient) (Object) this;
		if (client.player == null || client.interactionManager == null) {
			return;
		}
		if (!com.whale.ballsports.sport.pingpong.item.PingPongPaddleItem.isHoldingAnyPaddle(client.player)
				&& !com.whale.ballsports.sport.badminton.item.BadmintonRacketItem.isHoldingAnyRacket(client.player)) {
			return;
		}
		// 清掉可能残留的挖掘进度（cancelBlockBreaking 只在真在挖时发包，不会每 tick 刷包）
		client.interactionManager.cancelBlockBreaking();
		ci.cancel();
	}
}
