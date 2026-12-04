package com.whale.ballsports.sport.badminton.block;

import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.core.util.BallSportsAdvancements;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * 标准羽毛球场多方块地胶（13 宽 × 25 长真实场地）：
 * - 平铺于地面层（完整 1×1 方块高度，跑动/跳杀无台阶绊脚），自带单打边线、双打边线、发球线与中线白线；
 * - 正中 u = 12 处自动架设 2 格复合结构（总高 1.80 格）的镂空羽毛球网与两侧网柱。
 */
public class BadmintonCourtBlock extends Block {

	public static final int LENGTH = 25;
	public static final int WIDTH = 13;
	public static final int CENTER_U = LENGTH / 2; // 12
	public static final int CENTER_V = WIDTH / 2;  // 6
	public static final double TOP_Y = 1.0;
	public static final double NET_HEIGHT = 1.80;

	public static final BooleanProperty ALONG_X = BooleanProperty.of("along_x");
	/**
	 * 沿长轴分区（u = 0..24）：
	 * 0=负底线(u=0,-12.5), 1=负双打后发球线(u=1,-11.0), 2=负中后场(u=2..8,带中线),
	 * 3=负前发球线(u=9,-3.5), 4=网前无中线区(u=10..11,13..14), 5=球网中位(u=12,无地面白线),
	 * 6=正前发球线(u=15,+3.5), 7=正中后场(u=16..22,带中线), 8=正双打后发球线(u=23,+11.0), 9=正底线(u=24,+12.5)
	 */
	public static final IntProperty U_BAND = IntProperty.of("u_band", 0, 9);
	/** 沿宽轴分区：0=左双打外线(v=0,|w|=6.5), 1=左单打线(v=1,|w|=5.5), 2=中线(v=6,w=0), 3=右单打线(v=11,|w|=5.5), 4=右双打外线(v=12,|w|=6.5), 5=常规区 */
	public static final IntProperty V_BAND = IntProperty.of("v_band", 0, 5);

	private static final ThreadLocal<Boolean> CLEARING = ThreadLocal.withInitial(() -> Boolean.FALSE);

	public BadmintonCourtBlock(Settings settings) {
		super(settings);
		this.setDefaultState(this.stateManager.getDefaultState()
				.with(ALONG_X, true)
				.with(U_BAND, 5)
				.with(V_BAND, 5));
	}

