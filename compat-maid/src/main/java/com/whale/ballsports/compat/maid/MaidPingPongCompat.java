package com.whale.ballsports.compat.maid;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.MaidSchedule;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.github.tartaricacid.touhoulittlemaid.util.ItemsUtil;
import com.whale.ballsports.BallSportsMod;
import com.whale.ballsports.compat.maid.badminton.BadmintonPredictionCache;
import com.whale.ballsports.compat.maid.badminton.MaidBadmintonBehavior;
import com.whale.ballsports.compat.maid.pingpong.ArenaBallPredictionCache;
import com.whale.ballsports.compat.maid.pingpong.MaidPingPongBehavior;
import com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity;
import com.whale.ballsports.sport.badminton.item.BadmintonRacketItem;
import com.whale.ballsports.sport.badminton.item.MaidBadmintonRacketItem;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import com.whale.ballsports.sport.pingpong.entity.PingPongBallEntity;
import com.whale.ballsports.sport.pingpong.item.MaidPingPongPaddleItem;
import com.whale.ballsports.core.registry.ModItems;
import com.whale.ballsports.sport.pingpong.item.PingPongPaddleItem;
import com.whale.ballsports.core.match.MatchBallHelper;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.core.match.ScoreboardMatchRegistry;
import com.whale.ballsports.core.platform.BallSportsServices;
import net.minecraft.item.Item;
import com.whale.ballsports.core.server.BallSportsCommands;
import com.whale.ballsports.core.registry.Registrar;
import com.whale.ballsports.sport.pingpong.physics.TableGeometry;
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
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 车万女仆联动通用初始化与网络通道（Fabric Orihime 与 Forge 官方 1.5.3 共用）。
 */
public final class MaidPingPongCompat {

