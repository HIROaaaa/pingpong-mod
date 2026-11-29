package com.whale.pingpong.block;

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
import net.minecraft.sound.BlockSoundGroup;

/** 方块注册表。 */
public final class ModBlocks {

	/** 乒乓球台：3×5 格多方块整桌结构。 */
	public static final Block PINGPONG_TABLE = new PingPongTableBlock(
			AbstractBlock.Settings.create()
					.strength(1.0F)
					.sounds(BlockSoundGroup.WOOD)
					.nonOpaque());

	public static final Item PINGPONG_TABLE_ITEM = new BlockItem(PINGPONG_TABLE, new Item.Settings());

	/** 乒乓球记分牌：支持双方准备开启 11 分制比赛。 */
	public static final Block SCOREBOARD = new ScoreboardBlock(
			AbstractBlock.Settings.create()
					.strength(1.0F)
					.sounds(BlockSoundGroup.WOOD)
					.nonOpaque());

	public static final Item SCOREBOARD_ITEM = new BlockItem(SCOREBOARD, new Item.Settings());

	/** 自发光赛事级 PVC 运动地胶方块（亮度 15，兼顾原版与光影下赛场地面均光照明）。 */
	public static final Block BLUE_COURT_FLOOR = createCourtFloor(MapColor.BLUE);
	public static final Block CYAN_COURT_FLOOR = createCourtFloor(MapColor.CYAN);
	public static final Block WHITE_COURT_FLOOR = createCourtFloor(MapColor.WHITE);
	public static final Block RED_COURT_FLOOR = createCourtFloor(MapColor.RED);
	public static final Block GREEN_COURT_FLOOR = createCourtFloor(MapColor.GREEN);
	public static final Block ORANGE_COURT_FLOOR = createCourtFloor(MapColor.ORANGE);

	public static final BlockEntityType<ScoreboardBlockEntity> SCOREBOARD_BLOCK_ENTITY =
			Registrar.blockEntityType("scoreboard",
					PingPongServices.PLATFORM.createBlockEntityType(ScoreboardBlockEntity::new, SCOREBOARD));

	private ModBlocks() {
	}

	private static Block createCourtFloor(MapColor mapColor) {
		return new Block(AbstractBlock.Settings.create()
				.mapColor(mapColor)
				.strength(1.0F)
				.sounds(BlockSoundGroup.WOOL)
				.luminance(state -> 15));
	}

	private static void registerBlockAndItem(String name, Block block) {
		Registrar.block(name, block);
		Registrar.item(name, new BlockItem(block, new Item.Settings()));
	}

	public static void register() {
		// 注册走 Registrar（M5 版本适配层）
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
		// 触发 ScreenHandlerType 静态注册
		ScoreboardScreenHandler.TYPE.getClass();
	}
}