	@Override
	protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
		builder.add(ALONG_X, U_BAND, V_BAND);
	}

	public static int uBandFor(int u) {
		if (u == 0) {
			return 0;
		}
		if (u == 1) {
			return 1;
		}
		if (u >= 2 && u <= 8) {
			return 2;
		}
		if (u == 9) {
			return 3;
		}
		if (u == 10 || u == 11 || u == 13 || u == 14) {
			return 4;
		}
		if (u == CENTER_U) {
			return 5;
		}
		if (u == 15) {
			return 6;
		}
		if (u >= 16 && u <= 22) {
			return 7;
		}
		if (u == 23) {
			return 8;
		}
		return 9;
	}

	public static int vBandFor(int v) {
		if (v == 0) {
			return 0;
		}
		if (v == 1) {
			return 1;
		}
		if (v == CENTER_V) {
			return 2;
		}
		if (v == WIDTH - 2) {
			return 3;
		}
		if (v == WIDTH - 1) {
			return 4;
		}
		return 5;
	}

	public static BlockPos posFor(BlockPos origin, boolean alongX, int u, int v) {
		return alongX ? origin.add(u, 0, v) : origin.add(v, 0, u);
	}

	public static BlockPos originFromCenter(BlockPos centerPos, boolean alongX) {
		return alongX ? centerPos.add(-CENTER_U, 0, -CENTER_V) : centerPos.add(-CENTER_V, 0, -CENTER_U);
	}

	public static Vec3d centerOfCourt(BlockPos corePos, boolean alongX) {
		BlockPos origin = originFromCenter(corePos, alongX);
		return alongX
				? new Vec3d(origin.getX() + LENGTH * 0.5, origin.getY() + TOP_Y, origin.getZ() + WIDTH * 0.5)
				: new Vec3d(origin.getX() + WIDTH * 0.5, origin.getY() + TOP_Y, origin.getZ() + LENGTH * 0.5);
	}

	public static BadmintonCourtGeometry.CourtSpec createSpec(BlockPos corePos, boolean alongX) {
		return new BadmintonCourtGeometry.CourtSpec(corePos, centerOfCourt(corePos, alongX), alongX);
	}

	public static void placeWholeCourt(World world, BlockPos corePos, boolean alongX, int setFlags) {
		BlockPos origin = originFromCenter(corePos, alongX);
		for (int u = 0; u < LENGTH; u++) {
			int ub = uBandFor(u);
			for (int v = 0; v < WIDTH; v++) {
				int vb = vBandFor(v);
				BlockPos p = posFor(origin, alongX, u, v);
				Block target = (u == CENTER_U && v == CENTER_V)
						? ModBlocks.BADMINTON_CORE
						: ModBlocks.BADMINTON_COURT;
				world.setBlockState(p, target.getDefaultState()
						.with(ALONG_X, alongX)
						.with(U_BAND, ub)
						.with(V_BAND, vb), setFlags);
				if (u == CENTER_U) {
					int post = v == 0 ? 1 : (v == WIDTH - 1 ? 2 : 0);
					world.setBlockState(p.up(), ModBlocks.BADMINTON_NET.getDefaultState()
							.with(BadmintonNetBlock.ALONG_X, alongX)
							.with(BadmintonNetBlock.POST, post)
							.with(BadmintonNetBlock.UPPER, false), setFlags);
					world.setBlockState(p.up(2), ModBlocks.BADMINTON_NET.getDefaultState()
							.with(BadmintonNetBlock.ALONG_X, alongX)
							.with(BadmintonNetBlock.POST, post)
							.with(BadmintonNetBlock.UPPER, true), setFlags);
				}
			}
		}
		BadmintonCourtGeometry.registerCourt(world, createSpec(corePos, alongX));
	}

	@Override
	public BlockState getPlacementState(ItemPlacementContext ctx) {
		Direction facing = ctx.getHorizontalPlayerFacing();
		boolean alongX = facing.getAxis() == Direction.Axis.X;
		BlockPos clicked = ctx.getBlockPos();
		BlockPos corePos = clicked.offset(facing, CENTER_U);
		BlockPos origin = originFromCenter(corePos, alongX);
		World world = ctx.getWorld();

		for (int u = 0; u < LENGTH; u++) {
			for (int v = 0; v < WIDTH; v++) {
				BlockPos p = posFor(origin, alongX, u, v);
				BlockState st = world.getBlockState(p);
				if (!world.isInBuildLimit(p) || !st.isReplaceable() || !st.getFluidState().isEmpty()) {
					return null;
				}
				if (u == CENTER_U) {
					for (int dy = 1; dy <= 2; dy++) {
						BlockPos np = p.up(dy);
						BlockState nst = world.getBlockState(np);
						if (!world.isInBuildLimit(np) || !nst.isReplaceable() || !nst.getFluidState().isEmpty()) {
							return null;
						}
					}
				}
			}
		}

		return this.getDefaultState()
				.with(ALONG_X, alongX)
				.with(U_BAND, 5)
				.with(V_BAND, 2);
	}

	@Override
	public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
		super.onPlaced(world, pos, state, placer, stack);
		if (world.isClient) {
			return;
		}
		boolean alongX = state.get(ALONG_X);
		placeWholeCourt(world, pos, alongX, Block.NOTIFY_LISTENERS);
		if (placer instanceof ServerPlayerEntity) {
			BallSportsAdvancements.grant((ServerPlayerEntity) placer, "place_table");
		}
	}

	@Override
	public BlockState onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
		if (!world.isClient && !Boolean.TRUE.equals(CLEARING.get())) {
			clearWholeCourtFromAnyPart(world, pos, state);
		}
		return super.onBreak(world, pos, state, player);
	}

	public static boolean isCourtPart(BlockState state) {
		return state != null && (state.isOf(ModBlocks.BADMINTON_COURT) || state.isOf(ModBlocks.BADMINTON_CORE));
	}

	public static void clearWholeCourtFromAnyPart(World world, BlockPos anyPos, BlockState partState) {
		if (world == null || anyPos == null) {
			return;
		}
		BlockPos floorPos = partState.isOf(ModBlocks.BADMINTON_NET)
				? (partState.get(BadmintonNetBlock.UPPER) ? anyPos.down(2) : anyPos.down())
				: anyPos;
		BlockPos corePos = findCoreNear(world, floorPos);
		if (corePos == null) {
			return;
		}
		BlockState coreState = world.getBlockState(corePos);
		boolean alongX = coreState.contains(ALONG_X) ? coreState.get(ALONG_X) : true;
		BlockPos origin = originFromCenter(corePos, alongX);
		CLEARING.set(Boolean.TRUE);
		try {
			for (int u = 0; u < LENGTH; u++) {
				for (int v = 0; v < WIDTH; v++) {
					BlockPos p = posFor(origin, alongX, u, v);
					if (isCourtPart(world.getBlockState(p))) {
						world.setBlockState(p, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
					}
					if (u == CENTER_U) {
						for (int dy = 1; dy <= 2; dy++) {
							BlockPos np = p.up(dy);
							if (world.getBlockState(np).isOf(ModBlocks.BADMINTON_NET)) {
								world.setBlockState(np, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
							}
						}
					}
				}
			}
			BadmintonCourtGeometry.unregisterCourt(world, corePos);
		} finally {
			CLEARING.set(Boolean.FALSE);
		}
	}

	private static BlockPos findCoreNear(World world, BlockPos floorPos) {
		if (world.getBlockState(floorPos).isOf(ModBlocks.BADMINTON_CORE)) {
			return floorPos;
		}
		for (int dx = -(LENGTH - 1); dx <= LENGTH - 1; dx++) {
			for (int dz = -(LENGTH - 1); dz <= LENGTH - 1; dz++) {
				BlockPos cand = floorPos.add(dx, 0, dz);
				if (world.getBlockState(cand).isOf(ModBlocks.BADMINTON_CORE)) {
					return cand;
				}
			}
		}
		return null;
	}
}
