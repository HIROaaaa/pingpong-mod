package com.whale.ballsports.sport.badminton.item;

import net.minecraft.entity.LivingEntity;
import net.minecraft.item.DyeableItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;

/**
 * 羽毛球拍（玩家专用）：
 * - 支持自定义染色（默认天青色拍框），兼容原版 32-int 烘焙 3D 拍网+细中杆模型；
 * - 持拍时启用 1~9 档位/滚轮切档与「短按瞬发 + 长按蓄力」混合操控，起跳空中左键触发跳杀；
 * - 主/副手持有时禁止破坏方块。
 */
public class BadmintonRacketItem extends Item implements DyeableItem {

	public static final int DEFAULT_COLOR = 0x0EA5E9;

	public BadmintonRacketItem(Settings settings) {
		super(settings);
	}

	@Override
	public int getColor(ItemStack stack) {
		NbtCompound display = stack.getSubNbt("display");
		if (display != null && display.contains("color", NbtElement.NUMBER_TYPE)) {
			return display.getInt("color");
		}
		return DEFAULT_COLOR;
	}

	public static ItemStack dyedStack(int rgb) {
		ItemStack stack = new ItemStack(com.whale.ballsports.core.registry.ModItems.BADMINTON_RACKET);
		if (stack.getItem() instanceof BadmintonRacketItem) {
			((BadmintonRacketItem) stack.getItem()).setColor(stack, rgb);
		}
		return stack;
	}

	public static boolean isAnyRacket(ItemStack stack) {
		return !stack.isEmpty()
				&& (stack.getItem() instanceof BadmintonRacketItem
				|| stack.getItem() instanceof MaidBadmintonRacketItem);
	}

	public static boolean isHoldingPlayerRacket(LivingEntity entity) {
		if (entity == null) {
			return false;
		}
		return entity.getMainHandStack().getItem() instanceof BadmintonRacketItem
				|| entity.getOffHandStack().getItem() instanceof BadmintonRacketItem;
	}

	public static boolean isHoldingAnyRacket(LivingEntity entity) {
		if (entity == null) {
			return false;
		}
		return isAnyRacket(entity.getMainHandStack()) || isAnyRacket(entity.getOffHandStack());
	}
}
