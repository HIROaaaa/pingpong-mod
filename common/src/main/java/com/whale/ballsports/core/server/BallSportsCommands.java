package com.whale.ballsports.core.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.whale.ballsports.compat.maid.MaidPingPongDifficulty;
import com.whale.ballsports.core.match.BallSportsMatchConfig;
import com.whale.ballsports.core.match.MatchRuleRegistry;
import com.whale.ballsports.core.match.MatchRuleSettings;
import com.whale.ballsports.sport.badminton.entity.ShuttlecockEntity;
import com.whale.ballsports.sport.badminton.physics.BadmintonCourtGeometry;
import com.whale.ballsports.sport.pingpong.entity.PingPongBallEntity;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.core.match.ScoreboardMatchRegistry;
import com.whale.ballsports.core.platform.BallSportsServices;
import com.whale.ballsports.sport.pingpong.physics.TableGeometry;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.Locale;

/**
 * 拍片导演与赛事场地指令（/ballsports arena bind|spawn50v50|clear）。
 *
 * <p>女仆生成回调由可选 {@code compat-maid} 注册，未安装车万女仆时安全降级提示，绝不触发类加载错误。</p>
 */
public final class BallSportsCommands {

	/** 可选女仆生成/清理/换肤/诊断桥接回调。 */
	public interface ArenaMaidHandler {
		int spawnArenaTeams(ServerWorld world, ServerPlayerEntity actor, TableGeometry.TableSpec table,
							ScoreboardBlockEntity board, int perSide, MaidPingPongDifficulty difficulty);

		int clearArenaMaids(ServerWorld world, TableGeometry.TableSpec table);

		int setArenaSkins(ServerWorld world, TableGeometry.TableSpec table, ScoreboardBlockEntity board,
						  String teamTarget, String modelId);

		String diagnoseArenaMaids(ServerWorld world, TableGeometry.TableSpec table, ScoreboardBlockEntity board);

		int spawnBadmintonTeams(ServerWorld world, ServerPlayerEntity actor, BadmintonCourtGeometry.CourtSpec court,
								ScoreboardBlockEntity board, int perSide, MaidPingPongDifficulty difficulty);

		int clearBadmintonMaids(ServerWorld world, BadmintonCourtGeometry.CourtSpec court);

		int setBadmintonSkins(ServerWorld world, BadmintonCourtGeometry.CourtSpec court, ScoreboardBlockEntity board,
							  String teamTarget, String modelId);

		String diagnoseBadmintonMaids(ServerWorld world, BadmintonCourtGeometry.CourtSpec court, ScoreboardBlockEntity board);
	}

	private static volatile ArenaMaidHandler maidHandler;

	private BallSportsCommands() {
	}

	public static void registerArenaMaidHandler(ArenaMaidHandler handler) {
		maidHandler = handler;
	}

	public static void register() {
		BallSportsServices.PLATFORM.registerServerCommand(BallSportsCommands::registerToDispatcher);
	}

