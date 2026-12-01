package com.whale.pingpong.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.github.tartaricacid.touhoulittlemaid.util.ItemsUtil;
import com.whale.pingpong.PingPongMod;
import com.whale.pingpong.entity.PingPongBallEntity;
import com.whale.pingpong.item.MaidPingPongPaddleItem;
import com.whale.pingpong.item.ModItems;
import com.whale.pingpong.item.PingPongPaddleItem;
import com.whale.pingpong.match.ScoreboardBlockEntity;
import com.whale.pingpong.platform.PingPongServices;
import com.whale.pingpong.server.PingPongArenaCommands;
import com.whale.pingpong.util.Registrar;
import com.whale.pingpong.util.TableGeometry;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * 车万女仆联动通用初始化与网络通道（Fabric Orihime 与 Forge 官方 1.5.3 共用）。
 */
public final class MaidPingPongCompat {

	public static final Identifier MAID_DIFFICULTY_CHANNEL = PingPongMod.id("maid_pingpong_difficulty");
	private static final String ARENA_MAID_TAG = "PingPongArenaSpawned";
	private static MaidLoaderBridge bridge;

	private MaidPingPongCompat() {
	}

	public static void setBridge(MaidLoaderBridge loaderBridge) {
		bridge = loaderBridge;
	}

	public static void registerCommon(MaidLoaderBridge loaderBridge) {
		bridge = loaderBridge;
		Registrar.screenHandlerType("maid_pingpong_config", MaidPingPongConfigContainer.TYPE);
		PingPongBallEntity.registerReturnHandler((entity, stack) -> {
			if (entity instanceof EntityMaid) {
				ItemsUtil.giveItemToMaid((EntityMaid) entity, stack);
			}
		});
		com.whale.pingpong.match.ScoreboardMatchRegistry.registerMaidHooks(
				mob -> !(mob instanceof EntityMaid)
						|| MaidPingPongTask.UID.equals(((EntityMaid) mob).getTask().getUid()),
				mob -> {
					if (!(mob instanceof EntityMaid)) {
						return false;
					}
					MaidPingPongDifficulty d = ((EntityMaid) mob)
							.getOrCreateData(MaidPingPongExtension.PINGPONG_DATA, MaidPingPongData.DEFAULT).difficulty();
					return d == MaidPingPongDifficulty.LUNATIC || d == MaidPingPongDifficulty.GODLIKE;
				},
				mob -> (mob instanceof EntityMaid)
						&& ((EntityMaid) mob).getOrCreateData(MaidPingPongExtension.PINGPONG_DATA, MaidPingPongData.DEFAULT)
								.difficulty() == MaidPingPongDifficulty.GODLIKE
		);
		PingPongServices.PLATFORM.registerC2S(MAID_DIFFICULTY_CHANNEL, (server, player, buf) -> {
			int maidId = buf.readInt();
			int difficultyId = buf.readVarInt();
			int drillModeId = buf.readableBytes() > 0 ? buf.readVarInt() : MaidPingPongDrillMode.VERSUS.id;
			server.execute(() -> {
				Entity target = player.getWorld().getEntityById(maidId);
				if (target instanceof EntityMaid) {
					EntityMaid maid = (EntityMaid) target;
					if (maid.isOwner(player)) {
						MaidPingPongDifficulty diff = MaidPingPongDifficulty.byId(difficultyId);
						MaidPingPongDrillMode drill = MaidPingPongDrillMode.byId(drillModeId);
						maid.setAndSyncData(MaidPingPongExtension.PINGPONG_DATA, new MaidPingPongData(diff, drill));
					}
				}
			});
		});

		PingPongArenaCommands.registerArenaMaidHandler(new PingPongArenaCommands.ArenaMaidHandler() {
			@Override
			public int spawn50v50(ServerWorld world, ServerPlayerEntity actor, TableGeometry.TableSpec table,
								   ScoreboardBlockEntity board, MaidPingPongDifficulty difficulty) {
				return spawnArenaTeams50v50(world, actor, table, board, difficulty);
			}

			@Override
			public int clearArenaMaids(ServerWorld world, TableGeometry.TableSpec table) {
				return discardArenaMaids(world, table);
			}
		});
	}

	public static void registerClient() {
		PingPongServices.client().registerHandledScreen(MaidPingPongConfigContainer.TYPE, MaidPingPongConfigGui::new);
	}

	public static void sendDifficulty(int maidId, MaidPingPongDifficulty difficulty) {
		sendConfig(maidId, difficulty, MaidPingPongDrillMode.VERSUS);
	}

	public static void sendConfig(int maidId, MaidPingPongDifficulty difficulty, MaidPingPongDrillMode drillMode) {
		PingPongServices.PLATFORM.sendToServer(MAID_DIFFICULTY_CHANNEL, buf -> {
			buf.writeInt(maidId);
			buf.writeVarInt(difficulty.id);
			buf.writeVarInt(drillMode.id);
		});
	}

	public static SoundEvent idleSound() {
		return bridge != null ? bridge.idleSound() : null;
	}

	public static NamedScreenHandlerFactory createTaskConfigProvider(EntityMaid maid) {
		return bridge != null ? bridge.createTaskConfigProvider(maid) : null;
	}

