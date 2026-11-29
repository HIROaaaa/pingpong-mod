package com.whale.pingpong.util;

import com.whale.pingpong.PingPongMod;
import com.whale.pingpong.platform.PingPongServices;
import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.EntityType;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.util.Identifier;

/**
 * 跨加载器注册适配层：由当前运行平台（Fabric / Forge / NeoForge）决定即时注册或延迟到 RegisterEvent 注册。
 */
public final class Registrar {

	private Registrar() {
	}

	public static Item item(String path, Item value) {
		return PingPongServices.PLATFORM.registerItem(path, value);
	}

	public static Block block(String path, Block value) {
		return PingPongServices.PLATFORM.registerBlock(path, value);
	}

	public static <T extends EntityType<?>> T entityType(String path, T value) {
		return PingPongServices.PLATFORM.registerEntityType(path, value);
	}

	public static ItemGroup itemGroup(String path, ItemGroup value) {
		return PingPongServices.PLATFORM.registerItemGroup(path, value);
	}

	public static <T extends ScreenHandler> ScreenHandlerType<T> screenHandlerType(
			String path, ScreenHandlerType<T> type) {
		return PingPongServices.PLATFORM.registerScreenHandlerType(path, type);
	}

	public static <T extends BlockEntity> BlockEntityType<T> blockEntityType(
			String path, BlockEntityType<T> type) {
		return PingPongServices.PLATFORM.registerBlockEntityType(path, type);
	}

	public static Identifier id(String path) {
		return PingPongMod.id(path);
	}
}
