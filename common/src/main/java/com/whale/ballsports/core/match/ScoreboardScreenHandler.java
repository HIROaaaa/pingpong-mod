package com.whale.ballsports.core.match;

import com.whale.ballsports.core.platform.BallSportsServices;
import com.whale.ballsports.core.registry.Registrar;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.util.math.BlockPos;

/**
 * 记分牌界面容器：仅传递方块坐标，实时状态直接由客户端 BlockEntity 读取与更新。
 */
public class ScoreboardScreenHandler extends ScreenHandler {

	public static ScreenHandlerType<ScoreboardScreenHandler> TYPE;

	public static void register() {
		Registrar.screenHandlerType(
				"scoreboard",
				() -> BallSportsServices.PLATFORM.createExtendedScreenHandlerType(
						(syncId, inv, buf) -> new ScoreboardScreenHandler(syncId, inv, buf.readBlockPos())
				),
				v -> TYPE = v);
	}

	private final BlockPos boardPos;

	public ScoreboardScreenHandler(int syncId, PlayerInventory inv, BlockPos boardPos) {
		super(TYPE, syncId);
		this.boardPos = boardPos;
	}

	public BlockPos getBoardPos() {
		return this.boardPos;
	}

	public ScoreboardBlockEntity getBoard(PlayerEntity player) {
		if (player == null || player.getWorld() == null) {
			return null;
		}
		BlockEntity be = player.getWorld().getBlockEntity(this.boardPos);
		return be instanceof ScoreboardBlockEntity ? (ScoreboardBlockEntity) be : null;
	}

	@Override
	public ItemStack quickMove(PlayerEntity player, int slot) {
		return ItemStack.EMPTY;
	}

	@Override
	public boolean canUse(PlayerEntity player) {
		return player.squaredDistanceTo(this.boardPos.getX() + 0.5, this.boardPos.getY() + 0.5, this.boardPos.getZ() + 0.5) <= 144.0;
	}
}
