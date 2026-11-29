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
	public static final Block PINGPONG_TABLE = new PingPongTableBlock(
			blockSettings("pingpong_table")
					.strength(1.0F)
					.sounds(BlockSoundGroup.WOOD)
					.nonOpaque());

	public static final Item PINGPONG_TABLE_ITEM = new BlockItem(PINGPONG_TABLE, blockItemSettings("pingpong_table"));

	/** 乒乓球记分牌：支持双方准备开启 11 分制比赛。 */
	public static final Block SCOREBOARD = new ScoreboardBlock(
			blockSettings("scoreboard")
					.strength(1.0F)
					.sounds(BlockSoundGroup.WOOD)
					.nonOpaque());

	public static final Item SCOREBOARD_ITEM = new BlockItem(SCOREBOARD, blockItemSettings("scoreboard"));

	/** 自发光赛事级 PVC 运动地胶方块（亮度 15，兼顾原版与光影下赛场地面均光照明）。 */
	public static final Block BLUE_COURT_FLOOR = createCourtFloor("blue_court_floor", MapColor.BLUE);
	public static final Block CYAN_COURT_FLOOR = createCourtFloor("cyan_court_floor", MapColor.CYAN);
	public static final Block WHITE_COURT_FLOOR = createCourtFloor("white_court_floor", MapColor.WHITE);
	public static final Block RED_COURT_FLOOR = createCourtFloor("red_court_floor", MapColor.RED);
	public static final Block GREEN_COURT_FLOOR = createCourtFloor("green_court_floor", MapColor.GREEN);
	public static final Block ORANGE_COURT_FLOOR = createCourtFloor("orange_court_floor", MapColor.ORANGE);

	public static final BlockEntityType<ScoreboardBlockEntity> SCOREBOARD_BLOCK_ENTITY =
			Registrar.blockEntityType("scoreboard",
					PingPongServices.PLATFORM.createBlockEntityType(ScoreboardBlockEntity::new, SCOREBOARD));

	private ModBlocks() {
	}

	private static Block createCourtFloor(String path, MapColor mapColor) {
		return new Block(blockSettings(path)
				.mapColor(mapColor)
				.strength(1.0F)
				.sounds(BlockSoundGroup.WOOL)
				.luminance(state -> 15));
	}

	private static void registerBlockAndItem(String name, Block block) {
		Registrar.block(name, block);
		Registrar.item(name, new BlockItem(block, blockItemSettings(name)));
	}

	public static void register() {
		Registrar.block("pingpong_table", PINGPONG_TABLE);
		Registrar.item("pingpong_table", PINGPONG_TABLE_ITEM);
		Registrar.block("scoreboard", SCOREBOARD);
		Registrar.item("scoreboard", SCOREBOARD_ITEM);
		registerBlockAndItem("blue_court_floor", BLUE_COURT_FLOOR);
		registerBlockAndItem("cyan_court_floor", CYAN_COURT_FLOOR);
		registerBlockAndItem("white_court_floor", WHITE_COURT_FLOOR);
		registerBlockAndItem("red_court_floor", RED_COURT_FLOOR);
		registerBlockAndItem("green_court_floor", GREEN_COURT_FLOOR);
		registerBlockAndItem("orange_court_floor", ORANGE_COURT_FLOOR);
		ScoreboardScreenHandler.TYPE.getClass();
	}
}
