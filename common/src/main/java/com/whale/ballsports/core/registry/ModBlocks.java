package com.whale.ballsports.core.registry;


import com.whale.ballsports.sport.badminton.block.BadmintonCoreBlock;
import com.whale.ballsports.sport.badminton.block.BadmintonCourtBlock;
import com.whale.ballsports.sport.badminton.block.BadmintonNetBlock;
import com.whale.ballsports.sport.badminton.item.BadmintonCourtItem;
import com.whale.ballsports.sport.pingpong.block.GiantPingPongCoreBlock;
import com.whale.ballsports.sport.pingpong.block.GiantPingPongNetBlock;
import com.whale.ballsports.sport.pingpong.block.GiantPingPongTableBlock;
import com.whale.ballsports.sport.pingpong.block.GiantTableBlockEntity;
import com.whale.ballsports.sport.pingpong.block.PingPongTableBlock;
import com.whale.ballsports.core.match.ScoreboardBlock;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.core.match.ScoreboardScreenHandler;
import com.whale.ballsports.core.platform.BallSportsServices;
import com.whale.ballsports.core.registry.Registrar;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.MapColor;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.sound.BlockSoundGroup;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** 方块注册表。 */
public final class ModBlocks {

	/** 乒乓球台：3×5 格多方块整桌结构。 */
	public static Block PINGPONG_TABLE;

	public static Item PINGPONG_TABLE_ITEM;

	/** 巨型乒乓球台：19×31 格多方块结构与中心锚点、0.90 格球网。 */
	public static Block GIANT_PINGPONG_TABLE;
	public static Item GIANT_PINGPONG_TABLE_ITEM;
	public static Block GIANT_PINGPONG_CORE;
	public static Block GIANT_PINGPONG_NET;

	/** 标准羽毛球场：13×25 格多方块地胶、中心锚点与 1.80 格镂空球网。 */
	public static Block BADMINTON_COURT;
	public static Item BADMINTON_COURT_ITEM;
	public static Block BADMINTON_CORE;
	public static Block BADMINTON_NET;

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
	public static BlockEntityType<GiantTableBlockEntity> GIANT_TABLE_BLOCK_ENTITY;

	private ModBlocks() {
	}

	private static Block createCourtFloor(MapColor mapColor) {
		return new Block(AbstractBlock.Settings.create()
				.mapColor(mapColor)
				.strength(1.0F)
				.sounds(BlockSoundGroup.WOOL)
				.luminance(state -> 15));
	}

	private static void registerBlockAndItem(String name, Supplier<Block> blockFactory,
											 Consumer<Block> setter, Supplier<Block> blockGetter) {
		Registrar.block(name, blockFactory, setter);
		Registrar.item(name, () -> new BlockItem(blockGetter.get(), new Item.Settings()), item -> { });
	}

	public static void register() {
		Registrar.block("pingpong_table", () -> new PingPongTableBlock(
				AbstractBlock.Settings.create()
						.strength(1.0F)
						.sounds(BlockSoundGroup.WOOD)
						.nonOpaque()), v -> PINGPONG_TABLE = v);
		Registrar.item("pingpong_table", () -> new BlockItem(PINGPONG_TABLE, new Item.Settings()),
				v -> PINGPONG_TABLE_ITEM = v);
		Registrar.block("giant_pingpong_table", () -> new GiantPingPongTableBlock(
				AbstractBlock.Settings.create()
						.strength(1.5F)
						.sounds(BlockSoundGroup.WOOD)
						.nonOpaque()), v -> GIANT_PINGPONG_TABLE = v);
		Registrar.item("giant_pingpong_table", () -> new BlockItem(GIANT_PINGPONG_TABLE, new Item.Settings()),
				v -> GIANT_PINGPONG_TABLE_ITEM = v);
		Registrar.block("giant_pingpong_core", () -> new GiantPingPongCoreBlock(
				AbstractBlock.Settings.create()
						.strength(1.5F)
						.sounds(BlockSoundGroup.WOOD)
						.nonOpaque()), v -> GIANT_PINGPONG_CORE = v);
		Registrar.block("giant_pingpong_net", () -> new GiantPingPongNetBlock(
				AbstractBlock.Settings.create()
						.strength(0.5F)
						.sounds(BlockSoundGroup.WOOL)
						.nonOpaque()), v -> GIANT_PINGPONG_NET = v);
		Registrar.block("badminton_court", () -> new BadmintonCourtBlock(
				AbstractBlock.Settings.create()
						.mapColor(MapColor.GREEN)
						.strength(1.0F)
						.sounds(BlockSoundGroup.WOOL)
						.luminance(state -> 15)), v -> BADMINTON_COURT = v);
		Registrar.item("badminton_court", () -> new BadmintonCourtItem(BADMINTON_COURT, new Item.Settings()),
				v -> BADMINTON_COURT_ITEM = v);
		Registrar.block("badminton_core", () -> new BadmintonCoreBlock(
				AbstractBlock.Settings.create()
						.mapColor(MapColor.GREEN)
						.strength(1.0F)
						.sounds(BlockSoundGroup.WOOL)
						.luminance(state -> 15)), v -> BADMINTON_CORE = v);
		Registrar.block("badminton_net", () -> new BadmintonNetBlock(
				AbstractBlock.Settings.create()
						.strength(0.5F)
						.sounds(BlockSoundGroup.WOOL)
						.nonOpaque()), v -> BADMINTON_NET = v);
		Registrar.block("scoreboard", () -> new ScoreboardBlock(
				AbstractBlock.Settings.create()
						.strength(1.0F)
						.sounds(BlockSoundGroup.WOOD)
						.nonOpaque()), v -> SCOREBOARD = v);
		Registrar.item("scoreboard", () -> new BlockItem(SCOREBOARD, new Item.Settings()),
				v -> SCOREBOARD_ITEM = v);
		registerBlockAndItem("blue_court_floor", () -> createCourtFloor(MapColor.BLUE),
				v -> BLUE_COURT_FLOOR = v, () -> BLUE_COURT_FLOOR);
		registerBlockAndItem("cyan_court_floor", () -> createCourtFloor(MapColor.CYAN),
				v -> CYAN_COURT_FLOOR = v, () -> CYAN_COURT_FLOOR);
		registerBlockAndItem("white_court_floor", () -> createCourtFloor(MapColor.WHITE),
				v -> WHITE_COURT_FLOOR = v, () -> WHITE_COURT_FLOOR);
		registerBlockAndItem("red_court_floor", () -> createCourtFloor(MapColor.RED),
				v -> RED_COURT_FLOOR = v, () -> RED_COURT_FLOOR);
		registerBlockAndItem("green_court_floor", () -> createCourtFloor(MapColor.GREEN),
				v -> GREEN_COURT_FLOOR = v, () -> GREEN_COURT_FLOOR);
		registerBlockAndItem("orange_court_floor", () -> createCourtFloor(MapColor.ORANGE),
				v -> ORANGE_COURT_FLOOR = v, () -> ORANGE_COURT_FLOOR);
		Registrar.blockEntityType("scoreboard",
				() -> BallSportsServices.PLATFORM.createBlockEntityType(ScoreboardBlockEntity::new, SCOREBOARD),
				v -> SCOREBOARD_BLOCK_ENTITY = v);
		Registrar.blockEntityType("giant_pingpong_table",
				() -> BallSportsServices.PLATFORM.createBlockEntityType(GiantTableBlockEntity::new, GIANT_PINGPONG_CORE),
				v -> GIANT_TABLE_BLOCK_ENTITY = v);
		ScoreboardScreenHandler.register();
	}
}
