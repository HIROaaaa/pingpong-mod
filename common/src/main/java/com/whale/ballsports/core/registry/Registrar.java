package com.whale.ballsports.core.registry;

import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.core.platform.BallSportsServices;
import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.EntityType;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.util.Identifier;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 跨加载器注册适配层：由当前运行平台（Fabric / Forge / NeoForge）决定即时注册或延迟到 RegisterEvent 注册。
 */
public final class Registrar {

	private Registrar() {
	}

	public static Item item(String path, Item value) {
		return BallSportsServices.PLATFORM.registerItem(path, value);
	}

	public static void item(String path, Supplier<Item> factory, Consumer<Item> setter) {
		BallSportsServices.PLATFORM.registerItem(path, factory, setter);
	}

	public static Block block(String path, Block value) {
		return BallSportsServices.PLATFORM.registerBlock(path, value);
	}

	public static void block(String path, Supplier<Block> factory, Consumer<Block> setter) {
		BallSportsServices.PLATFORM.registerBlock(path, factory, setter);
	}

	public static <T extends EntityType<?>> T entityType(String path, T value) {
		return BallSportsServices.PLATFORM.registerEntityType(path, value);
	}

	public static <T extends EntityType<?>> void entityType(String path, Supplier<T> factory, Consumer<T> setter) {
		BallSportsServices.PLATFORM.registerEntityType(path, factory, setter);
	}

	public static ItemGroup itemGroup(String path, ItemGroup value) {
		return BallSportsServices.PLATFORM.registerItemGroup(path, value);
	}

	public static void itemGroup(String path, Supplier<ItemGroup> factory, Consumer<ItemGroup> setter) {
		BallSportsServices.PLATFORM.registerItemGroup(path, factory, setter);
	}

	public static <T extends ScreenHandler> ScreenHandlerType<T> screenHandlerType(
			String path, ScreenHandlerType<T> type) {
		return BallSportsServices.PLATFORM.registerScreenHandlerType(path, type);
	}

	public static <T extends ScreenHandler> void screenHandlerType(
			String path, Supplier<ScreenHandlerType<T>> factory, Consumer<ScreenHandlerType<T>> setter) {
		BallSportsServices.PLATFORM.registerScreenHandlerType(path, factory, setter);
	}

	public static <T extends BlockEntity> BlockEntityType<T> blockEntityType(
			String path, BlockEntityType<T> type) {
		return BallSportsServices.PLATFORM.registerBlockEntityType(path, type);
	}

	public static <T extends BlockEntity> void blockEntityType(
			String path, Supplier<BlockEntityType<T>> factory, Consumer<BlockEntityType<T>> setter) {
		BallSportsServices.PLATFORM.registerBlockEntityType(path, factory, setter);
	}

	public static Identifier id(String path) {
		return BallSportsMod.id(path);
	}
}
