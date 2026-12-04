package com.whale.ballsports.sport.pingpong.item;


import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.sport.pingpong.block.GiantPingPongTableBlock;
import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.core.match.ScoreboardBlock;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.core.util.BallSportsAdvancements;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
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
 * 巨型乒乓球馆建造核心（65 宽 × 87 长 × 28 高）：
 * 内置 19×31 镂空薄台面巨型乒乓球台与 0.90 格球网、发光 PVC 赛事地胶、
 * 左右各 20+ 格、端线后各 25+ 格充裕飞奔缓冲区、28 格挑高广角天窗顶棚、预设「无规则模式」记分牌与补给箱。
 */
public class GiantPingPongHallBuilderItem extends Item {

	public static final int HALF_WIDTH = 32;
	public static final int DEPTH = 87;
	public static final int HEIGHT = 28;
	public static final int CENTER_DEPTH = 44;

	public GiantPingPongHallBuilderItem(Settings settings) {
		super(settings);
	}

	@Override
	public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
		tooltip.add(Text.translatable("item.ballsports.giant_pingpong_hall_builder.tip1").formatted(Formatting.GOLD));
		tooltip.add(Text.translatable("item.ballsports.giant_pingpong_hall_builder.tip2").formatted(Formatting.GRAY));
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

		buildGiantHall(serverWorld, base, forward, right);

		serverWorld.playSound(null, user.getX(), user.getY(), user.getZ(),
				SoundEvents.BLOCK_ANVIL_USE, SoundCategory.BLOCKS, 1.0F, 0.90F);
		serverWorld.playSound(null, user.getX(), user.getY(), user.getZ(),
				SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.PLAYERS, 0.90F, 1.15F);
		BlockPos center = offset(base, forward, right, CENTER_DEPTH, 0, 3);
		serverWorld.spawnParticles(ParticleTypes.HAPPY_VILLAGER,
				center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5,
				96, 14.0, 3.0, 14.0, 0.05);