	private static void registerToDispatcher(CommandDispatcher<ServerCommandSource> dispatcher) {
		dispatcher.register(CommandManager.literal("ballsports")
				.requires(src -> src.hasPermissionLevel(2))
				.then(CommandManager.literal("arena")
						.then(CommandManager.literal("bind")
								.executes(ctx -> executeBind(ctx.getSource())))
						.then(CommandManager.literal("spawn10v10")
								.executes(ctx -> executeSpawn(ctx.getSource(), 10, "normal"))
								.then(CommandManager.argument("difficulty", StringArgumentType.word())
										.suggests((ctx, builder) -> {
											for (String name : new String[]{"easy", "normal", "hard", "lunatic", "godlike"}) {
												builder.suggest(name);
											}
											return builder.buildFuture();
										})
										.executes(ctx -> executeSpawn(
												ctx.getSource(), 10, StringArgumentType.getString(ctx, "difficulty")))))
						.then(CommandManager.literal("spawn")
								.executes(ctx -> executeSpawn(ctx.getSource(), 10, "normal"))
								.then(CommandManager.argument("perSide", IntegerArgumentType.integer(1, 50))
										.executes(ctx -> executeSpawn(
												ctx.getSource(), IntegerArgumentType.getInteger(ctx, "perSide"), "normal"))
										.then(CommandManager.argument("difficulty", StringArgumentType.word())
												.suggests((ctx, builder) -> {
													for (String name : new String[]{"easy", "normal", "hard", "lunatic", "godlike"}) {
														builder.suggest(name);
													}
													return builder.buildFuture();
												})
												.executes(ctx -> executeSpawn(
														ctx.getSource(),
														IntegerArgumentType.getInteger(ctx, "perSide"),
														StringArgumentType.getString(ctx, "difficulty"))))))
						.then(CommandManager.literal("spawn50v50")
								.executes(ctx -> executeSpawn(ctx.getSource(), 50, "normal"))
								.then(CommandManager.argument("difficulty", StringArgumentType.word())
										.suggests((ctx, builder) -> {
											for (String name : new String[]{"easy", "normal", "hard", "lunatic", "godlike"}) {
												builder.suggest(name);
											}
											return builder.buildFuture();
										})
										.executes(ctx -> executeSpawn(
												ctx.getSource(), 50, StringArgumentType.getString(ctx, "difficulty")))))
						.then(CommandManager.literal("skin")
								.then(CommandManager.argument("team", StringArgumentType.word())
										.suggests((ctx, builder) -> {
											for (String name : new String[]{"a", "b", "all"}) {
												builder.suggest(name);
											}
											return builder.buildFuture();
										})
										.then(CommandManager.argument("model_id", StringArgumentType.greedyString())
												.suggests((ctx, builder) -> {
													for (String name : new String[]{
															"wine_fox", "snow_fox",
															"geckolib:winefox", "geckolib:winefox_blue"
													}) {
														builder.suggest(name);
													}
													return builder.buildFuture();
												})
												.executes(ctx -> executeSkin(
														ctx.getSource(),
														StringArgumentType.getString(ctx, "team"),
														StringArgumentType.getString(ctx, "model_id"))))))
						.then(CommandManager.literal("diag")
								.executes(ctx -> executeDiag(ctx.getSource())))
						.then(CommandManager.literal("clear")
								.executes(ctx -> executeClear(ctx.getSource()))))
				.then(CommandManager.literal("config")
						.then(CommandManager.literal("switchtime")
								.then(CommandManager.argument("seconds", IntegerArgumentType.integer(
												MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS,
												MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS))
										.executes(ctx -> executeSwitchTime(
												ctx.getSource(), "both", IntegerArgumentType.getInteger(ctx, "seconds"))))
								.then(CommandManager.literal("game")
										.then(CommandManager.argument("seconds", IntegerArgumentType.integer(
														MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS,
														MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS))
												.executes(ctx -> executeSwitchTime(
														ctx.getSource(), "game", IntegerArgumentType.getInteger(ctx, "seconds")))))
								.then(CommandManager.literal("midgame")
										.then(CommandManager.argument("seconds", IntegerArgumentType.integer(
														MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS,
														MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS))
												.executes(ctx -> executeSwitchTime(
														ctx.getSource(), "midgame", IntegerArgumentType.getInteger(ctx, "seconds"))))))
						.then(CommandManager.literal("startprep")
								.then(CommandManager.argument("seconds", IntegerArgumentType.integer(
												MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS,
												MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS))
										.executes(ctx -> executeSingleRuleConfig(
												ctx.getSource(),
												MatchRuleRegistry.MATCH_START_PREP_SECONDS.id,
												IntegerArgumentType.getInteger(ctx, "seconds"),
												"message.ballsports.config.startprep"))))
						.then(CommandManager.literal("staminarate")
								.then(CommandManager.argument("percent", IntegerArgumentType.integer(
												MatchRuleSettings.MIN_STAMINA_DRAIN_PERCENT,
												MatchRuleSettings.MAX_STAMINA_DRAIN_PERCENT))
										.executes(ctx -> executeSingleRuleConfig(
												ctx.getSource(),
												MatchRuleRegistry.STAMINA_DRAIN_PERCENT.id,
												IntegerArgumentType.getInteger(ctx, "percent"),
												"message.ballsports.config.staminarate"))))));
	}

