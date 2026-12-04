package com.whale.ballsports.core.item;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

import java.util.List;

/**
 * 匠魂风格图鉴书：《乒乓图鉴》（Materials and Paddles / Ping Pong Compendium）。
 * 右键打开图文双页精装手册，涵盖物理机制、配方、辅助模式、女仆 AI 与难度、11 分记分牌与双打规则。
 */
public class BallSportsGuidebookItem extends Item {

	private static volatile Runnable clientOpener;

	public BallSportsGuidebookItem(Settings settings) {
		super(settings);
	}

	public static void setClientOpener(Runnable opener) {
		clientOpener = opener;
	}

	@Override
	public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
		tooltip.add(Text.translatable("item.ballsports.pingpong_guidebook.tooltip").formatted(Formatting.GRAY));
		tooltip.add(Text.translatable("item.ballsports.pingpong_guidebook.hint").formatted(Formatting.GOLD));
	}

	@Override
	public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
		ItemStack stack = user.getStackInHand(hand);
		if (world.isClient) {
			Runnable opener = clientOpener;
			if (opener != null) {
				opener.run();
			}
			world.playSound(user, user.getX(), user.getY(), user.getZ(),
					SoundEvents.ITEM_BOOK_PAGE_TURN, SoundCategory.PLAYERS, 0.85F, 1.0F);
		}
		return TypedActionResult.success(stack, world.isClient());
	}
}
