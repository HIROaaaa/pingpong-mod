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

import java.util.List;

/**
 * 记分牌配置与比赛控制界面：
 * 主页负责选队、准备与即时赛况；规则分页以「赛制规则 / 间歇计时 / 体力与操控」三标签卡片分组排版。
 */
public class ScoreboardScreen extends HandledScreen<ScoreboardScreenHandler> {

	private static final int TAB_MATCH = 0;
	private static final int TAB_TIMERS = 1;
	private static final int TAB_STAMINA = 2;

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
	private int rulesTab = TAB_MATCH;

	private ButtonWidget tabMatchBtn;
	private ButtonWidget tabTimersBtn;
	private ButtonWidget tabStaminaBtn;

	// Tab 0: 赛制规则开关
	private ButtonWidget ruleHandToggleBtn;
	private ButtonWidget ruleTiltToggleBtn;
	private ButtonWidget ruleSideToggleBtn;
	private ButtonWidget rulePowerToggleBtn;

	// Tab 1: 间歇计时步进器
	private ButtonWidget startPrepMinusBtn;
	private ButtonWidget startPrepPlusBtn;
	private ButtonWidget gameBreakMinusBtn;
	private ButtonWidget gameBreakPlusBtn;
	private ButtonWidget midGameMinusBtn;
	private ButtonWidget midGamePlusBtn;
	private ButtonWidget rulesSkipIntermissionBtn;

	// Tab 2: 体力与消耗倍率
	private ButtonWidget staminaToggleBtn;
	private ButtonWidget staminaRateMinusBtn;
	private ButtonWidget staminaRatePlusBtn;
	private ButtonWidget refillBetweenToggleBtn;

	private ButtonWidget backToMainBtn;

	public ScoreboardScreen(ScoreboardScreenHandler handler, PlayerInventory inventory, Text title) {
		super(handler, inventory, title);
		this.backgroundWidth = 304;
		this.backgroundHeight = 212;
	}

