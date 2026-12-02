package com.whale.ballsports.core.client;

import com.whale.ballsports.core.match.MatchRuleOption;
import com.whale.ballsports.core.match.MatchRuleRegistry;
import com.whale.ballsports.core.match.MatchRuleSettings;
import com.whale.ballsports.core.match.ScoreboardBlockEntity;
import com.whale.ballsports.core.match.ScoreboardScreenHandler;
import com.whale.ballsports.core.net.ModNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * 乒乓球记分牌配置与比赛控制界面：
 * 支持单打（1v1）与双打（2v2）切换；双打严格显示与执行发球轮转、接发球人及回合击球次序。
 */
public class ScoreboardScreen extends HandledScreen<ScoreboardScreenHandler> {

	private ButtonWidget sportTypeBtn;
	private ButtonWidget modeBtn;
	private ButtonWidget formatBtn;
	private ButtonWidget autoRulesBtn;
	private ButtonWidget resetBtn;
	private ButtonWidget joinABtn;
	private ButtonWidget maidABtn;
	private ButtonWidget joinA2Btn;
	private ButtonWidget maidA2Btn;
	private ButtonWidget readyABtn;
	private ButtonWidget joinBBtn;
	private ButtonWidget maidBBtn;
	private ButtonWidget joinB2Btn;
	private ButtonWidget maidB2Btn;
	private ButtonWidget readyBBtn;
	private ButtonWidget batchABtn;
	private ButtonWidget batchBBtn;
	private ButtonWidget targetPointsBtn;
	private ButtonWidget clearNoRulesBtn;
	private ButtonWidget skipIntermissionBtn;

	private boolean showAutoRulesPage = false;
	private ButtonWidget ruleHandBtn;
	private ButtonWidget ruleTiltBtn;
	private ButtonWidget ruleSideBtn;
	private ButtonWidget rulePowerBtn;
	private ButtonWidget staminaRuleBtn;
	private ButtonWidget gameBreakMinusBtn;
	private ButtonWidget gameBreakLabelBtn;
	private ButtonWidget gameBreakPlusBtn;
	private ButtonWidget midGameMinusBtn;
	private ButtonWidget midGameLabelBtn;
	private ButtonWidget midGamePlusBtn;
	private ButtonWidget backToMainBtn;

	public ScoreboardScreen(ScoreboardScreenHandler handler, PlayerInventory inventory, Text title) {
		super(handler, inventory, title);
		this.backgroundWidth = 292;
		this.backgroundHeight = 204;
	}

