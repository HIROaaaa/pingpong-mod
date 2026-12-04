package com.whale.ballsports.sport.pingpong.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/**
 * 乒乓球台 —— <b>3×5 格多方块结构</b>（放置一次成型，拆任一格整台同步拆除）。
 *
 * <p>尺寸：宽 3 格（v = 0..2）× 长 5 格（u = 0..4）× 高 0.75 格，正中 u = 2 中线处是 0.15 格高的球网。
 * 因为原版方块模型 JSON 只允许坐标在 [-16, 32]（最多跨 3 格），5 格长的台面由两个锚点方块
 * （u=1, v=1 绘制 u=0..2.5 的 [-16, 24]；u=3, v=1 绘制 u=2.5..5.0 的 [-8, 32]）无缝拼接，
 * 其余 13 格提供完整 3×5 碰撞箱与球网（u=2）碰撞，保证球落在台面任意角落都能精确弹起。</p>
 */
public class PingPongTableBlock extends Block {

	/** 长边格数（5 格）与宽边格数（3 格） */
	public static final int LENGTH = 5;
	public static final int WIDTH = 3;
	/** 台面高度（格）：真实球台 76cm */
	public static final double TOP_Y = 0.75;
	/** 球网高出台面多少（格）：真实 15.25cm，这里取 15cm */
	public static final double NET_HEIGHT = 0.15;

	/** true = 长边（5 格）沿 X 轴铺开；false = 沿 Z 轴铺开 */
	public static final BooleanProperty ALONG_X = BooleanProperty.of("along_x");
	/** 沿长边的分块索引 0..4 */
	public static final IntProperty U = IntProperty.of("u", 0, LENGTH - 1);
	/** 沿宽边的分块索引 0..2 */
	public static final IntProperty V = IntProperty.of("v", 0, WIDTH - 1);

	private static final VoxelShape BASE_SHAPE = Block.createCuboidShape(0.0, 0.0, 0.0, 16.0, 12.0, 16.0);
	private static final VoxelShape SHAPE_X_NET = VoxelShapes.union(
			BASE_SHAPE, Block.createCuboidShape(7.4, 12.0, 0.0, 8.6, 14.4, 16.0));
	private static final VoxelShape SHAPE_Z_NET = VoxelShapes.union(
			BASE_SHAPE, Block.createCuboidShape(0.0, 12.0, 7.4, 16.0, 14.4, 8.6));

	private static final ThreadLocal<Boolean> CLEARING = ThreadLocal.withInitial(() -> Boolean.FALSE);

	public PingPongTableBlock(Settings settings) {
		super(settings);
		this.setDefaultState(this.stateManager.getDefaultState()
				.with(ALONG_X, true)
				.with(U, 2)
				.with(V, 1));
	}

	@Override
	protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
		builder.add(ALONG_X, U, V);
	}

	@Override
	public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		return shapeFor(state);
	}

	@Override
	public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		return shapeFor(state);
	}

	private static VoxelShape shapeFor(BlockState state) {
		if (state.get(U) == 2) {
			return state.get(ALONG_X) ? SHAPE_X_NET : SHAPE_Z_NET;
		}
		return BASE_SHAPE;
	}

	/** 由任意一块球台方块推算出整张 3×5 球台的原点 (u=0, v=0)。 */
	public static BlockPos originOf(BlockPos pos, BlockState state) {
		boolean alongX = state.get(ALONG_X);
		int u = state.get(U);
		int v = state.get(V);
		return alongX ? pos.add(-u, 0, -v) : pos.add(-v, 0, -u);
	}

	/** 由 (u=0, v=0) 原点与 (u, v) 得到对应方块坐标。 */
	public static BlockPos posFor(BlockPos origin, boolean alongX, int u, int v) {
		return alongX ? origin.add(u, 0, v) : origin.add(v, 0, u);
	}

	/** 返回整张 3×5 球台台面的精确几何中心。 */
	public static Vec3d tableCenter(BlockPos pos, BlockState state) {
		BlockPos origin = originOf(pos, state);
		boolean alongX = state.get(ALONG_X);
		return alongX
				? new Vec3d(origin.getX() + 2.5, origin.getY() + TOP_Y, origin.getZ() + 1.5)
				: new Vec3d(origin.getX() + 1.5, origin.getY() + TOP_Y, origin.getZ() + 2.5);
	}

	/**
	 * 放置：长边（5 格）沿着玩家面朝的方向铺开，点击点作为正中格子 (u=2, v=1)，且整片 3×5 格均需可替换。
	 */
	@Override
	public BlockState getPlacementState(ItemPlacementContext ctx) {
		Direction facing = ctx.getHorizontalPlayerFacing();
		boolean alongX = facing.getAxis() == Direction.Axis.X;
		int anchorU = 2;
		int anchorV = 1;

		BlockPos clicked = ctx.getBlockPos();
		BlockPos origin = alongX
				? clicked.add(-anchorU, 0, -anchorV)
				: clicked.add(-anchorV, 0, -anchorU);
		World world = ctx.getWorld();

		for (int u = 0; u < LENGTH; u++) {
			for (int v = 0; v < WIDTH; v++) {
				BlockPos p = posFor(origin, alongX, u, v);
				if (!world.isInBuildLimit(p) || !world.getBlockState(p).isReplaceable()) {
					return null;
				}
			}
		}

		return this.getDefaultState()
				.with(ALONG_X, alongX)
				.with(U, anchorU)
				.with(V, anchorV);
	}

	@Override
	public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack itemStack) {
		super.onPlaced(world, pos, state, placer, itemStack);
		if (world.isClient) {
			return;
		}
		BlockPos origin = originOf(pos, state);
		boolean alongX = state.get(ALONG_X);
		int selfU = state.get(U);
		int selfV = state.get(V);
		for (int u = 0; u < LENGTH; u++) {
			for (int v = 0; v < WIDTH; v++) {
				if (u == selfU && v == selfV) {
					continue;
				}
				BlockPos p = posFor(origin, alongX, u, v);
				world.setBlockState(p, state.with(U, u).with(V, v), Block.NOTIFY_ALL);
			}
		}
		if (placer instanceof net.minecraft.server.network.ServerPlayerEntity) {
			com.whale.ballsports.core.util.BallSportsAdvancements.grant(
					(net.minecraft.server.network.ServerPlayerEntity) placer, "place_table");
		}
	}

	@Override
	public BlockState onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
		clearOtherParts(world, pos, state);
		return super.onBreak(world, pos, state, player);
	}

	@Override
	public void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
		if (!state.isOf(newState.getBlock())) {
			clearOtherParts(world, pos, state);
		}
		super.onStateReplaced(state, world, pos, newState, moved);
	}

	private static void clearOtherParts(World world, BlockPos pos, BlockState state) {
		if (world.isClient || CLEARING.get()) {
			return;
		}
		CLEARING.set(Boolean.TRUE);
		try {
			BlockPos origin = originOf(pos, state);
			boolean alongX = state.get(ALONG_X);
			for (int u = 0; u < LENGTH; u++) {
				for (int v = 0; v < WIDTH; v++) {
					BlockPos p = posFor(origin, alongX, u, v);
					if (p.equals(pos)) {
						continue;
					}
					if (world.getBlockState(p).isOf(state.getBlock())) {
						world.setBlockState(p, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL | Block.SKIP_DROPS);
					}
				}
			}
		} finally {
			CLEARING.set(Boolean.FALSE);
		}
	}
}
