package com.whale.ballsports.sport.badminton.item;

import com.whale.ballsports.core.match.ScoreboardBlock;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.core.match.SportType;
import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.core.util.BallSportsAdvancements;
import com.whale.ballsports.sport.badminton.block.BadmintonCourtBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.LadderBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.enums.SlabType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

import java.util.List;

/**
 * 专业级室内羽毛球赛事馆建造核心（35 宽 × 47 长 × 24 高）：
 * - 中央严格铺设 13×25 标准羽毛球场，四面保留 >= 4 格纯平无障碍缓冲跑动区（|u| <= 16.5, |w| <= 10.5 无任何台阶阻挡）；
 * - 室内净高 23 格，防眩光深色端墙 + 木格栅吸音饰面 + 钢结构桁架吊顶 + 双侧悬吊灯箱（绝不在球场正上刺眼）；
 * - 配套裁判高椅、发球裁判席、选手休息长椅、补给箱、3~4 层阶梯观众看台与双开门玻璃门厅。
 */
public class BadmintonHallBuilderItem extends Item {

	public static final int HALF_WIDTH = 17;
	public static final int DEPTH = 47;
	public static final int HEIGHT = 24;
	public static final int CENTER_DEPTH = 24;

	public BadmintonHallBuilderItem(Settings settings) {
		super(settings);
	}