	private static int executeSingleRuleConfig(ServerCommandSource source, String ruleId, int rawValue, String msgKey) {
		com.whale.ballsports.core.match.MatchRuleOption opt = MatchRuleRegistry.byId(ruleId);
		if (opt == null) {
			return 0;
		}
		int clamped = opt.clampInt(rawValue);
		BallSportsMatchConfig.setDefaultRuleInt(ruleId, clamped);
		ServerWorld world = source.getWorld();
		ScoreboardBlockEntity nearby = ScoreboardMatchRegistry.findBoardNear(world, source.getPosition());
		if (nearby != null) {
			nearby.applyRuleOptionInt(ruleId, clamped);
		}
		source.sendFeedback(() -> Text.translatable(msgKey, clamped,
				nearby != null ? 1 : 0).formatted(Formatting.AQUA), true);
		return 1;
	}

	private static int executeSwitchTime(ServerCommandSource source, String target, int rawSeconds) {
		int clamped = Math.max(MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS,
				Math.min(MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS, rawSeconds));
		boolean setGame = "both".equals(target) || "game".equals(target);
		boolean setMid = "both".equals(target) || "midgame".equals(target);
		if (setGame) {
			BallSportsMatchConfig.setDefaultRuleInt(MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS.id, clamped);
		}
		if (setMid) {
			BallSportsMatchConfig.setDefaultRuleInt(MatchRuleRegistry.MID_GAME_SWITCH_SECONDS.id, clamped);
		}
		ServerWorld world = source.getWorld();
		ScoreboardBlockEntity nearby = ScoreboardMatchRegistry.findBoardNear(world, source.getPosition());
		if (nearby != null) {
			if (setGame) {
				nearby.applyRuleOptionInt(MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS.id, clamped);
			}
			if (setMid) {
				nearby.applyRuleOptionInt(MatchRuleRegistry.MID_GAME_SWITCH_SECONDS.id, clamped);
			}
		}
		String key = "both".equals(target)
				? "message.ballsports.config.switchtime_both"
				: ("game".equals(target)
				? "message.ballsports.config.switchtime_game"
				: "message.ballsports.config.switchtime_midgame");
		source.sendFeedback(() -> Text.translatable(key, clamped,
				nearby != null ? 1 : 0).formatted(Formatting.AQUA), true);
		return 1;
	}

	private static boolean preferBadmintonVenue(Vec3d origin, TableGeometry.TableSpec table, BadmintonCourtGeometry.CourtSpec court) {
		if (court == null) {
			return false;
		}
		if (table == null) {
			return true;
		}
		return court.center.squaredDistanceTo(origin) < table.center.squaredDistanceTo(origin);
	}

	private static int executeBind(ServerCommandSource source) {
		ServerWorld world = source.getWorld();
		Vec3d origin = source.getPosition();
		TableGeometry.TableSpec table = TableGeometry.findTableSpec(world, origin);
		BadmintonCourtGeometry.CourtSpec court = BadmintonCourtGeometry.findCourtSpec(world, origin);
		boolean useBadminton = preferBadmintonVenue(origin, table, court);
		Vec3d ref = useBadminton ? court.center : (table != null ? table.center : origin);
		ScoreboardBlockEntity board = ScoreboardMatchRegistry.findBoardNear(world, ref);
		if (board == null) {
			source.sendError(Text.translatable("message.ballsports.arena.no_scoreboard"));
			return 0;
		}
		ServerPlayerEntity actor = source.getEntity() instanceof ServerPlayerEntity
				? (ServerPlayerEntity) source.getEntity() : null;
		if (useBadminton && !board.isBadmintonMode()) {
			board.configureForBadminton();
		}
		board.switchToNoRulesMode(board.isBadmintonMode() ? 21 : board.getTargetPoints());
		int countA = board.batchBindHalfCourt(world, actor, true);
		int countB = board.batchBindHalfCourt(world, actor, false);
		source.sendFeedback(() -> Text.translatable("message.ballsports.arena.bound", countA, countB)
				.formatted(Formatting.GREEN), true);
		return 1;
	}

