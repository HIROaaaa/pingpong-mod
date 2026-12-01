package com.whale.pingpong.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.whale.pingpong.compat.maid.MaidPingPongDifficulty;
import com.whale.pingpong.entity.PingPongBallEntity;
import com.whale.pingpong.match.ScoreboardBlockEntity;
import com.whale.pingpong.match.ScoreboardMatchRegistry;
import com.whale.pingpong.platform.PingPongServices;
import com.whale.pingpong.util.TableGeometry;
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
 * 拍片导演与赛事场地指令（/pingpong arena bind|spawn50v50|clear）。
 *
 * <p>女仆生成回调由可选 {@code compat-maid} 注册，未安装车万女仆时安全降级提示，绝不触发类加载错误。</p>
 */
public final class PingPongArenaCommands {

	/** 可选女仆生成/清理桥接回调。 */
	public interface ArenaMaidHandler {
		int spawn50v50(ServerWorld world, ServerPlayerEntity actor, TableGeometry.TableSpec table,
						ScoreboardBlockEntity board, MaidPingPongDifficulty difficulty);

		int clearArenaMaids(ServerWorld world, TableGeometry.TableSpec table);
	}

	private static volatile ArenaMaidHandler maidHandler;

	private PingPongArenaCommands() {
	}

	public static void registerArenaMaidHandler(ArenaMaidHandler handler) {
		maidHandler = handler;
	}

	public static void register() {
		PingPongServices.PLATFORM.registerServerCommand(PingPongArenaCommands::registerToDispatcher);
	}

	private static void registerToDispatcher(CommandDispatcher<ServerCommandSource> dispatcher) {
		dispatcher.register(CommandManager.literal("pingpong")
				.requires(src -> src.hasPermissionLevel(2))
				.then(CommandManager.literal("arena")
						.then(CommandManager.literal("bind")
								.executes(ctx -> executeBind(ctx.getSource())))
						.then(CommandManager.literal("spawn50v50")
								.executes(ctx -> executeSpawn50v50(ctx.getSource(), "normal"))
								.then(CommandManager.argument("difficulty", StringArgumentType.word())
										.suggests((ctx, builder) -> {
											for (String name : new String[]{"easy", "normal", "hard", "lunatic", "godlike"}) {
												builder.suggest(name);
											}
											return builder.buildFuture();
										})
										.executes(ctx -> executeSpawn50v50(
												ctx.getSource(), StringArgumentType.getString(ctx, "difficulty")))))
						.then(CommandManager.literal("clear")
								.executes(ctx -> executeClear(ctx.getSource())))));
	}

	private static int executeBind(ServerCommandSource source) {
		ServerWorld world = source.getWorld();
		Vec3d origin = source.getPosition();
		TableGeometry.TableSpec table = TableGeometry.findTableSpec(world, origin);
		Vec3d ref = table != null ? table.center : origin;
		ScoreboardBlockEntity board = ScoreboardMatchRegistry.findBoardNear(world, ref);
		if (board == null) {
			source.sendError(Text.translatable("message.pingpong.arena.no_scoreboard"));
			return 0;
		}
		ServerPlayerEntity actor = source.getEntity() instanceof ServerPlayerEntity
				? (ServerPlayerEntity) source.getEntity() : null;
		board.switchToNoRulesMode(board.getTargetPoints());
		int countA = board.batchBindHalfCourt(world, actor, true);
		int countB = board.batchBindHalfCourt(world, actor, false);
		source.sendFeedback(() -> Text.translatable("message.pingpong.arena.bound", countA, countB)
				.formatted(Formatting.GREEN), true);
		return 1;
	}

	private static int executeSpawn50v50(ServerCommandSource source, String diffArg) {
		ArenaMaidHandler handler = maidHandler;
		if (handler == null) {
			source.sendError(Text.translatable("message.pingpong.arena.maid_required"));
			return 0;
		}
		ServerPlayerEntity actor = source.getEntity() instanceof ServerPlayerEntity
				? (ServerPlayerEntity) source.getEntity() : null;
		if (actor == null) {
			source.sendError(Text.translatable("message.pingpong.arena.player_only"));
			return 0;
		}
		ServerWorld world = source.getWorld();
		TableGeometry.TableSpec table = TableGeometry.findTableSpec(world, source.getPosition());
		if (table == null) {
			source.sendError(Text.translatable("message.pingpong.arena.no_table"));
			return 0;
		}
		ScoreboardBlockEntity board = ScoreboardMatchRegistry.findBoardNear(world, table.center);
		MaidPingPongDifficulty diff = parseDifficulty(diffArg);
		int spawned = handler.spawn50v50(world, actor, table, board, diff);
		final MaidPingPongDifficulty usedDiff = diff;
		source.sendFeedback(() -> Text.translatable("message.pingpong.arena.spawned",
				spawned, usedDiff.label()).formatted(Formatting.GOLD), true);
		return spawned > 0 ? 1 : 0;
	}

	private static int executeClear(ServerCommandSource source) {
		ServerWorld world = source.getWorld();
		TableGeometry.TableSpec table = TableGeometry.findTableSpec(world, source.getPosition());
		Vec3d center = table != null ? table.center : source.getPosition();
		int removedMaids = 0;
		ArenaMaidHandler handler = maidHandler;
		if (handler != null) {
			removedMaids = handler.clearArenaMaids(world, table);
		}
		double radius = (table != null && table.isGiant) ? 46.0 : 20.0;
		Box box = Box.of(center, radius * 2.0, 24.0, radius * 2.0);
		List<PingPongBallEntity> balls = world.getEntitiesByClass(PingPongBallEntity.class, box, b -> true);
		for (int i = 0; i < balls.size(); i++) {
			balls.get(i).discard();
		}
		ScoreboardBlockEntity board = ScoreboardMatchRegistry.findBoardNear(world, center);
		if (board != null) {
			board.resetMatch();
			if (board.isNoRulesMode()) {
				board.handleGuiAction(null, 20);
			}
		}
		final int finalCount = removedMaids;
		source.sendFeedback(() -> Text.translatable("message.pingpong.arena.cleared", finalCount)
				.formatted(Formatting.AQUA), true);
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
