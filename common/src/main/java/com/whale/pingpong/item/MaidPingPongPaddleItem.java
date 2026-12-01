package com.whale.pingpong.item;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;

/**
 * 女仆专用乒乓球拍：交给车万女仆并切换至「乒乓球」工作模式后，女仆即可与玩家对战或自动陪练发球。
 * 难度可在女仆任务设置界面中点击按钮切换。
 */
public class MaidPingPongPaddleItem extends Item {

	public MaidPingPongPaddleItem(Settings settings) {
		super(settings);
	}

	@Override
	public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
		tooltip.add(Text.translatable("item.pingpong.maid_pingpong_paddle.tip1").formatted(Formatting.LIGHT_PURPLE));
		tooltip.add(Text.translatable("item.pingpong.maid_pingpong_paddle.tip2").formatted(Formatting.GRAY));
	}

	public static boolean isAnyMaidPaddle(ItemStack stack) {
		return stack != null && !stack.isEmpty()
				&& (stack.isOf(ModItems.MAID_PINGPONG_PADDLE) || stack.isOf(ModItems.GIANT_MAID_PINGPONG_PADDLE));
	}

	public static boolean isGiantMaidPaddle(ItemStack stack) {
		return stack != null && !stack.isEmpty() && stack.isOf(ModItems.GIANT_MAID_PINGPONG_PADDLE);
	}
}
