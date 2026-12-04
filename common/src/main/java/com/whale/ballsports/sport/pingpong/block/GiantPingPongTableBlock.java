package com.whale.ballsports.sport.pingpong.block;


import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.core.util.BallSportsAdvancements;
import com.whale.ballsports.sport.pingpong.physics.TableGeometry;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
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
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/**
 * 巨型乒乓球台 —— <b>19 宽 × 31 长真实多方块结构</b>（由紧凑分块角色拼接渲染，杜绝单方块超大模型远景剔除闪烁）。
 *
 * <p>尺寸：宽 19 格（v = 0..18）× 长 31 格（u = 0..30）× 台面高 1.0 格；
 * 正中 u = 15 上方放置一层 0.90 格高的 {@link GiantPingPongNetBlock}。</p>
 */
public class GiantPingPongTableBlock extends Block {

	public static final int LENGTH = 31;
	public static final int WIDTH = 19;
	public static final int CENTER_U = LENGTH / 2; // 15
	public static final int CENTER_V = WIDTH / 2;  // 9
	public static final double TOP_Y = 1.0;
	public static final double NET_HEIGHT = 0.90;

	public static final BooleanProperty ALONG_X = BooleanProperty.of("along_x");
	/** 沿长边分区：0=负端线(u=0), 1=负半台内(1..14), 2=中线(u=15), 3=正半台内(16..29), 4=正端线(u=30) */
	public static final IntProperty U_BAND = IntProperty.of("u_band", 0, 4);
	/** 沿宽边分区：0=左侧线(v=0), 1=台内(1..17), 2=右侧线(v=18) */
	public static final IntProperty V_BAND = IntProperty.of("v_band", 0, 2);
	/** 仅四角与沿 31 格长边均匀分布的支撑位启用台腿，其余底部完全镂空。 */
	public static final BooleanProperty HAS_LEG = BooleanProperty.of("has_leg");

	private static final VoxelShape TOP_SLAB_SHAPE = Block.createCuboidShape(0.0, 12.0, 0.0, 16.0, 16.0, 16.0);
	private static final VoxelShape LEG_PILLAR_SHAPE = VoxelShapes.union(
			TOP_SLAB_SHAPE, Block.createCuboidShape(2.0, 0.0, 2.0, 14.0, 12.0, 14.0));
	private static final ThreadLocal<Boolean> CLEARING = ThreadLocal.withInitial(() -> Boolean.FALSE);

	public GiantPingPongTableBlock(Settings settings) {
		super(settings);
		this.setDefaultState(this.stateManager.getDefaultState()
				.with(ALONG_X, true)
				.with(U_BAND, 2)
				.with(V_BAND, 1)
				.with(HAS_LEG, false));
	}

