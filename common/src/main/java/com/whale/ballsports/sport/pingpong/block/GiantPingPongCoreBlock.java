package com.whale.ballsports.sport.pingpong.block;

import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.util.math.BlockPos;

/**
 * 巨型乒乓球台几何中心锚点方块（仅放在 u=15, v=9 一格），用于在存档重载与区块加载时以 O(1) 恢复球台登记。
 */
public class GiantPingPongCoreBlock extends GiantPingPongTableBlock implements BlockEntityProvider {

	public GiantPingPongCoreBlock(Settings settings) {
		super(settings);
	}

	@Override
	public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
		return new GiantTableBlockEntity(pos, state);
	}
}
