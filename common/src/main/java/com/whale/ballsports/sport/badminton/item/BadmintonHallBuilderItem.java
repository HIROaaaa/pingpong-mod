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
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.client.item.TooltipContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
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
 * 羽毛球馆一键建造核心（29 宽 × 41 长 × 22 高室内标准球馆）：
 * - 含真实 13×25 绿地白线标准羽毛球场与 1.80 格高镂空球网；
 * - 挑高 22 格玻璃天窗与均匀海晶灯照明带，高远球/挑高球绝不撞顶；
 * - 预设羽毛球 21 分制记分牌与羽毛球拍/女仆球拍/羽毛球补给箱。
 */
public class BadmintonHallBuilderItem extends Item {

	public static final int HALF_WIDTH = 14;
	public static final int DEPTH = 41;
	public static final int HEIGHT = 22;
	public static final int CENTER_DEPTH = 21;

	public BadmintonHallBuilderItem(Settings settings) {
		super(settings);
	}

	@Override
	public void appendTooltip(ItemStack stack, World world, List<Text> tooltip, TooltipContext context) {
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
		BlockState baseStone = Blocks.STONE_BRICKS.getDefaultState();
		BlockState greenFloor = ModBlocks.GREEN_COURT_FLOOR.getDefaultState();
		BlockState whiteFloor = ModBlocks.WHITE_COURT_FLOOR.getDefaultState();
		BlockState blueFloor = ModBlocks.BLUE_COURT_FLOOR.getDefaultState();
		BlockState wallLower = Blocks.SMOOTH_QUARTZ.getDefaultState();
		BlockState wallUpper = Blocks.CYAN_STAINED_GLASS.getDefaultState();
		BlockState pillar = Blocks.GRAY_CONCRETE.getDefaultState();
		BlockState roofGlass = Blocks.GLASS.getDefaultState();
		BlockState roofBeam = Blocks.QUARTZ_PILLAR.getDefaultState();
		BlockState roofLight = Blocks.SEA_LANTERN.getDefaultState();

		for (int d = 1; d <= DEPTH; d++) {
			boolean isFront = d == 1;
			boolean isBack = d == DEPTH;
			for (int w = -HALF_WIDTH; w <= HALF_WIDTH; w++) {
				boolean isSide = Math.abs(w) == HALF_WIDTH;

				setFast(world, offset(base, forward, right, d, w, -1), baseStone);

				boolean inRunOff = d >= 4 && d <= DEPTH - 3 && Math.abs(w) <= 10;
				boolean runOffBorder = inRunOff && (d == 4 || d == DEPTH - 3 || Math.abs(w) == 10);
				boolean outerWalk = d == 2 || d == DEPTH - 1 || Math.abs(w) == HALF_WIDTH - 1;
				BlockState floorState;
				if (runOffBorder) {
					floorState = whiteFloor;
				} else if (inRunOff) {
					floorState = greenFloor;
				} else if (outerWalk) {
					floorState = blueFloor;
				} else {
					floorState = Blocks.SPRUCE_PLANKS.getDefaultState();
				}
				setFast(world, offset(base, forward, right, d, w, 0), floorState);

				for (int y = 1; y < HEIGHT; y++) {
					setFast(world, offset(base, forward, right, d, w, y), air);
				}

				if (isFront || isBack || isSide) {
					boolean entrance = isFront && Math.abs(w) <= 2;
					boolean cornerOrPost = (isFront || isBack) && (Math.abs(w) == HALF_WIDTH || Math.abs(w) % 7 == 0)
							|| isSide && (d == 1 || d == DEPTH || (d - 1) % 8 == 0);
					for (int y = 1; y < HEIGHT; y++) {
						if (entrance && y <= 4) {
							continue;
						}
						BlockState ws = cornerOrPost ? pillar : (y <= 3 || y >= HEIGHT - 2 ? wallLower : wallUpper);
						setFast(world, offset(base, forward, right, d, w, y), ws);
					}
				}

				boolean beamLine = isFront || isBack || isSide || d == 11 || d == 21 || d == 31 || Math.abs(w) == 7;
				boolean lightStrip = !isFront && !isBack && !isSide
						&& ((d == 7 || d == 16 || d == 26 || d == 35) && Math.abs(w) <= 11
						|| (Math.abs(w) == 10 && d >= 6 && d <= 36 && d % 5 == 0));
				BlockState roofState = lightStrip ? roofLight : (beamLine ? roofBeam : roofGlass);
				setFast(world, offset(base, forward, right, d, w, HEIGHT), roofState);
			}
		}

		// 入口踏步
		for (int w = -2; w <= 2; w++) {
			setFast(world, offset(base, forward, right, 0, w, 0), Blocks.SMOOTH_QUARTZ.getDefaultState());
		}

		// 铺设中央 13×25 标准羽毛球场（与地面 y=0 齐平）与 1.80 格高球网
		boolean alongX = forward.getAxis() == Direction.Axis.X;
		BlockPos courtCorePos = offset(base, forward, right, CENTER_DEPTH, 0, 0);
		BadmintonCourtBlock.placeWholeCourt(world, courtCorePos, alongX, Block.NOTIFY_LISTENERS);

		// 预设羽毛球 21 分制记分牌（置于中线旁 w=9）
		BlockPos boardStand = offset(base, forward, right, CENTER_DEPTH, 9, 1);
		setFast(world, boardStand, Blocks.SMOOTH_QUARTZ.getDefaultState());
		BlockPos boardPos = boardStand.up();
		world.setBlockState(boardPos, ModBlocks.SCOREBOARD.getDefaultState()
				.with(ScoreboardBlock.FACING, right.getOpposite()), Block.NOTIFY_ALL);
		BlockEntity boardBe = world.getBlockEntity(boardPos);
		if (boardBe instanceof ScoreboardBlockEntity) {
			((ScoreboardBlockEntity) boardBe).configureForBadminton();
		}

		// 入口两侧补给箱（玩家球拍、染色拍、女仆拍、羽毛球、图鉴）
		for (int wChest : new int[]{-4, 4}) {
			BlockPos cp = offset(base, forward, right, 2, wChest, 1);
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
	}

	private static BlockPos offset(BlockPos base, Direction forward, Direction right, int d, int w, int y) {
		return base.offset(forward, d).offset(right, w).up(y);
	}

	private static void setFast(ServerWorld world, BlockPos pos, BlockState state) {
		world.setBlockState(pos, state, Block.NOTIFY_LISTENERS);
	}
}
