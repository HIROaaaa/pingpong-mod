package com.whale.ballsports.sport.pingpong.item;

import net.minecraft.client.item.TooltipContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.world.World;

import java.util.List;

/**
 * 大型女仆专用乒乓球拍：
 * - 3D 烘焙模型以 FL 喇叭柄握持点为锚点放大 2.8 倍；
 * - 女仆手持时自动激活「乒乓球」工作模式，并扩大击球判定半径、提升巨型球台出球速度与重扣打击音效。
 */
public class GiantMaidPingPongPaddleItem extends Item {

	public static final float MODEL_SCALE = 2.8F;

	public GiantMaidPingPongPaddleItem(Settings settings) {
		super(settings);
	}

	@Override
	public void appendTooltip(ItemStack stack, World world, List<Text> tooltip, TooltipContext context) {
		tooltip.add(Text.translatable("item.ballsports.giant_maid_pingpong_paddle.tip1").formatted(Formatting.GOLD));
		tooltip.add(Text.translatable("item.ballsports.giant_maid_pingpong_paddle.tip2").formatted(Formatting.GRAY));
	}
}