	@Override
	protected void init() {
		super.init();
		int left = this.x;
		int top = this.y;

		// 主页顶部工具栏
		this.sportTypeBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(22))
				.dimensions(left + 12, top + 24, 52, 18).build());
		this.modeBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(12))
				.dimensions(left + 66, top + 24, 54, 18).build());
		this.formatBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(6))
				.dimensions(left + 122, top + 24, 56, 18).build());
		this.autoRulesBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.auto_rules"), b -> {
			this.showAutoRulesPage = true;
			refreshButtons();
		}).dimensions(left + 180, top + 24, 58, 18).build());
		this.resetBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.reset"), b -> sendAction(7))
				.dimensions(left + 240, top + 24, 52, 18).build());

		// 主页红方 1/2 号位
		this.joinABtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(2))
				.dimensions(left + 14, top + 116, 62, 18).build());
		this.maidABtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.bind_maid_short"), b -> sendAction(4))
				.dimensions(left + 80, top + 116, 62, 18).build());
		this.joinA2Btn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(13))
				.dimensions(left + 14, top + 137, 62, 18).build());
		this.maidA2Btn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.bind_maid_short"), b -> sendAction(15))
				.dimensions(left + 80, top + 137, 62, 18).build());
		this.readyABtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(0))
				.dimensions(left + 14, top + 180, 128, 20).build());

		// 主页蓝方 1/2 号位
		this.joinBBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(3))
				.dimensions(left + 162, top + 116, 62, 18).build());
		this.maidBBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.bind_maid_short"), b -> sendAction(5))
				.dimensions(left + 228, top + 116, 62, 18).build());
		this.joinB2Btn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(14))
				.dimensions(left + 162, top + 137, 62, 18).build());
		this.maidB2Btn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.bind_maid_short"), b -> sendAction(16))
				.dimensions(left + 228, top + 137, 62, 18).build());
		this.readyBBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(1))
				.dimensions(left + 162, top + 180, 128, 20).build());

		this.batchABtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.batch_bind"), b -> sendAction(18))
				.dimensions(left + 14, top + 137, 128, 18).build());
		this.batchBBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.batch_bind"), b -> sendAction(19))
				.dimensions(left + 162, top + 137, 128, 18).build());
		this.targetPointsBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(17))
				.dimensions(left + 58, top + 158, 88, 16).build());
		this.clearNoRulesBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.clear_teams"), b -> sendAction(20))
				.dimensions(left + 158, top + 158, 88, 16).build());
		this.skipIntermissionBtn = this.addDrawableChild(ButtonWidget.builder(
						Text.translatable("gui.ballsports.scoreboard.skip_intermission").formatted(Formatting.GOLD), b -> sendAction(23))
				.dimensions(left + 86, top + 154, 132, 18).build());

		// 规则分页顶部 3 标签
		this.tabMatchBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.rules.tab.match"), b -> {
			this.rulesTab = TAB_MATCH;
			refreshButtons();
		}).dimensions(left + 12, top + 24, 90, 18).build());
		this.tabTimersBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.rules.tab.timers"), b -> {
			this.rulesTab = TAB_TIMERS;
			refreshButtons();
		}).dimensions(left + 107, top + 24, 90, 18).build());
		this.tabStaminaBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.rules.tab.stamina"), b -> {
			this.rulesTab = TAB_STAMINA;
			refreshButtons();
		}).dimensions(left + 202, top + 24, 90, 18).build());

		// Tab 0 右侧开关按钮（固定右侧控制区 left+178 .. left+284）
		int ctrlX = left + 186;
		int ctrlW = 98;
		this.ruleHandToggleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(8))
				.dimensions(ctrlX, top + 54, ctrlW, 20).build());
		this.ruleTiltToggleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(9))
				.dimensions(ctrlX, top + 82, ctrlW, 20).build());
		this.ruleSideToggleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(10))
				.dimensions(ctrlX, top + 110, ctrlW, 20).build());
		this.rulePowerToggleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(11))
				.dimensions(ctrlX, top + 138, ctrlW, 20).build());

		// Tab 1 计时步进器（[-] [值展示区] [+] 对齐右侧）
		int stepLeftX = left + 166;
		int stepRightX = left + 258;
		this.startPrepMinusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("-5s"),
						b -> stepBoardRule(MatchRuleRegistry.MATCH_START_PREP_SECONDS, -1))
				.dimensions(stepLeftX, top + 56, 28, 20).build());
		this.startPrepPlusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("+5s"),
						b -> stepBoardRule(MatchRuleRegistry.MATCH_START_PREP_SECONDS, 1))
				.dimensions(stepRightX, top + 56, 28, 20).build());

		this.gameBreakMinusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("-5s"),
						b -> stepBoardRule(MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS, -1))
				.dimensions(stepLeftX, top + 84, 28, 20).build());
		this.gameBreakPlusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("+5s"),
						b -> stepBoardRule(MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS, 1))
				.dimensions(stepRightX, top + 84, 28, 20).build());

		this.midGameMinusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("-5s"),
						b -> stepBoardRule(MatchRuleRegistry.MID_GAME_SWITCH_SECONDS, -1))
				.dimensions(stepLeftX, top + 112, 28, 20).build());
		this.midGamePlusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("+5s"),
						b -> stepBoardRule(MatchRuleRegistry.MID_GAME_SWITCH_SECONDS, 1))
				.dimensions(stepRightX, top + 112, 28, 20).build());

		this.rulesSkipIntermissionBtn = this.addDrawableChild(ButtonWidget.builder(
						Text.translatable("gui.ballsports.scoreboard.skip_intermission").formatted(Formatting.GOLD), b -> sendAction(23))
				.dimensions(left + 84, top + 144, 136, 20).build());

		// Tab 2 体力设置
		this.staminaToggleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> sendAction(21))
				.dimensions(ctrlX, top + 56, ctrlW, 20).build());
		this.staminaRateMinusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("-25%"),
						b -> stepBoardRule(MatchRuleRegistry.STAMINA_DRAIN_PERCENT, -1))
				.dimensions(stepLeftX, top + 84, 30, 20).build());
		this.staminaRatePlusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("+25%"),
						b -> stepBoardRule(MatchRuleRegistry.STAMINA_DRAIN_PERCENT, 1))
				.dimensions(stepRightX - 2, top + 84, 30, 20).build());
		this.refillBetweenToggleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(),
						b -> toggleBoardRule(MatchRuleRegistry.REFILL_STAMINA_BETWEEN_GAMES))
				.dimensions(ctrlX, top + 112, ctrlW, 20).build());

		// 底部固定返回按钮
		this.backToMainBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.scoreboard.back"), b -> {
			this.showAutoRulesPage = false;
			refreshButtons();
		}).dimensions(left + 206, top + 184, 86, 18).build());

		refreshButtons();
	}

	private void sendAction(int action) {
		ModNetworking.sendScoreboardAction(this.handler.getBoardPos(), action);
	}

	private void stepBoardRule(MatchRuleOption option, int direction) {
		ScoreboardBlockEntity board = this.client != null ? this.handler.getBoard(this.client.player) : null;
		if (board == null) {
			return;
		}
		int cur = option.getInt(board.getRuleSettings());
		int nextVal = option.stepValue(cur, direction);
		option.setInt(board.getRuleSettings(), nextVal);
		refreshButtons();
		ModNetworking.sendScoreboardRule(this.handler.getBoardPos(), option.id, false, nextVal);
	}

	private void toggleBoardRule(MatchRuleOption option) {
		ScoreboardBlockEntity board = this.client != null ? this.handler.getBoard(this.client.player) : null;
		if (board == null || board.isMatchActiveOrIntermission()) {
			return;
		}
		int cur = option.getInt(board.getRuleSettings());
		int nextVal = cur == 0 ? 1 : 0;
		option.setInt(board.getRuleSettings(), nextVal);
		refreshButtons();
		ModNetworking.sendScoreboardRule(this.handler.getBoardPos(), option.id, false, nextVal);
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

		boolean rulesOpen = this.showAutoRulesPage;
		this.tabMatchBtn.visible = rulesOpen;
		this.tabTimersBtn.visible = rulesOpen;
		this.tabStaminaBtn.visible = rulesOpen;
		this.backToMainBtn.visible = rulesOpen;

		this.tabMatchBtn.active = rulesOpen && this.rulesTab != TAB_MATCH;
		this.tabTimersBtn.active = rulesOpen && this.rulesTab != TAB_TIMERS;
		this.tabStaminaBtn.active = rulesOpen && this.rulesTab != TAB_STAMINA;

		boolean showMatchTab = rulesOpen && this.rulesTab == TAB_MATCH;
		boolean showTimersTab = rulesOpen && this.rulesTab == TAB_TIMERS;
		boolean showStaminaTab = rulesOpen && this.rulesTab == TAB_STAMINA;

		this.ruleHandToggleBtn.visible = showMatchTab && !badminton;
		this.ruleTiltToggleBtn.visible = showMatchTab && !badminton;
		this.ruleSideToggleBtn.visible = showMatchTab && !badminton;
		this.rulePowerToggleBtn.visible = showMatchTab;
		this.rulePowerToggleBtn.setY(this.y + (badminton ? 54 : 138));

		this.startPrepMinusBtn.visible = showTimersTab;
		this.startPrepPlusBtn.visible = showTimersTab;
		this.gameBreakMinusBtn.visible = showTimersTab;
		this.gameBreakPlusBtn.visible = showTimersTab;
		this.midGameMinusBtn.visible = showTimersTab;
		this.midGamePlusBtn.visible = showTimersTab;
		this.rulesSkipIntermissionBtn.visible = showTimersTab && intermission;
		this.rulesSkipIntermissionBtn.active = intermission;

		this.staminaToggleBtn.visible = showStaminaTab;
		this.staminaRateMinusBtn.visible = showStaminaTab;
		this.staminaRatePlusBtn.visible = showStaminaTab;
		this.refillBetweenToggleBtn.visible = showStaminaTab;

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

		this.ruleHandToggleBtn.active = waiting;
		this.ruleTiltToggleBtn.active = waiting;
		this.ruleSideToggleBtn.active = waiting;
		this.rulePowerToggleBtn.active = waiting;
		this.staminaToggleBtn.active = waiting;
		this.refillBetweenToggleBtn.active = waiting;

		this.ruleHandToggleBtn.setMessage(onOffBadge(board.isAllowAutoHand()));
		this.ruleTiltToggleBtn.setMessage(onOffBadge(board.isAllowAutoTilt()));
		this.ruleSideToggleBtn.setMessage(onOffBadge(board.isAllowAutoSide()));
		this.rulePowerToggleBtn.setMessage(onOffBadge(board.isAllowAutoPower()));
		this.staminaToggleBtn.setMessage(onOffBadge(board.isStaminaEnabled()));
		this.refillBetweenToggleBtn.setMessage(onOffBadge(board.isRefillStaminaBetweenGames()));

		int prepSec = board.getMatchStartPrepSeconds();
		int gbSec = board.getGameBreakSwitchSeconds();
		int mgSec = board.getMidGameSwitchSeconds();
		this.startPrepMinusBtn.active = prepSec > MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS;
		this.startPrepPlusBtn.active = prepSec < MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS;
		this.gameBreakMinusBtn.active = gbSec > MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS;
		this.gameBreakPlusBtn.active = gbSec < MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS;
		this.midGameMinusBtn.active = mgSec > MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS;
		this.midGamePlusBtn.active = mgSec < MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS;

		int ratePct = board.getStaminaDrainPercent();
		this.staminaRateMinusBtn.active = ratePct > MatchRuleSettings.MIN_STAMINA_DRAIN_PERCENT;
		this.staminaRatePlusBtn.active = ratePct < MatchRuleSettings.MAX_STAMINA_DRAIN_PERCENT;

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

	private static Text onOffBadge(boolean on) {
		return Text.translatable(on ? "hud.ballsports.short.on" : "hud.ballsports.short.off")
				.formatted(on ? Formatting.GREEN : Formatting.RED);
	}

	@Override
	protected void drawBackground(DrawContext context, float delta, int mouseX, int mouseY) {
		int left = this.x;
		int top = this.y;
		context.fill(left, top, left + this.backgroundWidth, top + this.backgroundHeight, 0xEE161922);
		context.drawBorder(left, top, this.backgroundWidth, this.backgroundHeight, 0xFF4F5A6E);

		if (this.showAutoRulesPage) {
			// 内容主卡片区
			context.fill(left + 12, top + 46, left + this.backgroundWidth - 12, top + 176, 0xCC11151E);
			context.drawBorder(left + 12, top + 46, this.backgroundWidth - 24, 130, 0xFF394254);

			int rowCount = this.rulesTab == TAB_TIMERS ? 3 : (this.rulesTab == TAB_STAMINA ? 3 : 0);
			if (this.rulesTab == TAB_MATCH) {
				ScoreboardBlockEntity board = this.client != null ? this.handler.getBoard(this.client.player) : null;
				boolean badminton = board != null && board.isBadmintonMode();
				rowCount = badminton ? 1 : 4;
			}
			int firstY = this.rulesTab == TAB_MATCH ? 54 : 56;
			for (int i = 0; i < rowCount; i++) {
				int ry = top + firstY + i * 28;
				boolean hover = mouseX >= left + 16 && mouseX <= left + this.backgroundWidth - 16
						&& mouseY >= ry - 2 && mouseY <= ry + 22;
				int bg = hover ? 0x552B3548 : ((i & 1) == 0 ? 0x331D2432 : 0x22161C28);
				context.fill(left + 16, ry - 2, left + this.backgroundWidth - 16, ry + 22, bg);
			}
			// 步进数值框背景（Tab 1 & Tab 2）
			if (this.rulesTab == TAB_TIMERS) {
				for (int i = 0; i < 3; i++) {
					int ry = top + 56 + i * 28;
					context.fill(left + 196, ry, left + 256, ry + 20, 0xEE0D1119);
					context.drawBorder(left + 196, ry, 60, 20, 0xFF3C475B);
				}
			} else if (this.rulesTab == TAB_STAMINA) {
				int ry = top + 84;
				context.fill(left + 198, ry, left + 254, ry + 20, 0xEE0D1119);
				context.drawBorder(left + 198, ry, 56, 20, 0xFF3C475B);
			}
			return;
		}

		// 红方 & 蓝方卡片区
		context.fill(left + 12, top + 48, left + 144, top + 112, 0xCC3B1820);
		context.drawBorder(left + 12, top + 48, 132, 64, 0xFFD94A4A);

		context.fill(left + 160, top + 48, left + 292, top + 112, 0xCC162640);
		context.drawBorder(left + 160, top + 48, 132, 64, 0xFF4A90E2);
	}

	@Override
	protected void drawForeground(DrawContext context, int mouseX, int mouseY) {
		ScoreboardBlockEntity board = this.client != null ? this.handler.getBoard(this.client.player) : null;
		if (this.showAutoRulesPage) {
			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable("gui.ballsports.scoreboard.auto_rules.title"), this.backgroundWidth / 2, 8, 0xFFFFFF);
			if (board == null) {
				return;
			}
			MatchRuleSettings rules = board.getRuleSettings();
			boolean badminton = board.isBadmintonMode();
			boolean waiting = !board.isMatchActiveOrIntermission();

			if (this.rulesTab == TAB_MATCH) {
				if (badminton) {
					drawRowTitle(context, "gui.ballsports.rules.label.auto_power", 54);
					context.drawCenteredTextWithShadow(this.textRenderer,
							Text.translatable("gui.ballsports.rules.note.badminton_assists").formatted(Formatting.GRAY),
							this.backgroundWidth / 2, 96, 0xFFFFFF);
				} else {
					drawRowTitle(context, "gui.ballsports.rules.label.auto_hand", 54);
					drawRowTitle(context, "gui.ballsports.rules.label.auto_tilt", 82);
					drawRowTitle(context, "gui.ballsports.rules.label.auto_side", 110);
					drawRowTitle(context, "gui.ballsports.rules.label.auto_power", 138);
				}
			} else if (this.rulesTab == TAB_TIMERS) {
				drawRowTitle(context, "gui.ballsports.rules.label.match_start_prep", 56);
				drawStepperValue(context, MatchRuleRegistry.MATCH_START_PREP_SECONDS.formatValueText(rules), 226, 56);

				drawRowTitle(context, "gui.ballsports.rules.label.game_break_switch", 84);
				drawStepperValue(context, MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS.formatValueText(rules), 226, 84);

				drawRowTitle(context, "gui.ballsports.rules.label.mid_game_switch", 112);
				drawStepperValue(context, MatchRuleRegistry.MID_GAME_SWITCH_SECONDS.formatValueText(rules), 226, 112);
			} else {
				drawRowTitle(context, "gui.ballsports.rules.label.stamina_enabled", 56);
				drawRowTitle(context, "gui.ballsports.rules.label.stamina_drain_percent", 84);
				drawStepperValue(context, MatchRuleRegistry.STAMINA_DRAIN_PERCENT.formatValueText(rules), 226, 84);
				drawRowTitle(context, "gui.ballsports.rules.label.refill_stamina_games", 112);
				context.drawCenteredTextWithShadow(this.textRenderer,
						Text.translatable("gui.ballsports.rules.note.stamina").formatted(Formatting.GRAY),
						this.backgroundWidth / 2, 150, 0xFFFFFF);
			}

			Text footerHint = waiting
					? Text.translatable("gui.ballsports.rules.footer.ready").formatted(Formatting.GRAY)
					: Text.translatable("gui.ballsports.rules.footer.locked").formatted(Formatting.YELLOW);
			context.drawTextWithShadow(this.textRenderer, footerHint, 14, 189, 0xFFFFFF);
			return;
		}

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
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(labelA), 78, 53, 0xFFFF9999);
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(labelB), 226, 53, 0xFF99CCFF);
		} else if (doubles) {
			String r1 = board.getNameA().isEmpty() ? emptyStr : board.getNameA();
			String r2 = board.getNameA2().isEmpty() ? emptyStr : board.getNameA2();
			String b1 = board.getNameB().isEmpty() ? emptyStr : board.getNameB();
			String b2 = board.getNameB2().isEmpty() ? emptyStr : board.getNameB2();
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("1:" + r1 + "  2:" + r2), 78, 53, 0xFFFF9999);
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("1:" + b1 + "  2:" + b2), 226, 53, 0xFF99CCFF);
		} else {
			String nameA = board.getNameA().isEmpty() ? emptyStr : board.getNameA();
			String nameB = board.getNameB().isEmpty() ? emptyStr : board.getNameB();
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(nameA), 78, 53, 0xFFFF9999);
			context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(nameB), 226, 53, 0xFF99CCFF);
		}

		context.drawCenteredTextWithShadow(this.textRenderer,
				Text.literal(String.valueOf(board.getScoreA())).formatted(Formatting.BOLD), 78, 72, 0xFFFFFF);
		context.drawCenteredTextWithShadow(this.textRenderer,
				Text.literal(String.valueOf(board.getScoreB())).formatted(Formatting.BOLD), 226, 72, 0xFFFFFF);
		context.drawCenteredTextWithShadow(this.textRenderer,
				Text.literal(board.getGamesA() + " - " + board.getGamesB()).formatted(Formatting.GOLD),
				this.backgroundWidth / 2, 72, 0xFFFFFF);

		if (board.getPhase() == ScoreboardBlockEntity.PHASE_INTERMISSION) {
			Text waitBanner = Text.translatable(
					board.getIntermissionReason().hudBannerKey,
					board.getIntermissionSecondsRemaining()).formatted(Formatting.AQUA, Formatting.BOLD);
			context.drawCenteredTextWithShadow(this.textRenderer, waitBanner, this.backgroundWidth / 2, 138, 0xFFFFFF);
		} else if (board.getPhase() == ScoreboardBlockEntity.PHASE_PLAYING) {
			int srvIdx = board.getCurrentServerIndex();
			Text serveTag = Text.translatable("gui.ballsports.scoreboard.serve_tag",
					board.getRemainingServes(), board.getCurrentServerName());
			context.drawCenteredTextWithShadow(this.textRenderer, serveTag, srvIdx == 0 ? 78 : 226, 96, 0xFF55FF55);
			if (board.getRallyHits() > 0 || board.getMaxShotSpeedBps() > 0.0F) {
				Text stats = Text.translatable("gui.ballsports.scoreboard.stats_line",
						board.getRallyHits(), String.format("%.1f", board.getLastShotSpeedBps()),
						board.getMaxRallyHits()).formatted(Formatting.GRAY);
				context.drawCenteredTextWithShadow(this.textRenderer, stats, this.backgroundWidth / 2, 158, 0xFFFFFF);
			}
			if (doubles) {
				Text turnInfo = Text.translatable("gui.ballsports.scoreboard.doubles_turn",
						board.getCurrentServerName(), board.getDoublesReceiverName(), board.getDoublesExpectedHitterName())
						.formatted(Formatting.AQUA);
				context.drawCenteredTextWithShadow(this.textRenderer, turnInfo,
						this.backgroundWidth / 2, 168, 0xFFFFFF);
			}
			if (board.isDeuce()) {
				context.drawCenteredTextWithShadow(this.textRenderer,
						Text.translatable("gui.ballsports.scoreboard.deuce").formatted(Formatting.YELLOW),
						this.backgroundWidth / 2, 96, 0xFFFFFF);
			}
		} else if (board.getPhase() == ScoreboardBlockEntity.PHASE_MATCH_OVER) {
			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable("gui.ballsports.scoreboard.winner", board.getWinnerName()).formatted(Formatting.GOLD),
					this.backgroundWidth / 2, 158, 0xFFFFFF);
			Text matchSummary = Text.translatable("gui.ballsports.scoreboard.stats_over",
					board.getMaxRallyHits(), String.format("%.1f", board.getMaxShotSpeedBps()),
					board.getSmashScoresA() + board.getSmashScoresB()).formatted(Formatting.AQUA);
			context.drawCenteredTextWithShadow(this.textRenderer, matchSummary, this.backgroundWidth / 2, 168, 0xFFFFFF);
		} else {
			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable(board.isReadyA() ? "gui.ballsports.scoreboard.ready_done" : "gui.ballsports.scoreboard.not_ready"),
					78, 96, board.isReadyA() ? 0xFF55FF55 : 0xFFAAAAAA);
			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable(board.isReadyB() ? "gui.ballsports.scoreboard.ready_done" : "gui.ballsports.scoreboard.not_ready"),
					226, 96, board.isReadyB() ? 0xFF55FF55 : 0xFFAAAAAA);
		}
	}

	private void drawRowTitle(DrawContext context, String key, int relY) {
		context.drawTextWithShadow(this.textRenderer, Text.translatable(key), 22, relY + 6, 0xFFE6ECF5);
	}

	private void drawStepperValue(DrawContext context, Text valueText, int centerRelX, int relY) {
		context.drawCenteredTextWithShadow(this.textRenderer, valueText, centerRelX, relY + 6, 0xFFFFFF);
	}

	private void drawRulesTooltip(DrawContext context, int mouseX, int mouseY) {
		if (!this.showAutoRulesPage) {
			return;
		}
		int left = this.x;
		int top = this.y;
		if (mouseX < left + 16 || mouseX > left + this.backgroundWidth - 16) {
			return;
		}
		String tipKey = null;
		ScoreboardBlockEntity board = this.client != null ? this.handler.getBoard(this.client.player) : null;
		boolean badminton = board != null && board.isBadmintonMode();
		if (this.rulesTab == TAB_MATCH) {
			if (badminton) {
				if (isInRow(mouseY, top + 54)) {
					tipKey = "gui.ballsports.rules.tip.auto_power";
				}
			} else {
				if (isInRow(mouseY, top + 54)) tipKey = "gui.ballsports.rules.tip.auto_hand";
				else if (isInRow(mouseY, top + 82)) tipKey = "gui.ballsports.rules.tip.auto_tilt";
				else if (isInRow(mouseY, top + 110)) tipKey = "gui.ballsports.rules.tip.auto_side";
				else if (isInRow(mouseY, top + 138)) tipKey = "gui.ballsports.rules.tip.auto_power";
			}
		} else if (this.rulesTab == TAB_TIMERS) {
			if (isInRow(mouseY, top + 56)) tipKey = "gui.ballsports.rules.tip.match_start_prep";
			else if (isInRow(mouseY, top + 84)) tipKey = "gui.ballsports.rules.tip.game_break_switch";
			else if (isInRow(mouseY, top + 112)) tipKey = "gui.ballsports.rules.tip.mid_game_switch";
		} else if (this.rulesTab == TAB_STAMINA) {
			if (isInRow(mouseY, top + 56)) tipKey = "gui.ballsports.rules.tip.stamina_enabled";
			else if (isInRow(mouseY, top + 84)) tipKey = "gui.ballsports.rules.tip.stamina_drain_percent";
			else if (isInRow(mouseY, top + 112)) tipKey = "gui.ballsports.rules.tip.refill_stamina_games";
		}
		if (tipKey != null) {
			List<net.minecraft.text.OrderedText> lines = this.textRenderer.wrapLines(Text.translatable(tipKey), 190);
			context.drawOrderedTooltip(this.textRenderer, lines, mouseX, mouseY);
		}
	}

	private static boolean isInRow(int mouseY, int rowY) {
		return mouseY >= rowY - 2 && mouseY <= rowY + 22;
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		this.renderBackground(context);
		super.render(context, mouseX, mouseY, delta);
		drawRulesTooltip(context, mouseX, mouseY);
	}
}
