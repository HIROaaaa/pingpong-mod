package com.whale.ballsports.sport.pingpong.item;

import net.minecraft.client.item.TooltipContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.world.World;

import java.util.List;

/**
 * 女仆专用乒乓球拍：交给车万女仆并切换至「乒乓球」工作模式后，女仆即可与玩家对战或自动陪练发球。
 * 难度可在女仆任务设置界面中点击按钮切换。
 */
public class MaidPingPongPaddleItem extends Item {

	public MaidPingPongPaddleItem(Settings settings) {
		super(settings);
	}

	/** 判断物品是否为任意女仆专用球拍（含常规版与 2.8x 大型版）。 */
	public static boolean isAnyMaidPaddle(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		Item item = stack.getItem();
		return item instanceof MaidPingPongPaddleItem || item instanceof GiantMaidPingPongPaddleItem;
	}

	/** 判断物品是否为大型女仆专用乒乓球拍。 */
	public static boolean isGiantMaidPaddle(ItemStack stack) {
		return stack != null && !stack.isEmpty() && stack.getItem() instanceof GiantMaidPingPongPaddleItem;
	}

	@Override
	public void appendTooltip(ItemStack stack, World world, List<Text> tooltip, TooltipContext context) {
		tooltip.add(Text.translatable("item.ballsports.maid_pingpong_paddle.tip1").formatted(Formatting.LIGHT_PURPLE));
		tooltip.add(Text.translatable("item.ballsports.maid_pingpong_paddle.tip2").formatted(Formatting.GRAY));
	}
}
