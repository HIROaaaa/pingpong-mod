package com.whale.pingpong.item;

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

	@Override
	public void appendTooltip(ItemStack stack, World world, List<Text> tooltip, TooltipContext context) {
		tooltip.add(Text.translatable("item.pingpong.maid_pingpong_paddle.tip1").formatted(Formatting.LIGHT_PURPLE));
		tooltip.add(Text.translatable("item.pingpong.maid_pingpong_paddle.tip2").formatted(Formatting.GRAY));
	}
}