	public static boolean isHoldingMaidPaddle(EntityMaid maid) {
		return maid != null && MaidPingPongPaddleItem.isAnyMaidPaddle(maid.getMainHandStack());
	}

	private static int spawnArenaTeams50v50(ServerWorld world, ServerPlayerEntity actor,
											 TableGeometry.TableSpec table, ScoreboardBlockEntity board,
											 MaidPingPongDifficulty difficulty) {
		if (world == null || actor == null || table == null) {
			return 0;
		}
		discardArenaMaids(world, table);
		ArenaBallPredictionCache.clear();
		double radius = table.isGiant ? 46.0 : 20.0;
		List<PingPongBallEntity> staleBalls = world.getEntitiesByClass(
				PingPongBallEntity.class,
				Box.of(table.center, radius * 2.0, 24.0, radius * 2.0),
				b -> true);
		for (int i = 0; i < staleBalls.size(); i++) {
			staleBalls.get(i).discard();
		}

		MaidPingPongDifficulty chosenDiff = difficulty != null ? difficulty : MaidPingPongDifficulty.NORMAL;
		int teamSize = 50;
		List<LivingEntity> teamA = new ArrayList<LivingEntity>(teamSize);
		List<LivingEntity> teamB = new ArrayList<LivingEntity>(teamSize);
		BlockPos anchor = table.anchor != null ? table.anchor : BlockPos.ofFloored(table.center);

		for (int s = 0; s < 2; s++) {
			int sideSign = s == 0 ? -1 : 1;
			List<LivingEntity> list = s == 0 ? teamA : teamB;
			for (int idx = 0; idx < teamSize; idx++) {
				Vec3d spawnPos = ArenaBallPredictionCache.computeArenaGridSpot(table, sideSign, idx, teamSize);
				Vec3d toCenter = table.center.subtract(spawnPos);
				float yaw = (float) (MathHelper.atan2(toCenter.z, toCenter.x) * 57.29577951308232) - 90.0F;
				EntityMaid maid = new EntityMaid(world);
				maid.refreshPositionAndAngles(spawnPos.x, spawnPos.y, spawnPos.z, yaw, 0.0F);
				maid.initialize(world, world.getLocalDifficulty(BlockPos.ofFloored(spawnPos)),
						SpawnReason.COMMAND, null, null);
				maid.setYaw(yaw);
				maid.setHeadYaw(yaw);
				maid.bodyYaw = yaw;
				maid.setOwner(actor);
				maid.setHomeModeEnable(true);
				maid.getSchedulePos().setWorkPos(anchor);
				maid.getSchedulePos().setIdlePos(anchor);
				maid.getSchedulePos().setSleepPos(anchor);
				maid.getSchedulePos().setHomeModeEnable(maid, anchor);
				maid.setStackInHand(Hand.MAIN_HAND, new ItemStack(ModItems.GIANT_MAID_PINGPONG_PADDLE));
				ItemsUtil.giveItemToMaid(maid, new ItemStack(ModItems.PINGPONG_BALL, 4));
				TaskManager.findTask(MaidPingPongTask.UID).ifPresent(maid::setTask);
				maid.setAndSyncData(MaidPingPongExtension.PINGPONG_DATA,
						new MaidPingPongData(chosenDiff, MaidPingPongDrillMode.VERSUS));
				maid.addCommandTag(ARENA_MAID_TAG);
				if (world.spawnEntity(maid)) {
					list.add(maid);
				}
			}
		}

		if (board != null) {
			board.setNoRulesRostersAndStart(world, teamA, teamB, -1, true);
		}
		return teamA.size() + teamB.size();
	}

	private static int discardArenaMaids(ServerWorld world, TableGeometry.TableSpec table) {
		ArenaBallPredictionCache.clear();
		Vec3d center = table != null ? table.center : Vec3d.ZERO;
		double radius = (table != null && table.isGiant) ? 54.0 : 28.0;
		List<EntityMaid> maids = world.getEntitiesByClass(
				EntityMaid.class,
				Box.of(center, radius * 2.0, 24.0, radius * 2.0),
				m -> m != null && m.getCommandTags().contains(ARENA_MAID_TAG));
		for (int i = 0; i < maids.size(); i++) {
			maids.get(i).discard();
		}
		return maids.size();
	}

	public static boolean isPlayerHoldingAnyPaddle(net.minecraft.entity.player.PlayerEntity player) {
		return player != null && player.getMainHandStack().getItem() instanceof PingPongPaddleItem;
	}

	/** 检查女仆背包与副手内是否持有至少 1 颗乒乓球（无球则不发球）。 */
	public static boolean hasPingPongBall(EntityMaid maid) {
		if (maid == null) {
			return false;
		}
		if (maid.getOffHandStack().isOf(ModItems.PINGPONG_BALL)) {
			return true;
		}
		return bridge != null && bridge.hasPingPongBallInInv(maid);
	}

	/** 从女仆背包或副手中取出 1 颗乒乓球用于发球；没有球返回 false。 */
	public static boolean consumePingPongBall(EntityMaid maid) {
		if (maid == null) {
			return false;
		}
		ItemStack offhand = maid.getOffHandStack();
		if (offhand.isOf(ModItems.PINGPONG_BALL)) {
			offhand.decrement(1);
			return true;
		}
		return bridge != null && bridge.consumePingPongBallInInv(maid);
	}
}