	@Override
	protected void init() {
		super.init();
		int left = this.x;
		int top = this.y;

		this.sportTypeBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(22))
				.dimensions(left + 12, top + 24, 48, 18).build());
		this.modeBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(12))
				.dimensions(left + 62, top + 24, 52, 18).build());
		this.formatBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(6))
				.dimensions(left + 116, top + 24, 54, 18).build());
		this.autoRulesBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.auto_rules"), b -> {
			this.showAutoRulesPage = true;
			refreshButtons();
		}).dimensions(left + 172, top + 24, 56, 18).build());
		this.resetBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.reset"), b -> sendAction(7))
				.dimensions(left + 230, top + 24, 50, 18).build());

		// 红方 1/2 号位按钮
		this.joinABtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(2))
				.dimensions(left + 14, top + 114, 60, 18).build());
		this.maidABtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.bind_maid_short"), b -> sendAction(4))
				.dimensions(left + 78, top + 114, 58, 18).build());
		this.joinA2Btn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(13))
				.dimensions(left + 14, top + 135, 60, 18).build());
		this.maidA2Btn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.bind_maid_short"), b -> sendAction(15))
				.dimensions(left + 78, top + 135, 58, 18).build());
		this.readyABtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(0))
				.dimensions(left + 14, top + 174, 122, 20).build());

		// 蓝方 1/2 号位按钮
		this.joinBBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(3))
				.dimensions(left + 156, top + 114, 60, 18).build());
		this.maidBBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.bind_maid_short"), b -> sendAction(5))
				.dimensions(left + 220, top + 114, 58, 18).build());
		this.joinB2Btn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(14))
				.dimensions(left + 156, top + 135, 60, 18).build());
		this.maidB2Btn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.bind_maid_short"), b -> sendAction(16))
				.dimensions(left + 220, top + 135, 58, 18).build());
		this.readyBBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(1))
				.dimensions(left + 156, top + 174, 122, 20).build());

		this.batchABtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.batch_bind"), b -> sendAction(18))
				.dimensions(left + 14, top + 135, 122, 18).build());
		this.batchBBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.batch_bind"), b -> sendAction(19))
				.dimensions(left + 156, top + 135, 122, 18).build());
		this.targetPointsBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(17))
				.dimensions(left + 56, top + 154, 86, 16).build());
		this.clearNoRulesBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.clear_teams"), b -> sendAction(20))
				.dimensions(left + 150, top + 154, 86, 16).build());
		this.skipIntermissionBtn = this.addDrawableChild(ButtonWidget.builder(
						Text.translatable("gui.ballsports.scoreboard.skip_intermission").formatted(Formatting.GOLD), b -> sendAction(23))
				.dimensions(left + 80, top + 148, 132, 18).build());

		this.ruleHandBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(8))
				.dimensions(left + 28, top + 36, 236, 17).build());
		this.ruleTiltBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(9))
				.dimensions(left + 28, top + 55, 236, 17).build());
		this.ruleSideBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(10))
				.dimensions(left + 28, top + 74, 236, 17).build());
		this.rulePowerBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(11))
				.dimensions(left + 28, top + 93, 236, 17).build());
		this.staminaRuleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(21))
				.dimensions(left + 28, top + 112, 236, 17).build());

		this.gameBreakMinusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("-5s"),
						b -> stepBoardRule(MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS, -1))
				.dimensions(left + 28, top + 131, 34, 17).build());
		this.gameBreakLabelBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {})
				.dimensions(left + 64, top + 131, 164, 17).build());
		this.gameBreakPlusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("+5s"),
						b -> stepBoardRule(MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS, 1))
				.dimensions(left + 230, top + 131, 34, 17).build());

		this.midGameMinusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("-5s"),
						b -> stepBoardRule(MatchRuleRegistry.MID_GAME_SWITCH_SECONDS, -1))
				.dimensions(left + 28, top + 150, 34, 17).build());
		this.midGameLabelBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {})
				.dimensions(left + 64, top + 150, 164, 17).build());
		this.midGamePlusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("+5s"),
						b -> stepBoardRule(MatchRuleRegistry.MID_GAME_SWITCH_SECONDS, 1))
				.dimensions(left + 230, top + 150, 34, 17).build());

		this.backToMainBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.back"), b -> {
			this.showAutoRulesPage = false;
			refreshButtons();
		}).dimensions(left + 86, top + 174, 120, 18).build());

		refreshButtons();
	}

	private void sendAction(int action) {
		ModNetworking.sendScoreboardAction(this.handler.getBoardPos(), action);
	}

	private void stepBoardRule(MatchRuleOption option, int direction) {
		ModNetworking.sendScoreboardRule(this.handler.getBoardPos(), option.id, true, direction);
	}

	@Override
	protected void handledScreenTick() {
		super.handledScreenTick();
		refreshButtons();
	}

	private void refreshButtons() {
		ScoreboardBlockEntity board = this.client != null ? this.handler.getBoard(this.client.player) : null;
		if (board == null) {
			return;
		}
		boolean doubles = board.isDoublesMode();
		boolean noRules = board.isNoRulesMode();
		boolean badminton = board.isBadmintonMode();
		boolean mainVisible = !this.showAutoRulesPage;
		boolean waiting = !board.isMatchActiveOrIntermission();
		boolean intermission = board.isIntermission();
		this.sportTypeBtn.visible = mainVisible;
		this.modeBtn.visible = mainVisible;
		this.formatBtn.visible = mainVisible;
		this.autoRulesBtn.visible = mainVisible;
		this.resetBtn.visible = mainVisible;
		this.joinABtn.visible = mainVisible;
		this.maidABtn.visible = mainVisible;
		this.joinA2Btn.visible = mainVisible && doubles;
		this.maidA2Btn.visible = mainVisible && doubles;
		this.readyABtn.visible = mainVisible;
		this.joinBBtn.visible = mainVisible;
		this.maidBBtn.visible = mainVisible;
		this.joinB2Btn.visible = mainVisible && doubles;
		this.maidB2Btn.visible = mainVisible && doubles;
		this.readyBBtn.visible = mainVisible;
		this.batchABtn.visible = mainVisible && noRules;
		this.batchBBtn.visible = mainVisible && noRules;
		this.targetPointsBtn.visible = mainVisible && noRules && waiting;
		this.clearNoRulesBtn.visible = mainVisible && noRules && waiting;
		this.skipIntermissionBtn.visible = mainVisible && intermission;
		this.skipIntermissionBtn.active = intermission;

		this.ruleHandBtn.visible = this.showAutoRulesPage && !badminton;
		this.ruleTiltBtn.visible = this.showAutoRulesPage && !badminton;
		this.ruleSideBtn.visible = this.showAutoRulesPage && !badminton;
		this.rulePowerBtn.visible = this.showAutoRulesPage;
		this.staminaRuleBtn.visible = this.showAutoRulesPage;
		this.gameBreakMinusBtn.visible = this.showAutoRulesPage;
		this.gameBreakLabelBtn.visible = this.showAutoRulesPage;
		this.gameBreakPlusBtn.visible = this.showAutoRulesPage;
		this.midGameMinusBtn.visible = this.showAutoRulesPage;
		this.midGameLabelBtn.visible = this.showAutoRulesPage;
		this.midGamePlusBtn.visible = this.showAutoRulesPage;
		this.backToMainBtn.visible = this.showAutoRulesPage;

		this.sportTypeBtn.active = waiting;
		this.sportTypeBtn.setMessage(Text.translatable(badminton
				? "gui.ballsports.scoreboard.sport_badminton"
				: "gui.ballsports.scoreboard.sport_pingpong")
				.formatted(badminton ? Formatting.GREEN : Formatting.AQUA));
		this.modeBtn.active = waiting;
		String modeKey = noRules ? "gui.ballsports.scoreboard.mode_no_rules"
				: (doubles ? "gui.ballsports.scoreboard.mode_doubles" : "gui.ballsports.scoreboard.mode_singles");
		Formatting modeColor = noRules ? Formatting.GOLD : (doubles ? Formatting.AQUA : Formatting.WHITE);
		this.modeBtn.setMessage(Text.translatable(modeKey).formatted(modeColor));
		this.formatBtn.active = waiting;
		this.formatBtn.setMessage(Text.translatable("gui.ballsports.scoreboard.format", board.getBestOf()));

		this.joinABtn.active = waiting;
		this.maidABtn.active = waiting;
		this.joinA2Btn.active = waiting;
		this.maidA2Btn.active = waiting;
		this.joinBBtn.active = waiting;
		this.maidBBtn.active = waiting;
		this.joinB2Btn.active = waiting;
		this.maidB2Btn.active = waiting;
		this.readyABtn.active = waiting;
		this.readyBBtn.active = waiting;
		this.batchABtn.active = waiting;
		this.batchBBtn.active = waiting;
		this.targetPointsBtn.active = waiting;
		this.clearNoRulesBtn.active = waiting;
		this.targetPointsBtn.setMessage(Text.translatable("gui.ballsports.scoreboard.target_points", board.getTargetPoints()));

		this.ruleHandBtn.active = waiting;
		this.ruleTiltBtn.active = waiting;
		this.ruleSideBtn.active = waiting;
		this.rulePowerBtn.active = waiting;
		this.staminaRuleBtn.active = waiting;

		this.ruleHandBtn.setMessage(ruleLabel("gui.ballsports.scoreboard.auto_hand", board.isAllowAutoHand()));
		this.ruleTiltBtn.setMessage(ruleLabel("gui.ballsports.scoreboard.auto_tilt", board.isAllowAutoTilt()));
		this.ruleSideBtn.setMessage(ruleLabel("gui.ballsports.scoreboard.auto_side", board.isAllowAutoSide()));
		this.rulePowerBtn.setMessage(ruleLabel("gui.ballsports.scoreboard.auto_power", board.isAllowAutoPower()));
		this.staminaRuleBtn.setMessage(ruleLabel("gui.ballsports.scoreboard.stamina_rule", board.isStaminaEnabled()));

		MatchRuleSettings rules = board.getRuleSettings();
		int gbSec = board.getGameBreakSwitchSeconds();
		int mgSec = board.getMidGameSwitchSeconds();
		this.gameBreakMinusBtn.active = gbSec > MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS;
		this.gameBreakPlusBtn.active = gbSec < MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS;
		this.gameBreakLabelBtn.active = false;
		this.gameBreakLabelBtn.setMessage(MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS.formatRowLabel(rules));

		this.midGameMinusBtn.active = mgSec > MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS;
		this.midGamePlusBtn.active = mgSec < MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS;
		this.midGameLabelBtn.active = false;
		this.midGameLabelBtn.setMessage(MatchRuleRegistry.MID_GAME_SWITCH_SECONDS.formatRowLabel(rules));

		java.util.UUID myId = (this.client != null && this.client.player != null) ? this.client.player.getUuid() : null;
		boolean selfInA1 = myId != null && myId.equals(board.getParticipantA());
		boolean selfInA2 = myId != null && myId.equals(board.getParticipantA2());
		boolean selfInB1 = myId != null && myId.equals(board.getParticipantB());
		boolean selfInB2 = myId != null && myId.equals(board.getParticipantB2());

		this.joinABtn.setMessage(Text.translatable(selfInA1 ? "gui.ballsports.scoreboard.leave" : (doubles ? "gui.ballsports.scoreboard.join_r1" : "gui.ballsports.scoreboard.join_red")));
		this.joinA2Btn.setMessage(Text.translatable(selfInA2 ? "gui.ballsports.scoreboard.leave" : "gui.ballsports.scoreboard.join_r2"));
		this.joinBBtn.setMessage(Text.translatable(selfInB1 ? "gui.ballsports.scoreboard.leave" : (doubles ? "gui.ballsports.scoreboard.join_b1" : "gui.ballsports.scoreboard.join_blue")));
		this.joinB2Btn.setMessage(Text.translatable(selfInB2 ? "gui.ballsports.scoreboard.leave" : "gui.ballsports.scoreboard.join_b2"));

		this.readyABtn.setMessage(Text.translatable(board.isReadyA() ? "gui.ballsports.scoreboard.ready_done" : "gui.ballsports.scoreboard.ready")
				.formatted(board.isReadyA() ? Formatting.GREEN : Formatting.WHITE));
		this.readyBBtn.setMessage(Text.translatable(board.isReadyB() ? "gui.ballsports.scoreboard.ready_done" : "gui.ballsports.scoreboard.ready")
				.formatted(board.isReadyB() ? Formatting.GREEN : Formatting.WHITE));
	}

	private static Text ruleLabel(String key, boolean allowed) {
		Text state = Text.translatable(allowed ? "hud.ballsports.short.on" : "hud.ballsports.short.off")
				.formatted(allowed ? Formatting.GREEN : Formatting.RED);
		return Text.translatable(key, state);
	}

	@Override
	protected void drawBackground(DrawContext context, float delta, int mouseX, int mouseY) {
		int left = this.x;
		int top = this.y;
		context.fill(left, top, left + this.backgroundWidth, top + this.backgroundHeight, 0xEE181B22);
		context.drawBorder(left, top, this.backgroundWidth, this.backgroundHeight, 0xFF4F5666);

		if (this.showAutoRulesPage) {
			return;
		}

		// 红方 & 蓝方卡片区
		context.fill(left + 12, top + 46, left + 138, top + 110, 0xCC3B1820);
		context.drawBorder(left + 12, top + 46, 126, 64, 0xFFD94A4A);

		context.fill(left + 154, top + 46, left + 280, top + 110, 0xCC162640);
		context.drawBorder(left + 154, top + 46, 126, 64, 0xFF4A90E2);
	}

	@Override
	protected void drawForeground(DrawContext context, int mouseX, int mouseY) {
		if (this.showAutoRulesPage) {
			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable("gui.ballsports.scoreboard.auto_rules.title"), this.backgroundWidth / 2, 12, 0xFFFFFF);
			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable("gui.ballsports.scoreboard.auto_rules.hint").formatted(Formatting.GRAY),
					this.backgroundWidth / 2, 28, 0xFFFFFF);
			return;
		}
		ScoreboardBlockEntity board = this.client != null ? this.handler.getBoard(this.client.player) : null;
		Text dynamicTitle = Text.translatable(board != null
				? (board.isBadmintonMode() ? "block.ballsports.scoreboard.badminton" : "block.ballsports.scoreboard.pingpong")
				: "block.ballsports.scoreboard");
		context.drawCenteredTextWithShadow(this.textRenderer, dynamicTitle, this.backgroundWidth / 2, 8, 0xFFFFFF);
		if (board == null) {
			return;
		}

		String emptyStr = Text.translatable("gui.ballsports.scoreboard.empty").getString();
		boolean doubles = board.isDoublesMode();
		boolean noRules = board.isNoRulesMode();
		if (noRules) {
			String labelA = board.getTeamLabelA().isEmpty() ? emptyStr : board.getTeamLabelA();
			String labelB = board.getTeamLabelB().isEmpty() ? emptyStr : board.getTeamLabelB();
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(labelA), 75, 51, 0xFFFF9999);
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(labelB), 217, 51, 0xFF99CCFF);
		} else if (doubles) {
			String r1 = board.getNameA().isEmpty() ? emptyStr : board.getNameA();
			String r2 = board.getNameA2().isEmpty() ? emptyStr : board.getNameA2();
			String b1 = board.getNameB().isEmpty() ? emptyStr : board.getNameB();
			String b2 = board.getNameB2().isEmpty() ? emptyStr : board.getNameB2();
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("1:" + r1 + "  2:" + r2), 75, 51, 0xFFFF9999);
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("1:" + b1 + "  2:" + b2), 217, 51, 0xFF99CCFF);
		} else {
			String nameA = board.getNameA().isEmpty() ? emptyStr : board.getNameA();
			String nameB = board.getNameB().isEmpty() ? emptyStr : board.getNameB();
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(nameA), 75, 51, 0xFFFF9999);
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(nameB), 217, 51, 0xFF99CCFF);
		}

		// 大字号比分展示
		context.drawCenteredTextWithShadow(this.textRenderer,
				Text.literal(String.valueOf(board.getScoreA())).formatted(Formatting.BOLD), 75, 70, 0xFFFFFF);
		context.drawCenteredTextWithShadow(this.textRenderer,
				Text.literal(String.valueOf(board.getScoreB())).formatted(Formatting.BOLD), 217, 70, 0xFFFFFF);
		context.drawCenteredTextWithShadow(this.textRenderer,
				Text.literal(board.getGamesA() + " - " + board.getGamesB()).formatted(Formatting.GOLD),
				this.backgroundWidth / 2, 70, 0xFFFFFF);

		// 准备/发球/双打轮次/实时多拍状态指示
		if (board.getPhase() == ScoreboardBlockEntity.PHASE_INTERMISSION) {
			Text waitBanner = Text.translatable(
					board.getIntermissionReason().hudBannerKey,
					board.getIntermissionSecondsRemaining()).formatted(Formatting.AQUA, Formatting.BOLD);
			context.drawCenteredTextWithShadow(this.textRenderer, waitBanner, this.backgroundWidth / 2, 134, 0xFFFFFF);
		} else if (board.getPhase() == ScoreboardBlockEntity.PHASE_PLAYING) {
			int srvIdx = board.getCurrentServerIndex();
			Text serveTag = Text.translatable("gui.ballsports.scoreboard.serve_tag",
					board.getRemainingServes(), board.getCurrentServerName());
			context.drawCenteredTextWithShadow(this.textRenderer, serveTag, srvIdx == 0 ? 75 : 217, 94, 0xFF55FF55);
			if (board.getRallyHits() > 0 || board.getMaxShotSpeedBps() > 0.0F) {
				Text stats = Text.translatable("gui.ballsports.scoreboard.stats_line",
						board.getRallyHits(), String.format("%.1f", board.getLastShotSpeedBps()),
						board.getMaxRallyHits()).formatted(Formatting.GRAY);
				context.drawCenteredTextWithShadow(this.textRenderer, stats, this.backgroundWidth / 2, 154, 0xFFFFFF);
			}
			if (doubles) {
				Text turnInfo = Text.translatable("gui.ballsports.scoreboard.doubles_turn",
						board.getCurrentServerName(), board.getDoublesReceiverName(), board.getDoublesExpectedHitterName())
						.formatted(Formatting.AQUA);
				context.drawCenteredTextWithShadow(this.textRenderer, turnInfo,
						this.backgroundWidth / 2, 163, 0xFFFFFF);
			}
			if (board.isDeuce()) {
				context.drawCenteredTextWithShadow(this.textRenderer,
						Text.translatable("gui.ballsports.scoreboard.deuce").formatted(Formatting.YELLOW),
						this.backgroundWidth / 2, 94, 0xFFFFFF);
			}
		} else if (board.getPhase() == ScoreboardBlockEntity.PHASE_MATCH_OVER) {
			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable("gui.ballsports.scoreboard.winner", board.getWinnerName()).formatted(Formatting.GOLD),
					this.backgroundWidth / 2, 154, 0xFFFFFF);
			Text matchSummary = Text.translatable("gui.ballsports.scoreboard.stats_over",
					board.getMaxRallyHits(), String.format("%.1f", board.getMaxShotSpeedBps()),
					board.getSmashScoresA() + board.getSmashScoresB()).formatted(Formatting.AQUA);
			context.drawCenteredTextWithShadow(this.textRenderer, matchSummary, this.backgroundWidth / 2, 164, 0xFFFFFF);
		} else {
			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable(board.isReadyA() ? "gui.ballsports.scoreboard.ready_done" : "gui.ballsports.scoreboard.not_ready"),
					75, 94, board.isReadyA() ? 0xFF55FF55 : 0xFFAAAAAA);
			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable(board.isReadyB() ? "gui.ballsports.scoreboard.ready_done" : "gui.ballsports.scoreboard.not_ready"),
					217, 94, board.isReadyB() ? 0xFF55FF55 : 0xFFAAAAAA);
		}
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		this.renderBackground(context);
		super.render(context, mouseX, mouseY, delta);
	}
}
