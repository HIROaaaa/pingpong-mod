package com.whale.ballsports.sport.pingpong.block;


import com.whale.ballsports.core.registry.ModBlocks;
import com.whale.ballsports.sport.pingpong.physics.TableGeometry;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * 巨型乒乓球台无 Tick 中心登记方块实体：区块加载或存档恢复后自动把 19×31 球台坐标登记到全局几何表。
 */
public class GiantTableBlockEntity extends BlockEntity {

	public GiantTableBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlocks.GIANT_TABLE_BLOCK_ENTITY, pos, state);
	}

	@Override
	public void setWorld(World world) {
		super.setWorld(world);
		registerSelf();
	}

	@Override
	public void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
		super.readNbt(nbt, registryLookup);
		registerSelf();
	}

	@Override
	public void markRemoved() {
		if (this.world != null) {
			TableGeometry.unregisterGiantTable(this.world, this.pos);
		}
		super.markRemoved();
	}

	private void registerSelf() {
		if (this.world == null || this.isRemoved()) {
			return;
		}
		BlockState state = this.getCachedState();
		boolean alongX = !state.contains(GiantPingPongTableBlock.ALONG_X)
				|| state.get(GiantPingPongTableBlock.ALONG_X);
		TableGeometry.registerGiantTable(this.world, GiantPingPongTableBlock.createSpec(this.pos, alongX));
	}
}
