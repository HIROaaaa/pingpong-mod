package com.whale.ballsports.mixin;

import com.whale.ballsports.core.client.BallSportsClientState;
import com.whale.ballsports.core.registry.ModItems;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 拦截鼠标滚轮：手持球拍时，滚轮调节侧偏，Alt+滚轮调节拍面俯仰（潜行时放行切物品栏）。
 */
@Mixin(Mouse.class)
public class MouseMixin {

	@Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true)
	private void ballsports$onMouseScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player == null || client.currentScreen != null) {
			return;
		}
		boolean holdingPingPong = client.player.getMainHandStack().isOf(ModItems.PINGPONG_PADDLE);
		boolean holdingBadminton = client.player.getMainHandStack().isOf(ModItems.BADMINTON_RACKET);
		if (!holdingPingPong && !holdingBadminton) {
			return;
		}
		// 潜行时交还给原版（切物品栏）
		if (client.player.isSneaking()) {
			return;
		}
		if (vertical == 0.0) {
			return;
		}

		if (holdingBadminton) {
			com.whale.ballsports.core.client.BallSportsClient.onBadmintonScroll(vertical);
			ci.cancel();
			return;
		}

		boolean alt = InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_LEFT_ALT)
				|| InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_RIGHT_ALT);
		BallSportsClientState.onScroll(vertical, alt);

		// 吃掉这次滚动，避免同时切换快捷栏
		ci.cancel();
	}
}