		if (user instanceof ServerPlayerEntity) {
			BallSportsAdvancements.grant((ServerPlayerEntity) user, "build_hall");
			user.sendMessage(Text.translatable("message.ballsports.giant_hall_built").formatted(Formatting.GREEN), true);
		}
		if (!user.getAbilities().creativeMode) {
			stack.decrement(1);
		}
		user.getItemCooldownManager().set(this, 20);
		return TypedActionResult.success(stack);
	}

	private static void buildGiantHall(ServerWorld world, BlockPos base, Direction forward, Direction right) {
		BlockState air = Blocks.AIR.getDefaultState();
		BlockState baseStone = Blocks.STONE_BRICKS.getDefaultState();
		BlockState blueFloor = ModBlocks.BLUE_COURT_FLOOR.getDefaultState();
		BlockState cyanFloor = ModBlocks.CYAN_COURT_FLOOR.getDefaultState();
		BlockState whiteFloor = ModBlocks.WHITE_COURT_FLOOR.getDefaultState();
		BlockState orangeFloor = ModBlocks.ORANGE_COURT_FLOOR.getDefaultState();
		BlockState wallLower = Blocks.SMOOTH_QUARTZ.getDefaultState();
		BlockState wallUpper = Blocks.LIGHT_BLUE_STAINED_GLASS.getDefaultState();
		BlockState pillar = Blocks.GRAY_CONCRETE.getDefaultState();
		BlockState barrier = Blocks.BLUE_WOOL.getDefaultState();
		BlockState roofGlass = Blocks.GLASS.getDefaultState();
		BlockState roofBeam = Blocks.QUARTZ_PILLAR.getDefaultState();
		BlockState roofLight = Blocks.SEA_LANTERN.getDefaultState();

		// 1. 地基、发光赛事地胶、内部挑空、外墙幕墙与 28 格高全透天窗顶棚（全程使用 NOTIFY_LISTENERS 避免级联卡顿）
		for (int d = 1; d <= DEPTH; d++) {
			boolean isFront = d == 1;
			boolean isBack = d == DEPTH;
			for (int w = -HALF_WIDTH; w <= HALF_WIDTH; w++) {
				boolean isSide = Math.abs(w) == HALF_WIDTH;

				setFast(world, offset(base, forward, right, d, w, -1), baseStone);

				boolean inArena = d >= 4 && d <= DEPTH - 3 && Math.abs(w) <= 29;
				boolean arenaBorder = inArena && (d == 4 || d == DEPTH - 3 || Math.abs(w) == 29);
				boolean underTable = d >= (CENTER_DEPTH - 15) && d <= (CENTER_DEPTH + 15) && Math.abs(w) <= 9;
				boolean outerTrim = d == 2 || d == DEPTH - 1 || Math.abs(w) == HALF_WIDTH - 1;

				BlockState floorState;
				if (arenaBorder) {
					floorState = whiteFloor;
				} else if (underTable) {
					floorState = cyanFloor;
				} else if (inArena) {
					floorState = blueFloor;
				} else if (outerTrim) {
					floorState = orangeFloor;
				} else {
					floorState = Blocks.DARK_OAK_PLANKS.getDefaultState();
				}
				setFast(world, offset(base, forward, right, d, w, 0), floorState);

				for (int y = 1; y < HEIGHT; y++) {
					setFast(world, offset(base, forward, right, d, w, y), air);
				}

				// 吸能低弹围挡（赛场边界外圈，入口通道预留）
				boolean barrierRing = (d == 3 || d == DEPTH - 2) && Math.abs(w) <= 30
						|| Math.abs(w) == 30 && d >= 3 && d <= DEPTH - 2;
				boolean entranceGap = d == 3 && Math.abs(w) <= 4;
				if (barrierRing && !entranceGap) {
					setFast(world, offset(base, forward, right, d, w, 1), barrier);
				}

				// 四周幕墙与隔柱
				if (isFront || isBack || isSide) {
					boolean entrance = isFront && Math.abs(w) <= 4;
					boolean cornerOrPost = (isFront || isBack) && (Math.abs(w) == HALF_WIDTH || Math.abs(w) % 16 == 0)
							|| isSide && (d == 1 || d == DEPTH || (d - 1) % 14 == 0);
					for (int y = 1; y < HEIGHT; y++) {
						if (entrance && y <= 6) {
							continue;
						}
						BlockState ws = cornerOrPost ? pillar : (y <= 4 || y >= HEIGHT - 2 ? wallLower : wallUpper);
						setFast(world, offset(base, forward, right, d, w, y), ws);
					}
				}

				// 28 格挑高天窗与均布照明条带（高空航拍无遮挡）
				boolean beamLine = isFront || isBack || isSide || d == 15 || d == 29 || d == 44 || d == 59 || d == 73 || Math.abs(w) == 16;
				boolean lightStrip = !isFront && !isBack && !isSide
						&& ((d == 10 || d == 22 || d == 36 || d == 52 || d == 66 || d == 78) && Math.abs(w) <= 27
						|| (Math.abs(w) == 22 && d >= 8 && d <= 80 && d % 6 == 0));
				BlockState roofState = lightStrip ? roofLight : (beamLine ? roofBeam : roofGlass);
				setFast(world, offset(base, forward, right, d, w, HEIGHT), roofState);
			}
		}

		// 2. 入口迎宾踏板
		for (int w = -4; w <= 4; w++) {
			setFast(world, offset(base, forward, right, 0, w, 0), Blocks.SMOOTH_QUARTZ.getDefaultState());
		}

		// 3. 中央 19×31 巨型乒乓球台 + 0.90 格球网（d=29..59, w=-9..9）
		boolean alongX = forward.getAxis() == Direction.Axis.X;
		BlockPos tableCorePos = offset(base, forward, right, CENTER_DEPTH, 0, 1);
		GiantPingPongTableBlock.placeWholeTable(world, tableCorePos, alongX, Block.NOTIFY_LISTENERS);

		// 4. 场边预设「无规则大乱斗」记分牌（置于中线旁 w=16，远离跑动区且高空可见）
		BlockPos boardStand = offset(base, forward, right, CENTER_DEPTH, 16, 1);
		setFast(world, boardStand, Blocks.SMOOTH_QUARTZ.getDefaultState());
		BlockPos boardPos = boardStand.up();
		world.setBlockState(boardPos, ModBlocks.SCOREBOARD.getDefaultState()
				.with(ScoreboardBlock.FACING, right.getOpposite()), Block.NOTIFY_ALL);
		BlockEntity boardBe = world.getBlockEntity(boardPos);
		if (boardBe instanceof ScoreboardBlockEntity) {
			((ScoreboardBlockEntity) boardBe).switchToNoRulesMode(11);
		}

		// 5. 入口两侧大型球拍/球补给箱
		for (int wChest : new int[]{-8, -5, 5, 8}) {
			BlockPos cp = offset(base, forward, right, 2, wChest, 1);
			world.setBlockState(cp, Blocks.CHEST.getDefaultState().with(ChestBlock.FACING, forward), Block.NOTIFY_ALL);
			BlockEntity be = world.getBlockEntity(cp);
			if (be instanceof ChestBlockEntity) {
				ChestBlockEntity chest = (ChestBlockEntity) be;
				chest.setStack(0, new ItemStack(ModItems.GIANT_MAID_PINGPONG_PADDLE, 4));
				chest.setStack(1, new ItemStack(ModItems.MAID_PINGPONG_PADDLE, 4));
				chest.setStack(2, PingPongPaddleItem.dyedStack(0xB22222));
				chest.setStack(3, PingPongPaddleItem.dyedStack(0x2563EB));
				chest.setStack(4, new ItemStack(ModItems.PINGPONG_BALL, 16));
				chest.setStack(5, new ItemStack(ModItems.PINGPONG_GUIDEBOOK));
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
