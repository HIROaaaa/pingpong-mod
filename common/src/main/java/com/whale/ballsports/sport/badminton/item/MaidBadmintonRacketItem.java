package com.whale.ballsports.sport.badminton.item;

import net.minecraft.client.item.TooltipContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.world.World;

import java.util.List;

/**
 * 女仆专用羽毛球拍：交予车万女仆主手后自动切换或匹配羽毛球 AI 任务。
 */
public class MaidBadmintonRacketItem extends Item {

	public MaidBadmintonRacketItem(Settings settings) {
		super(settings);
	}

	@Override
	public void appendTooltip(ItemStack stack, World world, List<Text> tooltip, TooltipContext context) {
		tooltip.add(Text.translatable("item.ballsports.maid_badminton_racket.tip").formatted(Formatting.AQUA));
	}

	public static boolean isMaidRacket(ItemStack stack) {
		return !stack.isEmpty() && stack.getItem() instanceof MaidBadmintonRacketItem;
	}
}
