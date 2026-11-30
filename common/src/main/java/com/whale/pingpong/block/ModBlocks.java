package com.whale.pingpong.block;

import com.whale.pingpong.PingPongMod;
import com.whale.pingpong.match.ScoreboardBlock;
import com.whale.pingpong.match.ScoreboardBlockEntity;
import com.whale.pingpong.match.ScoreboardScreenHandler;
import com.whale.pingpong.platform.PingPongServices;
import com.whale.pingpong.util.Registrar;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.MapColor;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.sound.BlockSoundGroup;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** 方块注册表（MC 1.21.4+ 需先绑定 RegistryKey 与 useBlockPrefixedTranslationKey）。 */
public final class ModBlocks {

	private static AbstractBlock.Settings blockSettings(String path) {
		return AbstractBlock.Settings.create().registryKey(RegistryKey.of(RegistryKeys.BLOCK, PingPongMod.id(path)));
	}

	private static Item.Settings blockItemSettings(String path) {
		return new Item.Settings()
				.registryKey(RegistryKey.of(RegistryKeys.ITEM, PingPongMod.id(path)))
				.useBlockPrefixedTranslationKey();
	}

	/** 乒乓球台：3×5 格多方块整桌结构。 */
	public static Block PINGPONG_TABLE;

	public static Item PINGPONG_TABLE_ITEM;

	/** 乒乓球记分牌：支持双方准备开启 11 分制比赛。 */
	public static Block SCOREBOARD;

	public static Item SCOREBOARD_ITEM;

	/** 自发光赛事级 PVC 运动地胶方块（亮度 15，兼顾原版与光影下赛场地面均光照明）。 */
	public static Block BLUE_COURT_FLOOR;
	public static Block CYAN_COURT_FLOOR;
	public static Block WHITE_COURT_FLOOR;
	public static Block RED_COURT_FLOOR;
	public static Block GREEN_COURT_FLOOR;
	public static Block ORANGE_COURT_FLOOR;

	public static BlockEntityType<ScoreboardBlockEntity> SCOREBOARD_BLOCK_ENTITY;

	private ModBlocks() {
	}

	private static Block createCourtFloor(String path, MapColor mapColor) {
		return new Block(blockSettings(path)
				.mapColor(mapColor)
				.strength(1.0F)
				.sounds(BlockSoundGroup.WOOL)
				.luminance(state -> 15));
	}

	private static void registerBlockAndItem(String name, Supplier<Block> blockFactory,
											 Consumer<Block> setter, Supplier<Block> blockGetter) {
		Registrar.block(name, blockFactory, setter);
		Registrar.item(name, () -> new BlockItem(blockGetter.get(), blockItemSettings(name)), item -> { });
	}

	public static void register() {
		Registrar.block("pingpong_table", () -> new PingPongTableBlock(
				blockSettings("pingpong_table")
						.strength(1.0F)
						.sounds(BlockSoundGroup.WOOD)
						.nonOpaque()), v -> PINGPONG_TABLE = v);
		Registrar.item("pingpong_table", () -> new BlockItem(PINGPONG_TABLE, blockItemSettings("pingpong_table")),
				v -> PINGPONG_TABLE_ITEM = v);
		Registrar.block("scoreboard", () -> new ScoreboardBlock(
				blockSettings("scoreboard")
						.strength(1.0F)
						.sounds(BlockSoundGroup.WOOD)
						.nonOpaque()), v -> SCOREBOARD = v);
		Registrar.item("scoreboard", () -> new BlockItem(SCOREBOARD, blockItemSettings("scoreboard")),
				v -> SCOREBOARD_ITEM = v);
		registerBlockAndItem("blue_court_floor", () -> createCourtFloor("blue_court_floor", MapColor.BLUE),
				v -> BLUE_COURT_FLOOR = v, () -> BLUE_COURT_FLOOR);
		registerBlockAndItem("cyan_court_floor", () -> createCourtFloor("cyan_court_floor", MapColor.CYAN),
				v -> CYAN_COURT_FLOOR = v, () -> CYAN_COURT_FLOOR);
		registerBlockAndItem("white_court_floor", () -> createCourtFloor("white_court_floor", MapColor.WHITE),
				v -> WHITE_COURT_FLOOR = v, () -> WHITE_COURT_FLOOR);
		registerBlockAndItem("red_court_floor", () -> createCourtFloor("red_court_floor", MapColor.RED),
				v -> RED_COURT_FLOOR = v, () -> RED_COURT_FLOOR);
		registerBlockAndItem("green_court_floor", () -> createCourtFloor("green_court_floor", MapColor.GREEN),
				v -> GREEN_COURT_FLOOR = v, () -> GREEN_COURT_FLOOR);
		registerBlockAndItem("orange_court_floor", () -> createCourtFloor("orange_court_floor", MapColor.ORANGE),
				v -> ORANGE_COURT_FLOOR = v, () -> ORANGE_COURT_FLOOR);
		Registrar.blockEntityType("scoreboard",
				() -> PingPongServices.PLATFORM.createBlockEntityType(ScoreboardBlockEntity::new, SCOREBOARD),
				v -> SCOREBOARD_BLOCK_ENTITY = v);
		ScoreboardScreenHandler.register();
	}
}
