package com.whale.ballsports.sport.pingpong.item;


import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.sport.pingpong.block.PingPongTableBlock;
import com.whale.ballsports.core.match.ScoreboardBlock;
import com.whale.ballsports.core.util.BallSportsAdvancements;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.EndRodBlock;
import net.minecraft.block.LanternBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.LecternBlock;
import net.minecraft.block.LeveledCauldronBlock;
import net.minecraft.block.PillarBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.WallBannerBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.enums.SlabType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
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
 * 快速生成大型赛事级室内乒乓球馆结构的便捷建造道具（31×37×12）：
 * 台前/台后留足 10+ 格远台跑动空间、台侧 9 格宽阔赛事蓝胶区、12 格高挑天窗穹顶、
 * 三层阶梯观众看台、裁判高椅与记分台、入口水吧休息区、战术讲台、领奖台荣誉墙与多色球拍装备箱。
 */
public class PingPongHallBuilderItem extends Item {

	private static final int HALF_WIDTH = 15;
	private static final int DEPTH = 37;
	private static final int HEIGHT = 12;
	private static final int CENTER_DEPTH = 19;

	public PingPongHallBuilderItem(Settings settings) {
		super(settings);
	}

	@Override
	public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
		tooltip.add(Text.translatable("item.ballsports.pingpong_hall_builder.tip1").formatted(Formatting.AQUA));
		tooltip.add(Text.translatable("item.ballsports.pingpong_hall_builder.tip2").formatted(Formatting.GRAY));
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

		buildHall(serverWorld, base, forward, right);

		serverWorld.playSound(null, user.getX(), user.getY(), user.getZ(),
				SoundEvents.BLOCK_ANVIL_USE, SoundCategory.BLOCKS, 0.85F, 1.08F);
		serverWorld.playSound(null, user.getX(), user.getY(), user.getZ(),
				SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.PLAYERS, 0.75F, 1.25F);
		BlockPos center = offset(base, forward, right, CENTER_DEPTH, 0, 2);
		serverWorld.spawnParticles(ParticleTypes.HAPPY_VILLAGER,
				center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5,
				64, 9.0, 2.5, 9.0, 0.05);

