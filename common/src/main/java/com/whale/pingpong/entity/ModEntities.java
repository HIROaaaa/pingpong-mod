package com.whale.pingpong.entity;

import com.whale.pingpong.platform.PingPongServices;
import com.whale.pingpong.util.Registrar;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;

/** 实体类型注册（跨 Fabric / Forge 通用）。 */
public final class ModEntities {

	/**
	 * 乒乓球实体。
	 * - trackRangeBlocks = 128：128 格内可见
	 * - trackedUpdateRate = 1：每 tick 同步一次位置（球很快，慢了会瞬移）
	 */
	public static final EntityType<PingPongBallEntity> PINGPONG_BALL = Registrar.entityType(
			"pingpong_ball",
			PingPongServices.PLATFORM.createEntityType(
					"pingpong_ball", PingPongBallEntity::new, SpawnGroup.MISC, 0.20F, 0.20F, 128, 1)
	);

	private ModEntities() {
	}

	/** 触发静态字段初始化（注册发生在这里）。 */
	public static void register() {
	}
}
