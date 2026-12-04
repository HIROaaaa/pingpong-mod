package com.whale.ballsports.sport.pingpong.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/**
 * 巨型乒乓球台中心球网方块（高 0.90 格，立于台面之上，随整张巨型球台联动拆除）。
 */
public class GiantPingPongNetBlock extends Block {

	public static final BooleanProperty ALONG_X = BooleanProperty.of("along_x");
	/** 0 = 网身，1 = 负端网柱，2 = 正端网柱 */
	public static final IntProperty POST = IntProperty.of("post", 0, 2);

	private static final VoxelShape SHAPE_X = Block.createCuboidShape(6.5, 0.0, 0.0, 9.5, 14.4, 16.0);
	private static final VoxelShape SHAPE_Z = Block.createCuboidShape(0.0, 0.0, 6.5, 16.0, 14.4, 9.5);

	public GiantPingPongNetBlock(Settings settings) {
		super(settings);
		this.setDefaultState(this.stateManager.getDefaultState()
				.with(ALONG_X, true)
				.with(POST, 0));
	}

	@Override
	protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
		builder.add(ALONG_X, POST);
	}

	@Override
	public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		return state.get(ALONG_X) ? SHAPE_X : SHAPE_Z;
	}

	@Override
	public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		return state.get(ALONG_X) ? SHAPE_X : SHAPE_Z;
	}

	@Override
	public BlockState onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
		BlockPos below = pos.down();
		BlockState belowState = world.getBlockState(below);
		if (GiantPingPongTableBlock.isGiantTablePart(belowState)) {
			GiantPingPongTableBlock.clearTableParts(world, below, belowState);
		}
		return super.onBreak(world, pos, state, player);
	}

	@Override
	public void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
		if (!newState.isOf(this)) {
			BlockPos below = pos.down();
			BlockState belowState = world.getBlockState(below);
			if (GiantPingPongTableBlock.isGiantTablePart(belowState)) {
				GiantPingPongTableBlock.clearTableParts(world, below, belowState);
			}
		}
		super.onStateReplaced(state, world, pos, newState, moved);
	}
}