		if (user instanceof ServerPlayerEntity) {
			BallSportsAdvancements.grant((ServerPlayerEntity) user, "build_hall");
			user.sendMessage(Text.translatable("message.ballsports.hall_built").formatted(Formatting.GREEN), true);
		}
		if (!user.getAbilities().creativeMode) {
			stack.decrement(1);
		}
		user.getItemCooldownManager().set(this, 20);
		return TypedActionResult.success(stack);
	}

	private static void buildHall(ServerWorld world, BlockPos base, Direction forward, Direction right) {
		BlockPos tableCenterBlock = offset(base, forward, right, CENTER_DEPTH, 0, 1);

		// 1. 地基、宽阔分层场地地胶、围墙玻璃幕墙与挑高穹顶
		for (int d = 1; d <= DEPTH; d++) {
			for (int w = -HALF_WIDTH; w <= HALF_WIDTH; w++) {
				set(world, offset(base, forward, right, d, w, -1), Blocks.STONE_BRICKS.getDefaultState());

				// 主赛区（21×25：w∈[-10,10], d∈[7,31]）让台前/台后各有 10 格、左右各 9 格充裕跑动区
				boolean inArena = d >= 7 && d <= 31 && Math.abs(w) <= 10;
				boolean arenaBorder = inArena && (d == 7 || d == 31 || Math.abs(w) == 10);
				boolean underTable = d >= 16 && d <= 22 && Math.abs(w) <= 2;
				boolean outerTrim = d == 2 || d == DEPTH - 1 || Math.abs(w) == HALF_WIDTH - 1;

				BlockState floorState;
				if (arenaBorder) {
					floorState = ModBlocks.WHITE_COURT_FLOOR.getDefaultState();
				} else if (underTable) {
					floorState = ModBlocks.CYAN_COURT_FLOOR.getDefaultState();
				} else if (inArena) {
					floorState = ModBlocks.BLUE_COURT_FLOOR.getDefaultState();
				} else if (outerTrim) {
					floorState = ModBlocks.ORANGE_COURT_FLOOR.getDefaultState();
				} else {
					floorState = Blocks.OAK_PLANKS.getDefaultState();
				}
				set(world, offset(base, forward, right, d, w, 0), floorState);

				for (int y = 1; y <= HEIGHT - 1; y++) {
					set(world, offset(base, forward, right, d, w, y), Blocks.AIR.getDefaultState());
				}

				boolean isFront = d == 1;
				boolean isBack = d == DEPTH;
				boolean isSide = Math.abs(w) == HALF_WIDTH;
				if (isFront || isBack || isSide) {
					boolean isEntrance = isFront && Math.abs(w) <= 2;
					boolean isSidePillar = isSide && (d == 1 || d == 7 || d == 13 || d == 19 || d == 25 || d == 31 || d == DEPTH);
					boolean isEndPillar = (isFront || isBack) && (Math.abs(w) == 4 || Math.abs(w) == 9 || Math.abs(w) == HALF_WIDTH);

					for (int y = 1; y <= 8; y++) {
						if (isEntrance && y <= 4) {
							continue;
						}
						BlockState wall;
						if (isSidePillar || isEndPillar) {
							wall = Blocks.QUARTZ_PILLAR.getDefaultState().with(PillarBlock.AXIS, Direction.Axis.Y);
						} else if (y == 8) {
							wall = Blocks.SMOOTH_QUARTZ.getDefaultState();
						} else if (y <= 2) {
							wall = (y == 1) ? Blocks.DEEPSLATE_BRICKS.getDefaultState() : Blocks.BLUE_TERRACOTTA.getDefaultState();
						} else if ((isSide || isFront) && y <= 7 && Math.abs(w) != 0) {
							wall = Blocks.LIGHT_BLUE_STAINED_GLASS.getDefaultState();
						} else if (isBack && y == 7) {
							wall = Blocks.CHISELED_QUARTZ_BLOCK.getDefaultState();
						} else {
							wall = Blocks.SMOOTH_QUARTZ.getDefaultState();
						}
						set(world, offset(base, forward, right, d, w, y), wall);
					}
				}

				// 屋顶（主屋面 y=9，台阶收分 y=10~11，中央 11×23 挑高白色混凝土穹顶 y=12）
				boolean outerVault = Math.abs(w) <= 7 && d >= 6 && d <= 32;
				boolean innerSkylight = Math.abs(w) <= 4 && d >= 8 && d <= 30;
				if (!outerVault) {
					boolean rimSpotlight = (Math.abs(w) == 9 && (d == 7 || d == 13 || d == 19 || d == 25 || d == 31));
					set(world, offset(base, forward, right, d, w, 9),
							rimSpotlight ? Blocks.SEA_LANTERN.getDefaultState() : Blocks.WHITE_CONCRETE.getDefaultState());
				} else if (!innerSkylight) {
					set(world, offset(base, forward, right, d, w, 10), Blocks.WHITE_CONCRETE.getDefaultState());
					if (Math.abs(w) == 7 || d == 6 || d == 32) {
						set(world, offset(base, forward, right, d, w, 10), Blocks.SMOOTH_QUARTZ.getDefaultState());
					}
					if (Math.abs(w) == 5 && (d == 9 || d == 19 || d == 29)) {
						set(world, offset(base, forward, right, d, w, 10), Blocks.SEA_LANTERN.getDefaultState());
					}
				} else {
					if (Math.abs(w) == 4 || d == 8 || d == 30) {
						set(world, offset(base, forward, right, d, w, 11), Blocks.SMOOTH_QUARTZ.getDefaultState());
					}
					boolean lampNode = (Math.abs(w) == 0 || Math.abs(w) == 3) && (d == 11 || d == 19 || d == 27);
					set(world, offset(base, forward, right, d, w, 12),
							lampNode ? Blocks.SEA_LANTERN.getDefaultState() : Blocks.WHITE_CONCRETE.getDefaultState());
				}
			}
		}

		// 2. 赛场高空对称赛事聚光吊灯（留足挑高，完全不挡拉高吊球）
		for (int wLamp : new int[]{-3, 3}) {
			for (int dLamp : new int[]{11, 19, 27}) {
				set(world, offset(base, forward, right, dLamp, wLamp, 11),
						Blocks.END_ROD.getDefaultState().with(EndRodBlock.FACING, Direction.DOWN));
				set(world, offset(base, forward, right, dLamp, wLamp, 10), Blocks.SEA_LANTERN.getDefaultState());
			}
		}

		// 3. 正门大堂迎宾红毯大道与入口台阶灯柱
		for (int dCarpet = 1; dCarpet <= 6; dCarpet++) {
			for (int wCarpet = -2; wCarpet <= 2; wCarpet++) {
				set(world, offset(base, forward, right, dCarpet, wCarpet, 1), Blocks.RED_CARPET.getDefaultState());
			}
		}
		for (int wStep = -2; wStep <= 2; wStep++) {
			set(world, offset(base, forward, right, 0, wStep, 0),
					Blocks.STONE_BRICK_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
		}
		set(world, offset(base, forward, right, 0, -3, 4), Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, false));
		set(world, offset(base, forward, right, 0, 3, 4), Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, false));

		// 4. 入口左侧：运动补水休息吧台区（吧台 + 水桶 + 酿造饮料机 + 花盆 + 高脚凳）
		BlockState barCounter = Blocks.DARK_OAK_STAIRS.getDefaultState().with(StairsBlock.FACING, forward);
		for (int wBar = -12; wBar <= -7; wBar++) {
			set(world, offset(base, forward, right, 2, wBar, 1), barCounter);
		}
		set(world, offset(base, forward, right, 2, -12, 2),
				Blocks.WATER_CAULDRON.getDefaultState().with(LeveledCauldronBlock.LEVEL, 3));
		set(world, offset(base, forward, right, 2, -10, 2), Blocks.BREWING_STAND.getDefaultState());
		set(world, offset(base, forward, right, 2, -8, 2), Blocks.POTTED_OXEYE_DAISY.getDefaultState());
		for (int wStool : new int[]{-11, -9, -7}) {
			set(world, offset(base, forward, right, 4, wStool, 1), Blocks.OAK_FENCE.getDefaultState());
			set(world, offset(base, forward, right, 4, wStool, 2), Blocks.DARK_OAK_PRESSURE_PLATE.getDefaultState());
		}

		// 5. 入口右侧：教练战术讲台 + 多色球拍/女仆球拍双列装备箱
		set(world, offset(base, forward, right, 4, 8, 1),
				Blocks.LECTERN.getDefaultState().with(LecternBlock.FACING, forward.getOpposite()));
		set(world, offset(base, forward, right, 4, 11, 1),
				Blocks.LECTERN.getDefaultState().with(LecternBlock.FACING, forward.getOpposite()));
		for (int[] chestSpec : new int[][]{{2, -5, 0}, {2, 5, 1}, {2, 8, 1}, {2, 11, 1}}) {
			BlockPos cp = offset(base, forward, right, chestSpec[0], chestSpec[1], 1);
			set(world, cp, Blocks.CHEST.getDefaultState().with(ChestBlock.FACING, forward));
			fillEquipmentChest(world, cp, chestSpec[2] != 0);
		}

		// 6. 两侧三层阶梯大型观众看台（w=±12, ±13, ±14，共 3 排 69 个座位，前排设石英矮护栏）
		BlockState leftSeat = Blocks.OAK_STAIRS.getDefaultState().with(StairsBlock.FACING, right.getOpposite());
		BlockState rightSeat = Blocks.OAK_STAIRS.getDefaultState().with(StairsBlock.FACING, right);
		for (int dSeat = 8; dSeat <= 30; dSeat++) {
			set(world, offset(base, forward, right, dSeat, -12, 1), leftSeat);
			set(world, offset(base, forward, right, dSeat, -13, 1), Blocks.DARK_OAK_PLANKS.getDefaultState());
			set(world, offset(base, forward, right, dSeat, -13, 2), leftSeat);
			set(world, offset(base, forward, right, dSeat, -14, 1), Blocks.DARK_OAK_PLANKS.getDefaultState());
			set(world, offset(base, forward, right, dSeat, -14, 2), Blocks.DARK_OAK_PLANKS.getDefaultState());
			set(world, offset(base, forward, right, dSeat, -14, 3), leftSeat);

			set(world, offset(base, forward, right, dSeat, 12, 1), rightSeat);
			set(world, offset(base, forward, right, dSeat, 13, 1), Blocks.DARK_OAK_PLANKS.getDefaultState());
			set(world, offset(base, forward, right, dSeat, 13, 2), rightSeat);
			set(world, offset(base, forward, right, dSeat, 14, 1), Blocks.DARK_OAK_PLANKS.getDefaultState());
			set(world, offset(base, forward, right, dSeat, 14, 2), Blocks.DARK_OAK_PLANKS.getDefaultState());
			set(world, offset(base, forward, right, dSeat, 14, 3), rightSeat);
		}
		for (int dPost : new int[]{8, 13, 19, 25, 30}) {
			set(world, offset(base, forward, right, dPost, -11, 1), Blocks.OAK_FENCE.getDefaultState());
			set(world, offset(base, forward, right, dPost, 11, 1), Blocks.OAK_FENCE.getDefaultState());
		}

		// 7. 远端冠军领奖台 & 荣誉墙（位于 d=34..36，离球台端线足足 13 格外，丝毫不挡远台跑位）
		for (int wStage = -5; wStage <= 5; wStage++) {
			set(world, offset(base, forward, right, 35, wStage, 1),
					Blocks.SMOOTH_QUARTZ_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM));
		}
		// 冠亚季军领奖台（中金 2 格高，左银、右铜）
		set(world, offset(base, forward, right, 35, 0, 1), Blocks.CHISELED_QUARTZ_BLOCK.getDefaultState());
		set(world, offset(base, forward, right, 35, 0, 2), Blocks.GOLD_BLOCK.getDefaultState());
		set(world, offset(base, forward, right, 35, 0, 3), Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, false));
		set(world, offset(base, forward, right, 35, -2, 1), Blocks.IRON_BLOCK.getDefaultState());
		set(world, offset(base, forward, right, 35, 2, 1), Blocks.COPPER_BLOCK.getDefaultState());
		set(world, offset(base, forward, right, 35, -4, 2), Blocks.POTTED_AZALEA_BUSH.getDefaultState());
		set(world, offset(base, forward, right, 35, 4, 2), Blocks.POTTED_FLOWERING_AZALEA_BUSH.getDefaultState());
		// 荣誉墙红/蓝/青锦旗
		set(world, offset(base, forward, right, DEPTH - 1, -3, 4),
				Blocks.RED_WALL_BANNER.getDefaultState().with(WallBannerBlock.FACING, forward.getOpposite()));
		set(world, offset(base, forward, right, DEPTH - 1, 0, 5),
				Blocks.CYAN_WALL_BANNER.getDefaultState().with(WallBannerBlock.FACING, forward.getOpposite()));
		set(world, offset(base, forward, right, DEPTH - 1, 3, 4),
				Blocks.BLUE_WALL_BANNER.getDefaultState().with(WallBannerBlock.FACING, forward.getOpposite()));

		// 8. 四角室内景观树与绿植花坛
		BlockState persistentLeaves = Blocks.FLOWERING_AZALEA_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true);
		for (int[] corner : new int[][]{{2, -14}, {2, 14}, {35, -14}, {35, 14}}) {
			set(world, offset(base, forward, right, corner[0], corner[1], 1), Blocks.COMPOSTER.getDefaultState());
			set(world, offset(base, forward, right, corner[0], corner[1], 2), Blocks.OAK_FENCE.getDefaultState());
			set(world, offset(base, forward, right, corner[0], corner[1], 3), persistentLeaves);
		}

		// 9. 中央标准 3×5 乒乓球台（处于宽阔赛场正中心）
		boolean alongX = forward.getAxis() == Direction.Axis.X;
		BlockPos tableOrigin = alongX ? tableCenterBlock.add(-2, 0, -1) : tableCenterBlock.add(-1, 0, -2);
		for (int u = 0; u < PingPongTableBlock.LENGTH; u++) {
			for (int v = 0; v < PingPongTableBlock.WIDTH; v++) {
				BlockPos tp = PingPongTableBlock.posFor(tableOrigin, alongX, u, v);
				set(world, tp, ModBlocks.PINGPONG_TABLE.getDefaultState()
						.with(PingPongTableBlock.ALONG_X, alongX)
						.with(PingPongTableBlock.U, u)
						.with(PingPongTableBlock.V, v));
			}
		}

		// 10. 场边记分牌裁判席 & 供球休息区（外移至 w=±8 边外侧，保持球台周边 6 格以上净空）
		BlockPos boardStand = offset(base, forward, right, CENTER_DEPTH, 8, 1);
		set(world, boardStand, Blocks.SMOOTH_QUARTZ.getDefaultState());
		set(world, boardStand.up(), ModBlocks.SCOREBOARD.getDefaultState().with(ScoreboardBlock.FACING, right.getOpposite()));
		BlockPos refChair = offset(base, forward, right, CENTER_DEPTH + 1, 9, 1);
		set(world, refChair, Blocks.OAK_FENCE.getDefaultState());
		set(world, refChair.up(), Blocks.RED_WOOL.getDefaultState());

		set(world, offset(base, forward, right, CENTER_DEPTH, -8, 1),
				Blocks.BARREL.getDefaultState().with(BarrelBlock.FACING, Direction.UP));
		set(world, offset(base, forward, right, CENTER_DEPTH - 2, -9, 1),
				Blocks.SPRUCE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM));
		set(world, offset(base, forward, right, CENTER_DEPTH + 2, -9, 1),
				Blocks.SPRUCE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM));
	}

	private static void fillEquipmentChest(ServerWorld world, BlockPos pos, boolean includeMaidGear) {
		BlockEntity be = world.getBlockEntity(pos);
		if (!(be instanceof ChestBlockEntity)) {
			return;
		}
		ChestBlockEntity chest = (ChestBlockEntity) be;
		chest.setStack(0, PingPongPaddleItem.dyedStack(0xB22222));
		chest.setStack(1, PingPongPaddleItem.dyedStack(0x2563EB));
		chest.setStack(2, PingPongPaddleItem.dyedStack(0x16A34A));
		chest.setStack(3, PingPongPaddleItem.dyedStack(0xF59E0B));
		chest.setStack(4, new ItemStack(ModItems.PINGPONG_BALL, 16));
		chest.setStack(9, new ItemStack(ModItems.PINGPONG_GUIDEBOOK));
		if (includeMaidGear) {
			chest.setStack(5, new ItemStack(ModItems.MAID_PINGPONG_PADDLE));
			chest.setStack(6, PingPongPaddleItem.dyedStack(0x9333EA));
			chest.setStack(7, PingPongPaddleItem.dyedStack(0xEC4899));
			chest.setStack(8, PingPongPaddleItem.dyedStack(0x06B6D4));
		}
	}

	private static BlockPos offset(BlockPos base, Direction forward, Direction right, int d, int w, int y) {
		return base.offset(forward, d).offset(right, w).up(y);
	}

	private static void set(ServerWorld world, BlockPos pos, BlockState state) {
		world.setBlockState(pos, state, Block.NOTIFY_ALL);
	}
}