	private static int executeSpawn(ServerCommandSource source, int perSide, String diffArg) {
		ArenaMaidHandler handler = maidHandler;
		if (handler == null) {
			source.sendError(Text.translatable("message.ballsports.arena.maid_required"));
			return 0;
		}
		ServerPlayerEntity actor = source.getEntity() instanceof ServerPlayerEntity
				? (ServerPlayerEntity) source.getEntity() : null;
		if (actor == null) {
			source.sendError(Text.translatable("message.ballsports.arena.player_only"));
			return 0;
		}
		ServerWorld world = source.getWorld();
		Vec3d origin = source.getPosition();
		TableGeometry.TableSpec table = TableGeometry.findTableSpec(world, origin);
		BadmintonCourtGeometry.CourtSpec court = BadmintonCourtGeometry.findCourtSpec(world, origin);
		boolean useBadminton = preferBadmintonVenue(origin, table, court);
		if (!useBadminton && table == null) {
			source.sendError(Text.translatable("message.ballsports.arena.no_table"));
			return 0;
		}
		MaidPingPongDifficulty diff = parseDifficulty(diffArg);
		int spawned;
		if (useBadminton) {
			ScoreboardBlockEntity board = ScoreboardMatchRegistry.findBoardNear(world, court.center);
			if (board != null && !board.isBadmintonMode()) {
				board.configureForBadminton();
			}
			spawned = handler.spawnBadmintonTeams(world, actor, court, board, perSide, diff);
		} else {
			ScoreboardBlockEntity board = ScoreboardMatchRegistry.findBoardNear(world, table.center);
			spawned = handler.spawnArenaTeams(world, actor, table, board, perSide, diff);
		}
		final MaidPingPongDifficulty usedDiff = diff;
		source.sendFeedback(() -> Text.translatable("message.ballsports.arena.spawned",
				spawned, usedDiff.label()).formatted(Formatting.GOLD), true);
		return spawned > 0 ? 1 : 0;
	}

	private static int executeClear(ServerCommandSource source) {
		ServerWorld world = source.getWorld();
		Vec3d origin = source.getPosition();
		TableGeometry.TableSpec table = TableGeometry.findTableSpec(world, origin);
		BadmintonCourtGeometry.CourtSpec court = BadmintonCourtGeometry.findCourtSpec(world, origin);
		boolean useBadminton = preferBadmintonVenue(origin, table, court);
		Vec3d center = useBadminton ? court.center : (table != null ? table.center : origin);
		int removedMaids = 0;
		ArenaMaidHandler handler = maidHandler;
		if (handler != null) {
			removedMaids = useBadminton
					? handler.clearBadmintonMaids(world, court)
					: handler.clearArenaMaids(world, table);
		}
		double radius = useBadminton ? 38.0 : ((table != null && table.isGiant) ? 72.0 : 20.0);
		Box box = Box.of(center, radius * 2.0, 24.0, radius * 2.0);
		if (useBadminton) {
			List<ShuttlecockEntity> shuttles = world.getEntitiesByClass(ShuttlecockEntity.class, box, s -> true);
			for (int i = 0; i < shuttles.size(); i++) {
				shuttles.get(i).discard();
			}
		} else {
			List<PingPongBallEntity> balls = world.getEntitiesByClass(PingPongBallEntity.class, box, b -> true);
			for (int i = 0; i < balls.size(); i++) {
				balls.get(i).discard();
			}
		}
		ScoreboardBlockEntity board = ScoreboardMatchRegistry.findBoardNear(world, center);
		if (board != null) {
			board.resetMatch();
			if (board.isNoRulesMode()) {
				board.handleGuiAction(null, 20);
			}
		}
		final int finalCount = removedMaids;
		source.sendFeedback(() -> Text.translatable("message.ballsports.arena.cleared", finalCount)
				.formatted(Formatting.AQUA), true);
		return 1;
	}

