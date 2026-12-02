package com.whale.ballsports.core.registry;


import com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity;
import com.whale.ballsports.sport.pingpong.entity.PingPongBallEntity;
import com.whale.ballsports.core.platform.BallSportsServices;
import com.whale.ballsports.core.registry.Registrar;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;

/** 实体类型注册（跨 Fabric / Forge 通用）。 */
public final class ModEntities {

	/**
	 * 乒乓球实体。
	 * - trackRangeBlocks = 128：128 格内可见
	 * - trackedUpdateRate = 1：每 tick 同步一次位置（球很快，慢了会瞬移）
	 */
	public static EntityType<PingPongBallEntity> PINGPONG_BALL;

	/** 羽毛球实体：气动阻力 + 高远/扣杀空气切变，trackRange = 128，每 tick 同步。 */
	public static EntityType<ShuttlecockEntity> SHUTTLECOCK;

	private ModEntities() {
	}

	/** 触发实体类型注册。 */
	public static void register() {
		Registrar.entityType(
				"pingpong_ball",
				() -> BallSportsServices.PLATFORM.createEntityType(
						PingPongBallEntity::new, SpawnGroup.MISC, 0.20F, 0.20F, 128, 1),
				v -> PINGPONG_BALL = v
		);
		Registrar.entityType(
				"shuttlecock",
				() -> BallSportsServices.PLATFORM.createEntityType(
						ShuttlecockEntity::new, SpawnGroup.MISC, 0.24F, 0.24F, 128, 1),
				v -> SHUTTLECOCK = v
		);
	}
}