	@Override
	protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
		builder.add(ALONG_X, U_BAND, V_BAND, HAS_LEG);
	}

	@Override
	public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		return state.contains(HAS_LEG) && state.get(HAS_LEG) ? LEG_PILLAR_SHAPE : TOP_SLAB_SHAPE;
	}

	@Override
	public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		return state.contains(HAS_LEG) && state.get(HAS_LEG) ? LEG_PILLAR_SHAPE : TOP_SLAB_SHAPE;
	}

	@Override
	public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
		return VoxelShapes.empty();
	}

	@Override
	public boolean isSideInvisible(BlockState state, BlockState adjacentState, Direction direction) {
		if (direction.getAxis().isHorizontal() && isGiantTablePart(adjacentState)) {
			return true;
		}
		return super.isSideInvisible(state, adjacentState, direction);
	}

	public static boolean hasLegFor(int u, int v) {
		return (v == 0 || v == WIDTH - 1)
				&& (u == 0 || u == 10 || u == 20 || u == LENGTH - 1);
	}

	public static int uBandFor(int u) {
		if (u == 0) {
			return 0;
		}
		if (u < CENTER_U) {
			return 1;
		}
		if (u == CENTER_U) {
			return 2;
		}
		if (u < LENGTH - 1) {
			return 3;
		}
		return 4;
	}

	public static int vBandFor(int v) {
		if (v == 0) {
			return 0;
		}
		if (v < WIDTH - 1) {
			return 1;
		}
		return 2;
	}

	public static BlockPos posFor(BlockPos origin, boolean alongX, int u, int v) {
		return alongX ? origin.add(u, 0, v) : origin.add(v, 0, u);
	}

	public static BlockPos originFromCenter(BlockPos centerPos, boolean alongX) {
		return alongX ? centerPos.add(-CENTER_U, 0, -CENTER_V) : centerPos.add(-CENTER_V, 0, -CENTER_U);
	}

	public static Vec3d centerOfTable(BlockPos corePos, boolean alongX) {
		BlockPos origin = originFromCenter(corePos, alongX);
		return alongX
				? new Vec3d(origin.getX() + LENGTH * 0.5, origin.getY() + TOP_Y, origin.getZ() + WIDTH * 0.5)
				: new Vec3d(origin.getX() + WIDTH * 0.5, origin.getY() + TOP_Y, origin.getZ() + LENGTH * 0.5);
	}

	public static TableGeometry.TableSpec createSpec(BlockPos corePos, boolean alongX) {
		return TableGeometry.giantSpec(corePos, centerOfTable(corePos, alongX), alongX);
	}

	/** 摆放整张 19×31 巨型乒乓球台与上方 0.90 格球网（点击点作为中线核心），使用轻量更新标志减少卡顿。 */
	public static void placeWholeTable(World world, BlockPos corePos, boolean alongX, int setFlags) {
		BlockPos origin = originFromCenter(corePos, alongX);
		for (int u = 0; u < LENGTH; u++) {
			int ub = uBandFor(u);
			for (int v = 0; v < WIDTH; v++) {
				int vb = vBandFor(v);
				BlockPos p = posFor(origin, alongX, u, v);
				Block targetBlock = (u == CENTER_U && v == CENTER_V)
						? ModBlocks.GIANT_PINGPONG_CORE
						: ModBlocks.GIANT_PINGPONG_TABLE;
				world.setBlockState(p, targetBlock.getDefaultState()
						.with(ALONG_X, alongX)
						.with(U_BAND, ub)
						.with(V_BAND, vb)
						.with(HAS_LEG, hasLegFor(u, v)), setFlags);
				if (u == CENTER_U) {
					int post = v == 0 ? 1 : (v == WIDTH - 1 ? 2 : 0);
					world.setBlockState(p.up(), ModBlocks.GIANT_PINGPONG_NET.getDefaultState()
							.with(GiantPingPongNetBlock.ALONG_X, alongX)
							.with(GiantPingPongNetBlock.POST, post), setFlags);
				}
			}
		}
		TableGeometry.registerGiantTable(world, createSpec(corePos, alongX));
	}

	@Override
	public BlockState getPlacementState(ItemPlacementContext ctx) {
		Direction facing = ctx.getHorizontalPlayerFacing();
		boolean alongX = facing.getAxis() == Direction.Axis.X;
		BlockPos clicked = ctx.getBlockPos();
		BlockPos origin = originFromCenter(clicked, alongX);
		World world = ctx.getWorld();

		for (int u = 0; u < LENGTH; u++) {
			for (int v = 0; v < WIDTH; v++) {
				BlockPos p = posFor(origin, alongX, u, v);
				if (!world.isInBuildLimit(p) || !world.getBlockState(p).isReplaceable()) {
					return null;
				}
				if (u == CENTER_U) {
					BlockPos np = p.up();
					if (!world.isInBuildLimit(np) || !world.getBlockState(np).isReplaceable()) {
						return null;
					}
				}
			}
		}

		return this.getDefaultState()
				.with(ALONG_X, alongX)
				.with(U_BAND, 2)
				.with(V_BAND, 1);
	}

	@Override
	public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack itemStack) {
		super.onPlaced(world, pos, state, placer, itemStack);
		if (world.isClient) {
			return;
		}
		boolean alongX = state.get(ALONG_X);
		placeWholeTable(world, pos, alongX, Block.NOTIFY_ALL);
		if (placer instanceof ServerPlayerEntity) {
			BallSportsAdvancements.grant((ServerPlayerEntity) placer, "place_table");
		}
	}

	@Override
	public BlockState onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
		clearTableParts(world, pos, state);
		return super.onBreak(world, pos, state, player);
	}

	@Override
	public void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
		if (!isGiantTablePart(newState)) {
			clearTableParts(world, pos, state);
		}
		super.onStateReplaced(state, world, pos, newState, moved);
	}

	public static boolean isGiantTablePart(BlockState state) {
		return state != null && (state.isOf(ModBlocks.GIANT_PINGPONG_TABLE) || state.isOf(ModBlocks.GIANT_PINGPONG_CORE));
	}

	static void clearTableParts(World world, BlockPos brokenPos, BlockState oldState) {
		if (world == null || world.isClient || CLEARING.get()) {
			return;
		}
		TableGeometry.TableSpec spec = TableGeometry.findGiantTableContaining(world, brokenPos);
		BlockPos corePos = spec != null ? spec.anchor : findOriginFallbackCore(world, brokenPos, oldState);
		boolean alongX = spec != null ? spec.alongX : (oldState != null && oldState.contains(ALONG_X) ? oldState.get(ALONG_X) : true);
		if (corePos == null) {
			return;
		}
		CLEARING.set(Boolean.TRUE);
		try {
			BlockPos origin = originFromCenter(corePos, alongX);
			for (int u = 0; u < LENGTH; u++) {
				for (int v = 0; v < WIDTH; v++) {
					BlockPos p = posFor(origin, alongX, u, v);
					if (!p.equals(brokenPos) && isGiantTablePart(world.getBlockState(p))) {
						world.setBlockState(p, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
					}
					if (u == CENTER_U) {
						BlockPos np = p.up();
						if (!np.equals(brokenPos) && world.getBlockState(np).isOf(ModBlocks.GIANT_PINGPONG_NET)) {
							world.setBlockState(np, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
						}
					}
				}
			}
			TableGeometry.unregisterGiantTable(world, corePos);
		} finally {
			CLEARING.set(Boolean.FALSE);
		}
	}

	private static BlockPos findOriginFallbackCore(World world, BlockPos pos, BlockState state) {
		if (state != null && state.isOf(ModBlocks.GIANT_PINGPONG_CORE)) {
			return pos;
		}
		boolean alongX = state != null && state.contains(ALONG_X) ? state.get(ALONG_X) : true;
		int minX = pos.getX();
		while (isGiantTablePart(world.getBlockState(new BlockPos(minX - 1, pos.getY(), pos.getZ())))) {
			minX--;
		}
		int minZ = pos.getZ();
		while (isGiantTablePart(world.getBlockState(new BlockPos(pos.getX(), pos.getY(), minZ - 1)))) {
			minZ--;
		}
		BlockPos origin = new BlockPos(minX, pos.getY(), minZ);
		return posFor(origin, alongX, CENTER_U, CENTER_V);
	}
}