	private static int executeSkin(ServerCommandSource source, String teamRaw, String modelRaw) {
		ArenaMaidHandler handler = maidHandler;
		if (handler == null) {
			source.sendError(Text.translatable("message.ballsports.arena.maid_required"));
			return 0;
		}
		String team = teamRaw == null ? "" : teamRaw.trim().toLowerCase(Locale.ROOT);
		if (!"a".equals(team) && !"b".equals(team) && !"all".equals(team)) {
			source.sendError(Text.translatable("message.ballsports.arena.skin_invalid_team", teamRaw));
			return 0;
		}
		ServerWorld world = source.getWorld();
		Vec3d origin = source.getPosition();
		TableGeometry.TableSpec table = TableGeometry.findTableSpec(world, origin);
		BadmintonCourtGeometry.CourtSpec court = BadmintonCourtGeometry.findCourtSpec(world, origin);
		boolean useBadminton = preferBadmintonVenue(origin, table, court);
		Vec3d ref = useBadminton ? court.center : (table != null ? table.center : origin);
		ScoreboardBlockEntity board = ScoreboardMatchRegistry.findBoardNear(world, ref);
		int updated = useBadminton
				? handler.setBadmintonSkins(world, court, board, team, modelRaw)
				: handler.setArenaSkins(world, table, board, team, modelRaw);
		if (updated <= 0) {
			source.sendError(Text.translatable("message.ballsports.arena.skin_none"));
			return 0;
		}
		final String shownModel = modelRaw == null ? "" : modelRaw.trim();
		final int finalUpdated = updated;
		source.sendFeedback(() -> Text.translatable("message.ballsports.arena.skin_updated",
				finalUpdated, team.toUpperCase(Locale.ROOT), shownModel).formatted(Formatting.LIGHT_PURPLE), true);
		return 1;
	}

	private static int executeDiag(ServerCommandSource source) {
		ServerWorld world = source.getWorld();
		Vec3d origin = source.getPosition();
		TableGeometry.TableSpec table = TableGeometry.findTableSpec(world, origin);
		BadmintonCourtGeometry.CourtSpec court = BadmintonCourtGeometry.findCourtSpec(world, origin);
		boolean useBadminton = preferBadmintonVenue(origin, table, court);
		Vec3d ref = useBadminton ? court.center : (table != null ? table.center : origin);
		ScoreboardBlockEntity board = ScoreboardMatchRegistry.findBoardNear(world, ref);
		StringBuilder sb = new StringBuilder();
		if (useBadminton) {
			sb.append("[ArenaDiag] court=badminton(").append(court.anchor.toShortString()).append(")");
		} else {
			sb.append("[ArenaDiag] table=").append(table == null ? "none"
					: (table.isGiant ? "giant(" + table.anchor.toShortString() + ")" : "std(" + table.anchor.toShortString() + ")"));
		}
		sb.append(" board=").append(board == null ? "none"
				: ("sport=" + (board.isBadmintonMode() ? "BADMINTON" : "PINGPONG")
				+ ",mode=" + (board.isNoRulesMode() ? "NO_RULES" : (board.isDoublesMode() ? "DOUBLES" : "SINGLES"))
				+ ",phase=" + board.getPhase()
				+ ",stamina=" + board.isStaminaEnabled()
				+ ",A=" + board.getNoRulesTeamCopy(-1).size()
				+ ",B=" + board.getNoRulesTeamCopy(1).size()
				+ ",srv=" + board.getCurrentServerUuid()));
		ArenaMaidHandler handler = maidHandler;
		if (handler != null) {
			sb.append('\n').append(useBadminton
					? handler.diagnoseBadmintonMaids(world, court, board)
					: handler.diagnoseArenaMaids(world, table, board));
		} else {
			sb.append("\nmaidHandler=null");
		}
		final String report = sb.toString();
		source.sendFeedback(() -> Text.literal(report).formatted(Formatting.YELLOW), false);
		return 1;
	}

	private static MaidPingPongDifficulty parseDifficulty(String raw) {
		if (raw == null) {
			return MaidPingPongDifficulty.NORMAL;
		}
		String key = raw.trim().toLowerCase(Locale.ROOT);
		if ("easy".equals(key)) {
			return MaidPingPongDifficulty.EASY;
		}
		if ("hard".equals(key)) {
			return MaidPingPongDifficulty.HARD;
		}
		if ("lunatic".equals(key)) {
			return MaidPingPongDifficulty.LUNATIC;
		}
		if ("godlike".equals(key)) {
			return MaidPingPongDifficulty.GODLIKE;
		}
		return MaidPingPongDifficulty.NORMAL;
	}
}