	public static final Identifier MAID_DIFFICULTY_CHANNEL = BallSportsMod.id("maid_pingpong_difficulty");
	public static final String MODEL_WINE_FOX = "geckolib:winefox";
	public static final String MODEL_SNOW_FOX = "geckolib:winefox_blue";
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
		ShuttlecockEntity.registerReturnHandler((entity, stack) -> {
			if (entity instanceof EntityMaid) {
				ItemsUtil.giveItemToMaid((EntityMaid) entity, stack);
			}
		});
		com.whale.ballsports.core.match.ScoreboardMatchRegistry.registerMaidHooks(
				mob -> !(mob instanceof EntityMaid)
						|| MaidBallSportsTask.UID.equals(((EntityMaid) mob).getTask().getUid()),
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
		com.whale.ballsports.core.match.ScoreboardMatchRegistry.registerBadmintonMaidHook(
				mob -> !(mob instanceof EntityMaid)
						|| MaidBallSportsTask.UID.equals(((EntityMaid) mob).getTask().getUid())
		);
		ScoreboardMatchRegistry.registerMaidMatchBallBridge(new ScoreboardMatchRegistry.MaidMatchBallBridge() {
			@Override
			public int countMatchBalls(LivingEntity entity, BlockPos boardPos, UUID sessionUuid) {
				return entity instanceof EntityMaid
						? countMaidMatchBalls((EntityMaid) entity, boardPos, sessionUuid)
						: 0;
			}

			@Override
			public boolean hasAnyBallInHandOrInv(LivingEntity entity, Item expectedItem) {
				if (!(entity instanceof EntityMaid) || expectedItem == null) {
					return false;
				}
				EntityMaid maid = (EntityMaid) entity;
				if (expectedItem == ModItems.SHUTTLECOCK) {
					return hasShuttlecock(maid);
				}
				if (expectedItem == ModItems.PINGPONG_BALL) {
					return hasPingPongBall(maid);
				}
				return false;
			}

			@Override
			public boolean giveMatchBall(LivingEntity entity, ItemStack matchBall) {
				if (!(entity instanceof EntityMaid) || matchBall.isEmpty()) {
					return false;
				}
				EntityMaid maid = (EntityMaid) entity;
				if (maid.getOffHandStack().isEmpty()) {
					maid.setStackInHand(Hand.OFF_HAND, matchBall);
					return true;
				}
				ItemsUtil.giveItemToMaid(maid, matchBall);
				return countMaidMatchBalls(maid,
						MatchBallHelper.getBoardPos(matchBall),
						MatchBallHelper.getSessionUuid(matchBall)) > 0;
			}

			@Override
			public int reclaimMaidMatchBalls(LivingEntity entity, BlockPos filterBoardPos, UUID filterSessionUuid,
											 boolean removeOnlyInvalid, int maxKeep) {
				return entity instanceof EntityMaid
						? reclaimMatchBallsOnMaid((EntityMaid) entity, filterBoardPos, filterSessionUuid, removeOnlyInvalid, maxKeep)
						: 0;
			}

			@Override
			public void reclaimNearbyMaids(ServerWorld world, Box venueBox, BlockPos filterBoardPos,
										   UUID filterSessionUuid, boolean removeOnlyInvalid, UUID exemptUuid) {
				if (world == null || venueBox == null) {
					return;
				}
				List<EntityMaid> maids = world.getEntitiesByClass(EntityMaid.class, venueBox, m -> m != null);
				for (int i = 0; i < maids.size(); i++) {
					EntityMaid m = maids.get(i);
					int keep = (exemptUuid != null && exemptUuid.equals(m.getUuid()) && !removeOnlyInvalid) ? 1 : 0;
					reclaimMatchBallsOnMaid(m, filterBoardPos, filterSessionUuid, removeOnlyInvalid, keep);
				}
			}
		});
		BallSportsServices.PLATFORM.registerC2S(MAID_DIFFICULTY_CHANNEL, (server, player, buf) -> {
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

		BallSportsCommands.registerArenaMaidHandler(new BallSportsCommands.ArenaMaidHandler() {
			@Override
			public int spawnArenaTeams(ServerWorld world, ServerPlayerEntity actor, TableGeometry.TableSpec table,
									   ScoreboardBlockEntity board, int perSide, MaidPingPongDifficulty difficulty) {
				return MaidPingPongCompat.spawnArenaTeams(world, actor, table, board, perSide, difficulty);
			}

			@Override
			public int clearArenaMaids(ServerWorld world, TableGeometry.TableSpec table) {
				return discardArenaMaids(world, table);
			}

			@Override
			public int setArenaSkins(ServerWorld world, TableGeometry.TableSpec table, ScoreboardBlockEntity board,
									 String teamTarget, String modelId) {
				return applyArenaSkins(world, table, board, teamTarget, modelId);
			}

			@Override
			public String diagnoseArenaMaids(ServerWorld world, TableGeometry.TableSpec table, ScoreboardBlockEntity board) {
				return buildArenaDiagnostics(world, table, board);
			}

			@Override
			public int spawnBadmintonTeams(ServerWorld world, ServerPlayerEntity actor, BadmintonCourtGeometry.CourtSpec court,
										   ScoreboardBlockEntity board, int perSide, MaidPingPongDifficulty difficulty) {
				return MaidPingPongCompat.spawnBadmintonTeams(world, actor, court, board, perSide, difficulty);
			}

			@Override
			public int clearBadmintonMaids(ServerWorld world, BadmintonCourtGeometry.CourtSpec court) {
				return discardBadmintonMaids(world, court);
			}

			@Override
			public int setBadmintonSkins(ServerWorld world, BadmintonCourtGeometry.CourtSpec court, ScoreboardBlockEntity board,
										 String teamTarget, String modelId) {
				return applyBadmintonSkins(world, court, board, teamTarget, modelId);
			}

			@Override
			public String diagnoseBadmintonMaids(ServerWorld world, BadmintonCourtGeometry.CourtSpec court, ScoreboardBlockEntity board) {
				return buildBadmintonDiagnostics(world, court, board);
			}
		});
	}

	public static void registerClient() {
		BallSportsServices.client().registerHandledScreen(MaidPingPongConfigContainer.TYPE, MaidPingPongConfigGui::new);
	}

	public static void sendDifficulty(int maidId, MaidPingPongDifficulty difficulty) {
		sendConfig(maidId, difficulty, MaidPingPongDrillMode.VERSUS);
	}

	public static void sendConfig(int maidId, MaidPingPongDifficulty difficulty, MaidPingPongDrillMode drillMode) {
		BallSportsServices.PLATFORM.sendToServer(MAID_DIFFICULTY_CHANNEL, buf -> {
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

	private static int spawnArenaTeams(ServerWorld world, ServerPlayerEntity actor,
									   TableGeometry.TableSpec table, ScoreboardBlockEntity board,
									   int perSide, MaidPingPongDifficulty difficulty) {
		if (world == null || actor == null || table == null) {
			return 0;
		}
		discardArenaMaids(world, table);
		ArenaBallPredictionCache.clear();
		double radius = table.isGiant ? 64.0 : 20.0;
		List<PingPongBallEntity> staleBalls = world.getEntitiesByClass(
				PingPongBallEntity.class,
				Box.of(table.center, radius * 2.0, 24.0, radius * 2.0),
				b -> true);
		for (int i = 0; i < staleBalls.size(); i++) {
			staleBalls.get(i).discard();
		}

		MaidPingPongDifficulty chosenDiff = difficulty != null ? difficulty : MaidPingPongDifficulty.NORMAL;
		int teamSize = MathHelper.clamp(perSide, 1, 50);
		List<LivingEntity> teamA = new ArrayList<LivingEntity>(teamSize);
		List<LivingEntity> teamB = new ArrayList<LivingEntity>(teamSize);

		for (int s = 0; s < 2; s++) {
			int sideSign = s == 0 ? -1 : 1;
			List<LivingEntity> list = s == 0 ? teamA : teamB;
			String factionModelId = sideSign < 0 ? MODEL_WINE_FOX : MODEL_SNOW_FOX;
			for (int idx = 0; idx < teamSize; idx++) {
				Vec3d spawnPos = ArenaBallPredictionCache.computeArenaGridSpot(table, sideSign, idx, teamSize);
				BlockPos maidHomePos = BlockPos.ofFloored(spawnPos);
				Vec3d toCenter = table.center.subtract(spawnPos);
				float yaw = (float) (MathHelper.atan2(toCenter.z, toCenter.x) * 57.29577951308232) - 90.0F;
				EntityMaid maid = new EntityMaid(world);
				maid.refreshPositionAndAngles(spawnPos.x, spawnPos.y, spawnPos.z, yaw, 0.0F);
				maid.initialize(world, world.getLocalDifficulty(maidHomePos),
						SpawnReason.COMMAND, null, null);
				// 在 initialize 之后统一设置阵营皮肤与全天居家模式（Home 锚定到女仆自身端线格，严禁锚到球台中心）
				maid.setModelId(factionModelId);
				maid.setYaw(yaw);
				maid.setHeadYaw(yaw);
				maid.bodyYaw = yaw;
				maid.setOwner(actor);
				maid.setInSittingPose(false);
				maid.setSchedule(MaidSchedule.ALL);
				maid.setHomeModeEnable(true);
				maid.getSchedulePos().setWorkPos(maidHomePos);
				maid.getSchedulePos().setIdlePos(maidHomePos);
				maid.getSchedulePos().setSleepPos(maidHomePos);
				maid.getSchedulePos().setDimension(world.getRegistryKey().getValue());
				maid.getSchedulePos().setConfigured(true);
				maid.getSchedulePos().setHomeModeEnable(maid, maidHomePos);
				maid.setPositionTarget(maidHomePos, 64);
				maid.setStackInHand(Hand.MAIN_HAND, new ItemStack(ModItems.GIANT_MAID_PINGPONG_PADDLE));
				if (board == null) {
					maid.setStackInHand(Hand.OFF_HAND, new ItemStack(ModItems.PINGPONG_BALL, 1));
				}
				TaskManager.findTask(MaidBallSportsTask.UID).ifPresent(maid::setTask);
				maid.setAndSyncData(MaidPingPongExtension.PINGPONG_DATA,
						new MaidPingPongData(chosenDiff, MaidPingPongDrillMode.VERSUS));
				maid.addCommandTag(ARENA_MAID_TAG);
				if (world.spawnEntity(maid)) {
					maid.refreshBrain(world);
					list.add(maid);
				}
			}
		}

		if (board != null) {
			board.setNoRulesRostersAndStart(world, teamA, teamB, -1, true);
		}
		BallSportsMod.LOGGER.info(
				"[ballsports] {}v{} spawn complete: teamA={} ({}), teamB={} ({}), diff={}, board={}, server={}",
				teamSize, teamSize, teamA.size(), MODEL_WINE_FOX, teamB.size(), MODEL_SNOW_FOX, chosenDiff.name(),
				board != null ? board.getPos().toShortString() : "none",
				board != null ? board.getCurrentServerUuid() : "none");
		return teamA.size() + teamB.size();
	}

	public static String resolveModelAlias(String rawModelId) {
		if (rawModelId == null) {
			return MODEL_WINE_FOX;
		}
		String trimmed = rawModelId.trim();
		String lower = trimmed.toLowerCase(Locale.ROOT);
		if ("wine_fox".equals(lower) || "winefox".equals(lower) || "red_fox".equals(lower) || "酒狐".equals(trimmed)) {
			return MODEL_WINE_FOX;
		}
		if ("snow_fox".equals(lower) || "snowfox".equals(lower) || "blue_fox".equals(lower)
				|| "winefox_blue".equals(lower) || "雪狐".equals(trimmed)) {
			return MODEL_SNOW_FOX;
		}
		return trimmed;
	}

	private static int applyArenaSkins(ServerWorld world, TableGeometry.TableSpec table, ScoreboardBlockEntity board,
									   String teamTarget, String rawModelId) {
		if (world == null || rawModelId == null || rawModelId.trim().isEmpty()) {
			return 0;
		}
		String resolvedModelId = resolveModelAlias(rawModelId);
		String teamKey = teamTarget == null ? "all" : teamTarget.trim().toLowerCase(Locale.ROOT);
		Set<EntityMaid> targets = new LinkedHashSet<EntityMaid>();

		if (board != null && board.isNoRulesMode()) {
			int sideA = board.getSideSignA();
			if ("a".equals(teamKey) || "all".equals(teamKey)) {
				collectTeamMaids(world, board.getNoRulesTeamCopy(sideA), targets);
			}
			if ("b".equals(teamKey) || "all".equals(teamKey)) {
				collectTeamMaids(world, board.getNoRulesTeamCopy(-sideA), targets);
			}
		}

		Vec3d center = table != null ? table.center : (board != null ? Vec3d.ofCenter(board.getPos()) : null);
		if (center != null) {
			double radius = (table != null && table.isGiant) ? 72.0 : 28.0;
			Vec3d uAxis = (table == null || table.alongX) ? new Vec3d(1.0, 0.0, 0.0) : new Vec3d(0.0, 0.0, 1.0);
			int sideA = board != null ? board.getSideSignA() : -1;
			List<EntityMaid> nearby = world.getEntitiesByClass(
					EntityMaid.class,
					Box.of(center, radius * 2.0, 24.0, radius * 2.0),
					m -> m != null && m.isAlive() && (m.getCommandTags().contains(ARENA_MAID_TAG) || isHoldingMaidPaddle(m)));
			for (int i = 0; i < nearby.size(); i++) {
				EntityMaid m = nearby.get(i);
				if ("all".equals(teamKey)) {
					targets.add(m);
				} else {
					int assigned = board != null ? board.assignedSideSign(m.getUuid()) : 0;
					if (assigned == 0) {
						double u = m.getPos().subtract(center).dotProduct(uAxis);
						assigned = u < 0.0 ? -1 : 1;
					}
					boolean isA = (assigned == sideA);
					if (("a".equals(teamKey) && isA) || ("b".equals(teamKey) && !isA)) {
						targets.add(m);
					}
				}
			}
		}

		int updated = 0;
		for (EntityMaid m : targets) {
			m.setModelId(resolvedModelId);
			updated++;
		}
		BallSportsMod.LOGGER.info("[ballsports] Applied arena skin team={} model={} count={}", teamKey, resolvedModelId, updated);
		return updated;
	}

	private static void collectTeamMaids(ServerWorld world, List<UUID> uuids, Set<EntityMaid> out) {
		for (int i = 0; i < uuids.size(); i++) {
			Entity e = world.getEntity(uuids.get(i));
			if (e instanceof EntityMaid && e.isAlive()) {
				out.add((EntityMaid) e);
			}
		}
	}

	private static String buildArenaDiagnostics(ServerWorld world, TableGeometry.TableSpec table, ScoreboardBlockEntity board) {
		Vec3d center = table != null ? table.center : (board != null ? Vec3d.ofCenter(board.getPos()) : Vec3d.ZERO);
		double radius = (table != null && table.isGiant) ? 72.0 : 28.0;
		List<EntityMaid> maids = world.getEntitiesByClass(
				EntityMaid.class,
				Box.of(center, radius * 2.0, 24.0, radius * 2.0),
				m -> m != null && m.isAlive());
		int pingTask = 0;
		int homeCount = 0;
		int sittingCount = 0;
		int paddleCount = 0;
		int ballCount = 0;
		int anchorTrapped = 0;
		Map<String, Integer> skins = new HashMap<String, Integer>();
		BlockPos tableAnchor = table != null ? table.anchor : null;
		UUID serverUuid = board != null ? board.getCurrentServerUuid() : null;
		String serverInfo = "none";

		for (int i = 0; i < maids.size(); i++) {
			EntityMaid m = maids.get(i);
			if (m.getTask() != null && MaidBallSportsTask.UID.equals(m.getTask().getUid())) {
				pingTask++;
			}
			if (m.isHomeModeEnable()) {
				homeCount++;
			}
			if (m.isMaidInSittingPose()) {
				sittingCount++;
			}
			if (isHoldingMaidPaddle(m)) {
				paddleCount++;
			}
			if (hasPingPongBall(m)) {
				ballCount++;
			}
			if (tableAnchor != null && tableAnchor.equals(m.getSchedulePos().getWorkPos())) {
				anchorTrapped++;
			}
			String modelId = m.getModelId();
			Integer prev = skins.get(modelId);
			skins.put(modelId, prev == null ? 1 : prev + 1);
			if (serverUuid != null && serverUuid.equals(m.getUuid())) {
				serverInfo = String.format(Locale.ROOT,
						"pos=(%.1f,%.1f,%.1f),distCenter=%.1f,task=%s,home=%s,sit=%s,ball=%s,workPos=%s",
						m.getX(), m.getY(), m.getZ(),
						m.getPos().distanceTo(center),
						m.getTask() != null ? m.getTask().getUid().toString() : "null",
						m.isHomeModeEnable(), m.isMaidInSittingPose(), hasPingPongBall(m),
						m.getSchedulePos().getWorkPos().toShortString());
			}
		}
		List<PingPongBallEntity> balls = world.getEntitiesByClass(
				PingPongBallEntity.class,
				Box.of(center, radius * 2.0, 24.0, radius * 2.0),
				b -> !b.isRemoved());
		String ballInfo = balls.isEmpty() ? "none"
				: String.format(Locale.ROOT, "pos=(%.1f,%.1f,%.1f),await=%s,age=%d",
				balls.get(0).getX(), balls.get(0).getY(), balls.get(0).getZ(),
				balls.get(0).isAwaitingServe(), balls.get(0).age);
		return String.format(Locale.ROOT,
				"maids=%d, taskPingPong=%d, home=%d, sitting=%d, paddle=%d, hasBall=%d, workAtTableCenter=%d\nskins=%s\nserver=%s\nball=%s",
				maids.size(), pingTask, homeCount, sittingCount, paddleCount, ballCount, anchorTrapped,
				skins, serverInfo, ballInfo);
	}

	private static int discardArenaMaids(ServerWorld world, TableGeometry.TableSpec table) {
		ArenaBallPredictionCache.clear();
		Vec3d center = table != null ? table.center : Vec3d.ZERO;
		double radius = (table != null && table.isGiant) ? 72.0 : 28.0;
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
		return player != null && (player.getMainHandStack().getItem() instanceof PingPongPaddleItem
				|| player.getMainHandStack().getItem() instanceof BadmintonRacketItem);
	}

	/** 羽毛球场女仆生成：酒狐 vs 雪狐，自动装备女仆羽毛球拍与羽毛球并绑定 21 分无规则大乱斗/对抗。 */
	private static int spawnBadmintonTeams(ServerWorld world, ServerPlayerEntity actor,
										   BadmintonCourtGeometry.CourtSpec court, ScoreboardBlockEntity board,
										   int perSide, MaidPingPongDifficulty difficulty) {
		if (world == null || actor == null || court == null) {
			return 0;
		}
		discardBadmintonMaids(world, court);
		BadmintonPredictionCache.clear();
		List<ShuttlecockEntity> stale = world.getEntitiesByClass(
				ShuttlecockEntity.class, Box.of(court.center, 72.0, 256.0, 72.0), s -> true);
		for (int i = 0; i < stale.size(); i++) {
			stale.get(i).discard();
		}

		MaidPingPongDifficulty chosenDiff = difficulty != null ? difficulty : MaidPingPongDifficulty.NORMAL;
		int teamSize = MathHelper.clamp(perSide, 1, 20);
		List<LivingEntity> teamA = new ArrayList<LivingEntity>(teamSize);
		List<LivingEntity> teamB = new ArrayList<LivingEntity>(teamSize);

		for (int s = 0; s < 2; s++) {
			int sideSign = s == 0 ? -1 : 1;
			List<LivingEntity> list = s == 0 ? teamA : teamB;
			String factionModelId = sideSign < 0 ? MODEL_WINE_FOX : MODEL_SNOW_FOX;
			for (int idx = 0; idx < teamSize; idx++) {
				Vec3d spawnPos = BadmintonPredictionCache.computeCourtGridSpot(court, sideSign, idx, teamSize);
				BlockPos maidHomePos = BlockPos.ofFloored(spawnPos);
				Vec3d toCenter = court.center.subtract(spawnPos);
				float yaw = (float) (MathHelper.atan2(toCenter.z, toCenter.x) * 57.29577951308232) - 90.0F;
				EntityMaid maid = new EntityMaid(world);
				maid.refreshPositionAndAngles(spawnPos.x, spawnPos.y, spawnPos.z, yaw, 0.0F);
				maid.initialize(world, world.getLocalDifficulty(maidHomePos), SpawnReason.COMMAND, null, null);
				maid.setModelId(factionModelId);
				maid.setYaw(yaw);
				maid.setHeadYaw(yaw);
				maid.bodyYaw = yaw;
				maid.setOwner(actor);
				maid.setInSittingPose(false);
				maid.setSchedule(MaidSchedule.ALL);
				maid.setHomeModeEnable(true);
				maid.getSchedulePos().setWorkPos(maidHomePos);
				maid.getSchedulePos().setIdlePos(maidHomePos);
				maid.getSchedulePos().setSleepPos(maidHomePos);
				maid.getSchedulePos().setDimension(world.getRegistryKey().getValue());
				maid.getSchedulePos().setConfigured(true);
				maid.getSchedulePos().setHomeModeEnable(maid, maidHomePos);
				maid.setPositionTarget(maidHomePos, 36);
				maid.setStackInHand(Hand.MAIN_HAND, new ItemStack(ModItems.MAID_BADMINTON_RACKET));
				if (board == null) {
					maid.setStackInHand(Hand.OFF_HAND, new ItemStack(ModItems.SHUTTLECOCK, 1));
				}
				TaskManager.findTask(MaidBallSportsTask.UID).ifPresent(maid::setTask);
				maid.setAndSyncData(MaidPingPongExtension.PINGPONG_DATA,
						new MaidPingPongData(chosenDiff, MaidPingPongDrillMode.VERSUS));
				maid.addCommandTag(ARENA_MAID_TAG);
				if (world.spawnEntity(maid)) {
					maid.refreshBrain(world);
					list.add(maid);
				}
			}
		}
		if (board != null) {
			board.configureForBadminton();
			if (teamA.size() == 1 && teamB.size() == 1) {
				board.setSinglesPairAndStart(world, teamA.get(0), teamB.get(0), -1, true);
			} else {
				board.setNoRulesRostersAndStart(world, teamA, teamB, -1, true);
			}
		}
		return teamA.size() + teamB.size();
	}

	private static int discardBadmintonMaids(ServerWorld world, BadmintonCourtGeometry.CourtSpec court) {
		BadmintonPredictionCache.clear();
		Vec3d center = court != null ? court.center : Vec3d.ZERO;
		List<EntityMaid> maids = world.getEntitiesByClass(
				EntityMaid.class,
				Box.of(center, 72.0, 24.0, 72.0),
				m -> m != null && m.getCommandTags().contains(ARENA_MAID_TAG));
		for (int i = 0; i < maids.size(); i++) {
			maids.get(i).discard();
		}
		return maids.size();
	}

	private static int applyBadmintonSkins(ServerWorld world, BadmintonCourtGeometry.CourtSpec court,
										 ScoreboardBlockEntity board, String teamTarget, String rawModelId) {
		if (world == null || rawModelId == null || rawModelId.trim().isEmpty()) {
			return 0;
		}
		String resolvedModelId = resolveModelAlias(rawModelId);
		String teamKey = teamTarget == null ? "all" : teamTarget.trim().toLowerCase(Locale.ROOT);
		Set<EntityMaid> targets = new LinkedHashSet<EntityMaid>();
		Vec3d center = court != null ? court.center : (board != null ? Vec3d.ofCenter(board.getPos()) : null);
		if (center != null) {
			Vec3d uAxis = court != null ? court.uAxis() : new Vec3d(1.0, 0.0, 0.0);
			int sideA = board != null ? board.getSideSignA() : -1;
			List<EntityMaid> nearby = world.getEntitiesByClass(
					EntityMaid.class, Box.of(center, 72.0, 24.0, 72.0),
					m -> m != null && m.isAlive() && (m.getCommandTags().contains(ARENA_MAID_TAG)
							|| m.getMainHandStack().getItem() instanceof MaidBadmintonRacketItem));
			for (int i = 0; i < nearby.size(); i++) {
				EntityMaid m = nearby.get(i);
				if ("all".equals(teamKey)) {
					targets.add(m);
				} else {
					int assigned = board != null ? board.assignedSideSign(m.getUuid()) : 0;
					if (assigned == 0) {
						assigned = m.getPos().subtract(center).dotProduct(uAxis) < 0.0 ? -1 : 1;
					}
					boolean isA = (assigned == sideA);
					if (("a".equals(teamKey) && isA) || ("b".equals(teamKey) && !isA)) {
						targets.add(m);
					}
				}
			}
		}
		int updated = 0;
		for (EntityMaid m : targets) {
			m.setModelId(resolvedModelId);
			updated++;
		}
		return updated;
	}

	private static String buildBadmintonDiagnostics(ServerWorld world, BadmintonCourtGeometry.CourtSpec court,
													ScoreboardBlockEntity board) {
		Vec3d center = court != null ? court.center : (board != null ? Vec3d.ofCenter(board.getPos()) : Vec3d.ZERO);
		List<EntityMaid> maids = world.getEntitiesByClass(
				EntityMaid.class, Box.of(center, 72.0, 24.0, 72.0), m -> m != null && m.isAlive());
		int taskBad = 0;
		int racket = 0;
		int shuttle = 0;
		for (int i = 0; i < maids.size(); i++) {
			EntityMaid m = maids.get(i);
			if (m.getTask() != null && MaidBallSportsTask.UID.equals(m.getTask().getUid())) {
				taskBad++;
			}
			if (m.getMainHandStack().getItem() instanceof MaidBadmintonRacketItem) {
				racket++;
			}
			if (hasShuttlecock(m)) {
				shuttle++;
			}
		}
		List<ShuttlecockEntity> shuttles = world.getEntitiesByClass(
				ShuttlecockEntity.class, Box.of(center, 72.0, 256.0, 72.0), s -> !s.isRemoved());
		String sInfo = shuttles.isEmpty() ? "none"
				: String.format(Locale.ROOT, "pos=(%.1f,%.1f,%.1f),await=%s,age=%d",
				shuttles.get(0).getX(), shuttles.get(0).getY(), shuttles.get(0).getZ(),
				shuttles.get(0).isAwaitingServe(), shuttles.get(0).age);
		return String.format(Locale.ROOT,
				"maids=%d, taskBadminton=%d, racket=%d, hasShuttle=%d\nshuttle=%s",
				maids.size(), taskBad, racket, shuttle, sInfo);
	}

	public static boolean hasShuttlecock(EntityMaid maid) {
		if (maid == null) {
			return false;
		}
		if (maid.getOffHandStack().isOf(ModItems.SHUTTLECOCK)) {
			return true;
		}
		return bridge != null && bridge.hasShuttlecockInInv(maid);
	}

	public static boolean consumeShuttlecock(EntityMaid maid) {
		return !consumeShuttlecockStack(maid).isEmpty();
	}

	public static ItemStack consumeShuttlecockStack(EntityMaid maid) {
		if (maid == null) {
			return ItemStack.EMPTY;
		}
		ItemStack offhand = maid.getOffHandStack();
		if (offhand.isOf(ModItems.SHUTTLECOCK)) {
			ItemStack one = offhand.copy();
			one.setCount(1);
			offhand.decrement(1);
			return one;
		}
		return bridge != null ? bridge.consumeShuttlecockStackInInv(maid) : ItemStack.EMPTY;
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
		return !consumePingPongBallStack(maid).isEmpty();
	}

	public static ItemStack consumePingPongBallStack(EntityMaid maid) {
		if (maid == null) {
			return ItemStack.EMPTY;
		}
		ItemStack offhand = maid.getOffHandStack();
		if (offhand.isOf(ModItems.PINGPONG_BALL)) {
			ItemStack one = offhand.copy();
			one.setCount(1);
			offhand.decrement(1);
			return one;
		}
		return bridge != null ? bridge.consumePingPongBallStackInInv(maid) : ItemStack.EMPTY;
	}

	public static int countMaidMatchBalls(EntityMaid maid, BlockPos boardPos, UUID sessionUuid) {
		if (maid == null) {
			return 0;
		}
		int total = 0;
		ItemStack off = maid.getOffHandStack();
		if (MatchBallHelper.matchesSession(off, boardPos, sessionUuid)) {
			total += off.getCount();
		}
		ItemStack main = maid.getMainHandStack();
		if (main != off && MatchBallHelper.matchesSession(main, boardPos, sessionUuid)) {
			total += main.getCount();
		}
		if (bridge != null) {
			total += bridge.countMatchingInInv(maid, stack -> MatchBallHelper.matchesSession(stack, boardPos, sessionUuid));
		}
		return total;
	}

	public static void reclaimInvalidMatchBallsForMaid(EntityMaid maid) {
		if (maid != null && !maid.getWorld().isClient) {
			reclaimMatchBallsOnMaid(maid, null, null, true, 0);
		}
	}

	public static int reclaimMatchBallsOnMaid(EntityMaid maid, BlockPos filterBoardPos, UUID filterSessionUuid,
											   boolean removeOnlyInvalid, int maxKeep) {
		if (maid == null) {
			return 0;
		}
		java.util.function.Predicate<ItemStack> shouldRemove = stack -> {
			if (!MatchBallHelper.isMatchBall(stack)) {
				return false;
			}
			if (removeOnlyInvalid) {
				return !MatchBallHelper.isValidHeldMatchBall(maid.getWorld(), maid, stack);
			}
			if (filterBoardPos == null && filterSessionUuid == null) {
				return true;
			}
			return MatchBallHelper.matchesSession(stack, filterBoardPos, filterSessionUuid)
					|| !MatchBallHelper.isValidHeldMatchBall(maid.getWorld(), maid, stack);
		};
		ItemStack preserved = ItemStack.EMPTY;
		if (maxKeep > 0) {
			ItemStack off = maid.getOffHandStack();
			ItemStack main = maid.getMainHandStack();
			int offCnt = shouldRemove.test(off) ? off.getCount() : 0;
			int mainCnt = (main != off && shouldRemove.test(main)) ? main.getCount() : 0;
			int invCnt = bridge != null ? bridge.countMatchingInInv(maid, shouldRemove) : 0;
			if (offCnt + mainCnt + invCnt <= maxKeep) {
				return 0;
			}
			if (offCnt > 0) {
				preserved = off.copy();
				preserved.setCount(1);
			} else if (mainCnt > 0) {
				preserved = main.copy();
				preserved.setCount(1);
			} else if (invCnt > 0 && bridge != null) {
				return bridge.reclaimMatchingInInv(maid, shouldRemove, maxKeep);
			}
		}

		int removed = 0;
		if (shouldRemove.test(maid.getOffHandStack())) {
			removed += maid.getOffHandStack().getCount();
			maid.setStackInHand(Hand.OFF_HAND, ItemStack.EMPTY);
		}
		if (shouldRemove.test(maid.getMainHandStack())) {
			removed += maid.getMainHandStack().getCount();
			maid.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
		}
		if (bridge != null) {
			removed += bridge.reclaimMatchingInInv(maid, shouldRemove, 0);
		}
		if (!preserved.isEmpty()) {
			if (maid.getOffHandStack().isEmpty()) {
				maid.setStackInHand(Hand.OFF_HAND, preserved);
			} else {
				ItemsUtil.giveItemToMaid(maid, preserved);
			}
			removed = Math.max(0, removed - 1);
		}
		return removed;
	}
}
