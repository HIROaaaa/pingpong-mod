package com.whale.pingpong.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.inventory.container.task.TaskConfigContainer;
import com.whale.pingpong.platform.PingPongServices;
import com.whale.pingpong.util.Registrar;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.screen.ScreenHandlerType;

/**
 * 女仆乒乓球模式的配置界面容器，允许玩家在女仆 GUI 内直接点击按钮切换对战难度。
 */
public class MaidPingPongConfigContainer extends TaskConfigContainer {

	public static ScreenHandlerType<MaidPingPongConfigContainer> TYPE;

	public static void register() {
		Registrar.screenHandlerType(
				"maid_pingpong_config",
				() -> PingPongServices.PLATFORM.createExtendedScreenHandlerType(
						(id, inv, data) -> new MaidPingPongConfigContainer(id, inv, data.readInt())
				),
				v -> TYPE = v);
	}

	public MaidPingPongConfigContainer(int id, PlayerInventory inventory, int entityId) {
		super(TYPE, id, inventory, entityId);
	}

	@Override
	public boolean canUse(PlayerEntity player) {
		EntityMaid maid = this.getMaid();
		return maid != null && maid.isAlive() && maid.distanceTo(player) <= 10.0F;
	}
}