	@Override
	public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
		tooltip.add(Text.translatable("item.ballsports.badminton_hall_builder.tip1").formatted(Formatting.AQUA));
		tooltip.add(Text.translatable("item.ballsports.badminton_hall_builder.tip2").formatted(Formatting.GRAY));
	}

	@Override
	public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
		ItemStack stack = user.getStackInHand(hand);
		if (world.isClient) {
			return TypedActionResult.success(stack);
		}
		if (!(world instanceof ServerWorld)) {
			return TypedActionResult.pass(stack);
		}

		ServerWorld serverWorld = (ServerWorld) world;
		Direction forward = user.getHorizontalFacing();
		Direction right = forward.rotateYClockwise();
		BlockPos base = user.getBlockPos().down();

		for (int d = 1; d <= DEPTH; d++) {
			for (int w = -HALF_WIDTH; w <= HALF_WIDTH; w++) {
				for (int y = -1; y <= HEIGHT; y++) {
					BlockPos p = offset(base, forward, right, d, w, y);
					if (!serverWorld.isInBuildLimit(p)) {
						user.sendMessage(Text.translatable("message.ballsports.hall_out_of_bounds").formatted(Formatting.RED), true);
						return TypedActionResult.fail(stack);
					}
					if (serverWorld.getBlockState(p).getHardness(serverWorld, p) < 0.0F) {
						user.sendMessage(Text.translatable("message.ballsports.hall_blocked_unbreakable").formatted(Formatting.RED), true);
						return TypedActionResult.fail(stack);
					}
				}
			}
		}

		buildBadmintonHall(serverWorld, base, forward, right);

		serverWorld.playSound(null, user.getX(), user.getY(), user.getZ(),
				SoundEvents.BLOCK_ANVIL_USE, SoundCategory.BLOCKS, 0.9F, 1.05F);
		serverWorld.playSound(null, user.getX(), user.getY(), user.getZ(),
				SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.PLAYERS, 0.85F, 1.25F);
		BlockPos center = offset(base, forward, right, CENTER_DEPTH, 0, 2);
		serverWorld.spawnParticles(ParticleTypes.HAPPY_VILLAGER,
				center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5,
				64, 8.0, 2.0, 8.0, 0.04);

		if (user instanceof ServerPlayerEntity) {
			BallSportsAdvancements.grant((ServerPlayerEntity) user, "build_hall");
			user.sendMessage(Text.translatable("message.ballsports.badminton_hall_built").formatted(Formatting.GREEN), true);
		}
		if (!user.getAbilities().creativeMode) {
			stack.decrement(1);
		}
		user.getItemCooldownManager().set(this, 20);
		return TypedActionResult.success(stack);
	}

	private static void buildBadmintonHall(ServerWorld world, BlockPos base, Direction forward, Direction right) {
		BlockState air = Blocks.AIR.getDefaultState();
		BlockState foundation = Blocks.DEEPSLATE_BRICKS.getDefaultState();
		BlockState greenMat = ModBlocks.GREEN_COURT_FLOOR.getDefaultState();
		BlockState blueMat = ModBlocks.BLUE_COURT_FLOOR.getDefaultState();
		BlockState whiteMat = ModBlocks.WHITE_COURT_FLOOR.getDefaultState();
		BlockState woodFloor = Blocks.SPRUCE_PLANKS.getDefaultState();
		BlockState darkWoodFloor = Blocks.DARK_OAK_PLANKS.getDefaultState();
		BlockState darkWall = Blocks.DEEPSLATE_TILES.getDefaultState();
		BlockState grayWall = Blocks.GRAY_CONCRETE.getDefaultState();
		BlockState woodAcoustic = Blocks.STRIPPED_OAK_WOOD.getDefaultState();
		BlockState steelColumn = Blocks.POLISHED_BLACKSTONE_BRICKS.getDefaultState();
		BlockState trussBeam = Blocks.SMOOTH_STONE.getDefaultState();
		BlockState trussWeb = Blocks.IRON_BARS.getDefaultState();
		BlockState roofPanel = Blocks.GRAY_CONCRETE.getDefaultState();
		BlockState clerestoryGlass = Blocks.TINTED_GLASS.getDefaultState();
		BlockState roofSkylight = Blocks.GRAY_STAINED_GLASS.getDefaultState();
		BlockState lightBlock = Blocks.SEA_LANTERN.getDefaultState();
		BlockState lobbyGlass = Blocks.LIGHT_BLUE_STAINED_GLASS.getDefaultState();

		// 1. 地基、分层专业地胶+实木地板、空间清空、防眩光墙体与钢结构桁架屋顶
		for (int d = 1; d <= DEPTH; d++) {
			boolean isFront = d == 1;
			boolean isBack = d == DEPTH;
			for (int w = -HALF_WIDTH; w <= HALF_WIDTH; w++) {
				boolean isSide = Math.abs(w) == HALF_WIDTH;

				setFast(world, offset(base, forward, right, d, w, -1), foundation);

				// |u| <= 16 (d in [8..40]) 且 |w| <= 10 区域保持纯平无障碍缓冲跑动区
				boolean inApron = d >= 8 && d <= 40 && Math.abs(w) <= 10;
				boolean apronBorder = inApron && (d == 8 || d == 40 || Math.abs(w) == 10);
				boolean apronCorner = inApron && ((d == 8 || d == 40) && Math.abs(w) == 10);
				boolean inLobbyTrack = d >= 2 && d <= 6 && Math.abs(w) <= 3;
				BlockState floorState;
				if (apronCorner) {
					floorState = whiteMat;
				} else if (apronBorder) {
					floorState = blueMat;
				} else if (inApron) {
					floorState = greenMat;
				} else if (inLobbyTrack) {
					floorState = (d == 2 || Math.abs(w) == 3) ? darkWoodFloor : Blocks.SMOOTH_QUARTZ.getDefaultState();
				} else if (((d + w) & 1) == 0 && Math.abs(w) >= 11 && Math.abs(w) <= 12) {
					floorState = darkWoodFloor;
				} else {
					floorState = woodFloor;
				}
				setFast(world, offset(base, forward, right, d, w, 0), floorState);

				for (int y = 1; y < HEIGHT; y++) {
					setFast(world, offset(base, forward, right, d, w, y), air);
				}

				if (isFront || isBack || isSide) {
					boolean frontDoorOpening = isFront && Math.abs(w) <= 2;
					boolean frontLobbyGlass = isFront && Math.abs(w) >= 3 && Math.abs(w) <= 8;
					boolean cornerOrSteelPost = (isFront || isBack) && (Math.abs(w) == HALF_WIDTH || Math.abs(w) % 6 == 0)
							|| isSide && (d == 1 || d == DEPTH || (d - 8) % 8 == 0);
					boolean verticalWoodRib = (isBack || isSide) && !cornerOrSteelPost && ((isBack ? Math.abs(w) : d) % 2 == 0);

					for (int y = 1; y < HEIGHT; y++) {
						if (frontDoorOpening && y <= 4) {
							continue;
						}
						BlockState ws;
						if (cornerOrSteelPost) {
							ws = steelColumn;
						} else if (frontLobbyGlass && y >= 1 && y <= 5) {
							ws = lobbyGlass;
						} else if (y >= 15 && y <= 18 && !isBack) {
							ws = clerestoryGlass;
						} else if (y <= 3) {
							ws = darkWall;
						} else if (verticalWoodRib && y <= 14) {
							ws = woodAcoustic;
						} else {
							ws = (y >= 19) ? darkWall : grayWall;
						}
						setFast(world, offset(base, forward, right, d, w, y), ws);
					}
				}

				boolean mainTruss = (d == 1 || d == DEPTH || d == 8 || d == 16 || d == 24 || d == 32 || d == 40);
				boolean centerSkylightStrip = !isFront && !isBack && !isSide && Math.abs(w) <= 3 && d >= 10 && d <= 38;
				BlockState roofState;
				if (mainTruss || isSide || Math.abs(w) == 11) {
					roofState = steelColumn;
				} else if (centerSkylightStrip) {
					roofState = roofSkylight;
				} else {
					roofState = roofPanel;
				}
				setFast(world, offset(base, forward, right, d, w, HEIGHT), roofState);
			}
		}

		// 2. 钢结构屋架横梁与双侧无眩光悬吊灯带（灯具设在场边 |w|=10/11 两侧，正上方不刺眼）
		for (int d : new int[]{8, 16, 24, 32, 40}) {
			for (int w = -HALF_WIDTH + 1; w <= HALF_WIDTH - 1; w++) {
				setFast(world, offset(base, forward, right, d, w, HEIGHT - 1), trussBeam);
				if (Math.abs(w) % 2 == 0) {
					setFast(world, offset(base, forward, right, d, w, HEIGHT - 2), trussWeb);
				}
			}
		}
		BlockState darkLouvre = Blocks.DARK_OAK_TRAPDOOR.getDefaultState().with(TrapdoorBlock.OPEN, true);
		for (int d = 10; d <= 38; d += 2) {
			for (int sideSign : new int[]{-1, 1}) {
				int wLamp = sideSign * 10;
				BlockPos rodTop = offset(base, forward, right, d, wLamp, HEIGHT - 2);
				BlockPos lampPos = offset(base, forward, right, d, wLamp, HEIGHT - 3);
				setFast(world, rodTop, trussWeb);
				setFast(world, lampPos, lightBlock);
				setFast(world, offset(base, forward, right, d, wLamp - sideSign, HEIGHT - 3),
						darkLouvre.with(TrapdoorBlock.FACING, sideSign > 0 ? right.getOpposite() : right));
			}
		}

		// 3. 前门玻璃双开入口雨棚与大厅踏步
		for (int dOut = -1; dOut <= 0; dOut++) {
			for (int w = -3; w <= 3; w++) {
				setFast(world, offset(base, forward, right, dOut, w, 0), Blocks.SMOOTH_QUARTZ.getDefaultState());
				setFast(world, offset(base, forward, right, dOut, w, 5), steelColumn);
			}
		}
		setFast(world, offset(base, forward, right, 1, -2, 1), Blocks.GLASS_PANE.getDefaultState());
		setFast(world, offset(base, forward, right, 1, 2, 1), Blocks.GLASS_PANE.getDefaultState());

		// 4. 中央 13×25 标准羽毛球场（与 y=0 齐平，四面 >= 4 格纯平缓冲区）
		boolean alongX = forward.getAxis() == Direction.Axis.X;
		BlockPos courtCorePos = offset(base, forward, right, CENTER_DEPTH, 0, 0);
		BadmintonCourtBlock.placeWholeCourt(world, courtCorePos, alongX, Block.NOTIFY_LISTENERS);

		// 5. 四周低矮赛事围挡/广告挡板（严格退在 |w|=11、d=7、d=41 外圈，绝不侵入缓冲跑动区）
		BlockState barrierSlab = Blocks.DEEPSLATE_TILE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM);
		for (int w = -10; w <= 10; w++) {
			if (Math.abs(w) > 2) {
				setFast(world, offset(base, forward, right, 7, w, 1), barrierSlab);
			}
			setFast(world, offset(base, forward, right, 41, w, 1), barrierSlab);
		}
		for (int d = 8; d <= 40; d++) {
			for (int sideSign : new int[]{-1, 1}) {
				// 留出网柱通道、裁判椅与休息区开口
				if (Math.abs(d - CENTER_DEPTH) <= 1 || (d >= 14 && d <= 17) || (d >= 31 && d <= 34)) {
					continue;
				}
				setFast(world, offset(base, forward, right, d, sideSign * 11, 1), barrierSlab);
			}
		}

		// 6. 3~4 层阶梯观众看台（左右两侧 w = -16..-13 与 +13..+16，带中部/两侧过道阶梯）
		BlockState redSeat = Blocks.RED_CONCRETE.getDefaultState();
		BlockState blueSeat = Blocks.BLUE_CONCRETE.getDefaultState();
		BlockState stairSeatBase = Blocks.POLISHED_ANDESITE_STAIRS.getDefaultState();
		BlockState aisleStep = Blocks.SMOOTH_QUARTZ_STAIRS.getDefaultState();
		for (int d = 10; d <= 38; d++) {
			boolean isAisle = (d == 17 || d == 24 || d == 31);
			for (int sideSign : new int[]{-1, 1}) {
				Direction faceCourt = sideSign < 0 ? right : right.getOpposite();
				for (int tier = 0; tier < 4; tier++) {
					int wStand = sideSign * (13 + tier);
					int topY = 1 + tier;
					for (int fy = 1; fy < topY; fy++) {
						setFast(world, offset(base, forward, right, d, wStand, fy), foundation);
					}
					if (isAisle) {
						setFast(world, offset(base, forward, right, d, wStand, topY),
								aisleStep.with(StairsBlock.FACING, faceCourt.getOpposite()));
					} else {
						BlockState seatMat = (d % 4 < 2) ? stairSeatBase.with(StairsBlock.FACING, faceCourt)
								: ((sideSign < 0 ? redSeat : blueSeat));
						setFast(world, offset(base, forward, right, d, wStand, topY), seatMat);
					}
				}
				// 看台护栏（第 4 层后沿与前后两端的台阶端墙）
				if (d == 10 || d == 38) {
					setFast(world, offset(base, forward, right, d, sideSign * 13, 2), Blocks.IRON_BARS.getDefaultState());
					setFast(world, offset(base, forward, right, d, sideSign * 14, 3), Blocks.IRON_BARS.getDefaultState());
					setFast(world, offset(base, forward, right, d, sideSign * 15, 4), Blocks.IRON_BARS.getDefaultState());
					setFast(world, offset(base, forward, right, d, sideSign * 16, 5), Blocks.IRON_BARS.getDefaultState());
				}
			}
		}

		// 7. 裁判高椅（左侧中线 w=-11, d=24）、发球裁判席（右侧中线 w=+11, d=24）及 21 分制记分牌（w=+11, d=21）
		setFast(world, offset(base, forward, right, CENTER_DEPTH, -11, 1), Blocks.DARK_OAK_FENCE.getDefaultState());
		setFast(world, offset(base, forward, right, CENTER_DEPTH, -11, 2), Blocks.SMOOTH_QUARTZ.getDefaultState());
		setFast(world, offset(base, forward, right, CENTER_DEPTH, -11, 3),
				Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, right));
		setFast(world, offset(base, forward, right, CENTER_DEPTH, -12, 1),
				Blocks.LADDER.getDefaultState().with(LadderBlock.FACING, right.getOpposite()));
		setFast(world, offset(base, forward, right, CENTER_DEPTH, -12, 2),
				Blocks.LADDER.getDefaultState().with(LadderBlock.FACING, right.getOpposite()));

		setFast(world, offset(base, forward, right, CENTER_DEPTH, 11, 1),
				Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, right.getOpposite()));

		BlockPos boardStand = offset(base, forward, right, CENTER_DEPTH - 3, 11, 1);
		setFast(world, boardStand, Blocks.SMOOTH_QUARTZ.getDefaultState());
		BlockPos boardPos = boardStand.up();
		world.setBlockState(boardPos, ModBlocks.SCOREBOARD.getDefaultState()
				.with(ScoreboardBlock.FACING, right.getOpposite()), Block.NOTIFY_ALL);
		BlockEntity boardBe = world.getBlockEntity(boardPos);
		if (boardBe instanceof ScoreboardBlockEntity) {
			((ScoreboardBlockEntity) boardBe).configureForBadminton();
		}

		// 8. 球员休息席、教练席与球场绿化盆栽（全置于 |w|=11..12 边侧与入口大厅）
		for (int benchStart : new int[]{14, 31}) {
			for (int sideSign : new int[]{-1, 1}) {
				Direction faceCourt = sideSign < 0 ? right : right.getOpposite();
				for (int bd = 0; bd <= 2; bd++) {
					setFast(world, offset(base, forward, right, benchStart + bd, sideSign * 12, 1),
							Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, faceCourt));
				}
				// 教练席
				setFast(world, offset(base, forward, right, benchStart + 3, sideSign * 12, 1),
						Blocks.DARK_OAK_STAIRS.getDefaultState().with(StairsBlock.FACING, faceCourt));
			}
		}
		// 绿化盆栽（门厅内角与后场外角）
		for (int dPlant : new int[]{3, 44}) {
			for (int wPlant : new int[]{-11, 11}) {
				setFast(world, offset(base, forward, right, dPlant, wPlant, 1), Blocks.CHISELED_STONE_BRICKS.getDefaultState());
				setFast(world, offset(base, forward, right, dPlant, wPlant, 2), Blocks.AZALEA_LEAVES.getDefaultState());
				setFast(world, offset(base, forward, right, dPlant, wPlant, 3), Blocks.FLOWERING_AZALEA_LEAVES.getDefaultState());
			}
		}

		// 9. 入口双侧补给箱 & 场边选手装备箱（水瓶/白色毛巾羊毛/球拍/女仆拍/羽毛球/图鉴）
		for (int wChest : new int[]{-5, 5}) {
			BlockPos cp = offset(base, forward, right, 3, wChest, 1);
			world.setBlockState(cp, Blocks.CHEST.getDefaultState().with(ChestBlock.FACING, forward), Block.NOTIFY_ALL);
			BlockEntity be = world.getBlockEntity(cp);
			if (be instanceof ChestBlockEntity) {
				ChestBlockEntity chest = (ChestBlockEntity) be;
				chest.setStack(0, new ItemStack(ModItems.BADMINTON_RACKET, 2));
				chest.setStack(1, BadmintonRacketItem.dyedStack(0x10B981));
				chest.setStack(2, BadmintonRacketItem.dyedStack(0xF59E0B));
				chest.setStack(3, new ItemStack(ModItems.MAID_BADMINTON_RACKET, 4));
				chest.setStack(4, new ItemStack(ModItems.SHUTTLECOCK, 16));
				chest.setStack(5, new ItemStack(ModItems.PINGPONG_GUIDEBOOK));
			}
		}
		for (int sideIdx = 0; sideIdx < 2; sideIdx++) {
			int wSide = sideIdx == 0 ? -12 : 12;
			int dSide = sideIdx == 0 ? 13 : 35;
			BlockPos benchChest = offset(base, forward, right, dSide, wSide, 1);
			world.setBlockState(benchChest, Blocks.CHEST.getDefaultState()
					.with(ChestBlock.FACING, wSide < 0 ? right : right.getOpposite()), Block.NOTIFY_ALL);
			BlockEntity be = world.getBlockEntity(benchChest);
			if (be instanceof ChestBlockEntity) {
				ChestBlockEntity chest = (ChestBlockEntity) be;
				chest.setStack(0, new ItemStack(Items.WHITE_WOOL, 4));
				chest.setStack(1, new ItemStack(Items.GLASS_BOTTLE, 4));
				chest.setStack(2, new ItemStack(ModItems.SHUTTLECOCK, 12));
				chest.setStack(3, new ItemStack(ModItems.MAID_BADMINTON_RACKET, 2));
			}
		}
	}

	private static BlockPos offset(BlockPos base, Direction forward, Direction right, int d, int w, int y) {
		return base.offset(forward, d).offset(right, w).up(y);
	}

	private static void setFast(ServerWorld world, BlockPos pos, BlockState state) {
		world.setBlockState(pos, state, Block.NOTIFY_LISTENERS);
	}
}
