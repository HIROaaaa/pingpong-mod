package com.whale.ballsports.sport.badminton.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/**
 * 羽毛球场中线 1.80 格高镂空球网（两格叠加：下层留空 0.75 格，网面占 0.75~1.80 格，外侧带立柱）。
 */
public class BadmintonNetBlock extends Block {

	public static final BooleanProperty ALONG_X = BadmintonCourtBlock.ALONG_X;
	/** 0 = 网面, 1 = 负侧网柱(v=0), 2 = 正侧网柱(v=12) */
	public static final IntProperty POST = IntProperty.of("post", 0, 2);
	/** false = 下格(y 0..1), true = 上格(y 0..0.80) */
	public static final BooleanProperty UPPER = BooleanProperty.of("upper");

	private static final VoxelShape LOWER_NET_X = Block.createCuboidShape(7.0, 12.0, 0.0, 9.0, 16.0, 16.0);
	private static final VoxelShape LOWER_NET_Z = Block.createCuboidShape(0.0, 12.0, 7.0, 16.0, 16.0, 9.0);
	private static final VoxelShape UPPER_NET_X = Block.createCuboidShape(7.0, 0.0, 0.0, 9.0, 12.8, 16.0);
	private static final VoxelShape UPPER_NET_Z = Block.createCuboidShape(0.0, 0.0, 7.0, 16.0, 12.8, 9.0);
	private static final VoxelShape POST_LOWER = Block.createCuboidShape(6.5, 0.0, 6.5, 9.5, 16.0, 9.5);
	private static final VoxelShape POST_UPPER = Block.createCuboidShape(6.5, 0.0, 6.5, 9.5, 13.5, 9.5);

	public BadmintonNetBlock(Settings settings) {
		super(settings);
		this.setDefaultState(this.stateManager.getDefaultState()
				.with(ALONG_X, true)
				.with(POST, 0)
				.with(UPPER, false));
	}

	@Override
	protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
		builder.add(ALONG_X, POST, UPPER);
	}

	private static VoxelShape shapeFor(BlockState state) {
		boolean alongX = state.get(ALONG_X);
		boolean upper = state.get(UPPER);
		int post = state.get(POST);
		VoxelShape net = upper ? (alongX ? UPPER_NET_X : UPPER_NET_Z) : (alongX ? LOWER_NET_X : LOWER_NET_Z);
		if (post == 0) {
			return net;
		}
		return VoxelShapes.union(net, upper ? POST_UPPER : POST_LOWER);
	}

	@Override
	public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		return shapeFor(state);
	}

	@Override
	public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		return shapeFor(state);
	}

	@Override
	public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
		return VoxelShapes.empty();
	}

	@Override
	public BlockState onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
		if (!world.isClient) {
			BadmintonCourtBlock.clearWholeCourtFromAnyPart(world, pos, state);
		}
		return super.onBreak(world, pos, state, player);
	}
}
