package com.whale.ballsports.core.registry;


import com.whale.ballsports.sport.badminton.item.BadmintonRacketItem;
import com.whale.ballsports.sport.pingpong.item.PingPongPaddleItem;
import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.core.platform.BallSportsServices;
import com.whale.ballsports.core.registry.Registrar;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

/**
 * 独立的创造模式物品栏（跨 Fabric / Forge 通用）。
 */
public final class ModItemGroups {

	/** 页签本体。所有物品按「球拍 → 球 → 球台」的顺序摆放。 */
	public static ItemGroup PINGPONG;

	private ModItemGroups() {
	}

	/** 注册创造模式物品栏。必须在物品注册之后调用。 */
	public static void register() {
		Registrar.itemGroup(
				"ballsports",
				() -> BallSportsServices.PLATFORM.createItemGroup(
						() -> new ItemStack(ModItems.PINGPONG_PADDLE),
						Text.translatable("itemGroup.ballsports.ballsports"),
						entries -> {
							entries.add(ModItems.PINGPONG_PADDLE);
							entries.add(PingPongPaddleItem.dyedStack(0x2563EB));
							entries.add(PingPongPaddleItem.dyedStack(0x16A34A));
							entries.add(PingPongPaddleItem.dyedStack(0xF59E0B));
							entries.add(PingPongPaddleItem.dyedStack(0x9333EA));
							entries.add(PingPongPaddleItem.dyedStack(0xEC4899));
							entries.add(PingPongPaddleItem.dyedStack(0x06B6D4));
							entries.add(ModItems.MAID_PINGPONG_PADDLE);
							entries.add(ModItems.GIANT_MAID_PINGPONG_PADDLE);
							entries.add(ModItems.PINGPONG_BALL);
							entries.add(ModBlocks.PINGPONG_TABLE.asItem());
							entries.add(ModBlocks.GIANT_PINGPONG_TABLE_ITEM);
							entries.add(ModBlocks.SCOREBOARD_ITEM);
							entries.add(ModBlocks.BLUE_COURT_FLOOR);
							entries.add(ModBlocks.CYAN_COURT_FLOOR);
							entries.add(ModBlocks.WHITE_COURT_FLOOR);
							entries.add(ModBlocks.RED_COURT_FLOOR);
							entries.add(ModBlocks.GREEN_COURT_FLOOR);
							entries.add(ModBlocks.ORANGE_COURT_FLOOR);
							entries.add(ModItems.PINGPONG_HALL_BUILDER);
							entries.add(ModItems.GIANT_PINGPONG_HALL_BUILDER);
							entries.add(ModItems.BADMINTON_RACKET);
							entries.add(BadmintonRacketItem.dyedStack(0x2563EB));
							entries.add(BadmintonRacketItem.dyedStack(0x16A34A));
							entries.add(BadmintonRacketItem.dyedStack(0xF59E0B));
							entries.add(BadmintonRacketItem.dyedStack(0xEC4899));
							entries.add(ModItems.MAID_BADMINTON_RACKET);
							entries.add(ModItems.SHUTTLECOCK);
							entries.add(ModBlocks.BADMINTON_COURT_ITEM);
							entries.add(ModItems.BADMINTON_HALL_BUILDER);
							entries.add(ModItems.PINGPONG_GUIDEBOOK);
						}
				),
				v -> PINGPONG = v
		);
	}
}
