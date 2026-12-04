package com.whale.ballsports.core.match;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/**
 * 乒乓球记分牌方块：放在球台旁，双方玩家点击界面内「准备」即可开启正式 11 分制计分赛。
 */
public class ScoreboardBlock extends BlockWithEntity {

	public static final MapCodec<ScoreboardBlock> CODEC = createCodec(ScoreboardBlock::new);
	public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;

	@Override
	protected MapCodec<? extends BlockWithEntity> getCodec() {
		return CODEC;
	}

	private static final VoxelShape SHAPE_NS = Block.createCuboidShape(1.5, 0.0, 5.0, 14.5, 13.0, 11.0);
	private static final VoxelShape SHAPE_EW = Block.createCuboidShape(5.0, 0.0, 1.5, 11.0, 13.0, 14.5);

	public ScoreboardBlock(Settings settings) {
		super(settings);
		this.setDefaultState(this.stateManager.getDefaultState().with(FACING, Direction.NORTH));
	}

	@Override
	protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
		builder.add(FACING);
	}

	@Override
	public BlockState getPlacementState(ItemPlacementContext ctx) {
		return this.getDefaultState().with(FACING, ctx.getHorizontalPlayerFacing().getOpposite());
	}

	@Override
	public BlockState rotate(BlockState state, BlockRotation rotation) {
		return state.with(FACING, rotation.rotate(state.get(FACING)));
	}

	@Override
	public BlockState mirror(BlockState state, BlockMirror mirror) {
		return state.rotate(mirror.getRotation(state.get(FACING)));
	}

	@Override
	public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		Direction facing = state.get(FACING);
		return facing.getAxis() == Direction.Axis.X ? SHAPE_EW : SHAPE_NS;
	}

	@Override
	public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		return getOutlineShape(state, world, pos, context);
	}

	@Override
	public BlockRenderType getRenderType(BlockState state) {
		return BlockRenderType.MODEL;
	}

	@Override
	public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
		return new ScoreboardBlockEntity(pos, state);
	}

	@Override
	public void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
		if (!state.isOf(newState.getBlock()) && world instanceof net.minecraft.server.world.ServerWorld) {
			BlockEntity be = world.getBlockEntity(pos);
			if (be instanceof ScoreboardBlockEntity) {
				((ScoreboardBlockEntity) be).onBoardBroken((net.minecraft.server.world.ServerWorld) world);
			}
		}
		super.onStateReplaced(state, world, pos, newState, moved);
	}

	@Override
	protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player,
								 BlockHitResult hit) {
		if (!world.isClient && player instanceof net.minecraft.server.network.ServerPlayerEntity) {
			BlockEntity be = world.getBlockEntity(pos);
			if (be instanceof ScoreboardBlockEntity) {
				ScoreboardBlockEntity board = (ScoreboardBlockEntity) be;
				com.whale.ballsports.core.platform.BallSportsServices.PLATFORM.openExtendedScreen(
						(net.minecraft.server.network.ServerPlayerEntity) player,
						board,
						buf -> buf.writeBlockPos(pos));
			}
		}
		return ActionResult.SUCCESS;
	}
}
