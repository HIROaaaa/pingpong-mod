package com.whale.ballsports.core.client;

import com.whale.ballsports.core.match.BallSportsMatchConfig;
import com.whale.ballsports.core.match.MatchRuleOption;
import com.whale.ballsports.core.match.MatchRuleRegistry;
import com.whale.ballsports.core.match.MatchRuleSettings;
import com.whale.ballsports.core.net.ModNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;

/**
 * 球类运动 Mod 主设置菜单（可通过 Ctrl+] 或 Forge 模组列表「配置」入口打开）：
 * 采用「操控与球速 / 默认计时 / 体力与界面」三标签分组卡片，步进器统一下发幂等设定值，杜绝单机双步进。
 */
public class BallSportsSettingsScreen extends Screen {

	private static final int TAB_CONTROLS = 0;
	private static final int TAB_TIMERS = 1;
	private static final int TAB_STAMINA = 2;

	private static final int PANEL_W = 304;
	private static final int PANEL_H = 212;

	private final Screen parent;
	private int activeTab = TAB_CONTROLS;

	private ButtonWidget tabControlsBtn;
	private ButtonWidget tabTimersBtn;
	private ButtonWidget tabStaminaBtn;

	// Tab 0: 操控与球速
	private ButtonWidget serveModeToggleBtn;
	private ButtonWidget speedLevelCycleBtn;
	private ButtonWidget badmintonSpeedCycleBtn;
	private ButtonWidget autoMenuBtn;

	// Tab 1: 全局默认计时
	private ButtonWidget startPrepMinusBtn;
	private ButtonWidget startPrepPlusBtn;
	private ButtonWidget gameBreakMinusBtn;
	private ButtonWidget gameBreakPlusBtn;
	private ButtonWidget midGameMinusBtn;
	private ButtonWidget midGamePlusBtn;

	// Tab 2: 体力与 HUD
	private ButtonWidget defaultStaminaToggleBtn;
	private ButtonWidget defaultStaminaRateMinusBtn;
	private ButtonWidget defaultStaminaRatePlusBtn;
	private ButtonWidget staminaHudToggleBtn;

	public BallSportsSettingsScreen(Screen parent) {
		super(Text.translatable("gui.ballsports.settings.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int left = (this.width - PANEL_W) / 2;
		int top = (this.height - PANEL_H) / 2;

		// 顶部 3 标签
		this.tabControlsBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.settings.tab.controls"), b -> {
			this.activeTab = TAB_CONTROLS;
			refreshLabels();
		}).dimensions(left + 12, top + 24, 90, 18).build());
		this.tabTimersBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.settings.tab.timers"), b -> {
			this.activeTab = TAB_TIMERS;
			refreshLabels();
		}).dimensions(left + 107, top + 24, 90, 18).build());
		this.tabStaminaBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.settings.tab.stamina"), b -> {
			this.activeTab = TAB_STAMINA;
			refreshLabels();
		}).dimensions(left + 202, top + 24, 90, 18).build());

		int ctrlX = left + 178;
		int ctrlW = 108;

		// Tab 0 控件
		this.serveModeToggleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.toggleServeMode();
			refreshLabels();
		}).dimensions(ctrlX, top + 56, ctrlW, 20).build());

		this.speedLevelCycleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.cyclePaddleSpeedLevel();
			refreshLabels();
		}).dimensions(ctrlX, top + 84, ctrlW, 20).build());

		this.badmintonSpeedCycleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.cycleBadmintonSpeedLevel();
			refreshLabels();
		}).dimensions(ctrlX, top + 112, ctrlW, 20).build());

		this.autoMenuBtn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.settings.open_auto"), b -> {
			if (this.client != null) {
				this.client.setScreen(new BallSportsAutoSettingsScreen(this));
			}
		}).dimensions(ctrlX, top + 140, ctrlW, 20).build());

		// Tab 1 默认计时步进器（精确显式设定，不双步进）
		int stepLeftX = left + 166;
		int stepRightX = left + 258;
		this.startPrepMinusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("-5s"),
						b -> stepGlobalRuleExplicit(MatchRuleRegistry.MATCH_START_PREP_SECONDS, -1))
				.dimensions(stepLeftX, top + 56, 28, 20).build());
		this.startPrepPlusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("+5s"),
						b -> stepGlobalRuleExplicit(MatchRuleRegistry.MATCH_START_PREP_SECONDS, 1))
				.dimensions(stepRightX, top + 56, 28, 20).build());

		this.gameBreakMinusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("-5s"),
						b -> stepGlobalRuleExplicit(MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS, -1))
				.dimensions(stepLeftX, top + 84, 28, 20).build());
		this.gameBreakPlusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("+5s"),
						b -> stepGlobalRuleExplicit(MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS, 1))
				.dimensions(stepRightX, top + 84, 28, 20).build());

		this.midGameMinusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("-5s"),
						b -> stepGlobalRuleExplicit(MatchRuleRegistry.MID_GAME_SWITCH_SECONDS, -1))
				.dimensions(stepLeftX, top + 112, 28, 20).build());
		this.midGamePlusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("+5s"),
						b -> stepGlobalRuleExplicit(MatchRuleRegistry.MID_GAME_SWITCH_SECONDS, 1))
				.dimensions(stepRightX, top + 112, 28, 20).build());

		// Tab 2 体力与 HUD
		this.defaultStaminaToggleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(),
						b -> toggleGlobalRuleExplicit(MatchRuleRegistry.STAMINA_ENABLED))
				.dimensions(ctrlX, top + 56, ctrlW, 20).build());

		this.defaultStaminaRateMinusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("-25%"),
						b -> stepGlobalRuleExplicit(MatchRuleRegistry.STAMINA_DRAIN_PERCENT, -1))
				.dimensions(stepLeftX, top + 84, 30, 20).build());
		this.defaultStaminaRatePlusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("+25%"),
						b -> stepGlobalRuleExplicit(MatchRuleRegistry.STAMINA_DRAIN_PERCENT, 1))
				.dimensions(stepRightX - 2, top + 84, 30, 20).build());

		this.staminaHudToggleBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.toggleShowStaminaHud();
			refreshLabels();
		}).dimensions(ctrlX, top + 112, ctrlW, 20).build());

		// 固定底部完成按钮
		this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), b -> close())
				.dimensions(left + PANEL_W / 2 - 55, top + 184, 110, 18).build());

		refreshLabels();
	}

	private void stepGlobalRuleExplicit(MatchRuleOption opt, int direction) {
		int cur = BallSportsMatchConfig.getDefaultRuleInt(opt.id);
		int nextVal = opt.stepValue(cur, direction);
		BallSportsMatchConfig.setDefaultRuleInt(opt.id, nextVal);
		if (this.client != null && this.client.getNetworkHandler() != null) {
			ModNetworking.sendGlobalMatchRule(opt.id, false, nextVal);
		}
		refreshLabels();
	}

	private void toggleGlobalRuleExplicit(MatchRuleOption opt) {
		int cur = BallSportsMatchConfig.getDefaultRuleInt(opt.id);
		int nextVal = cur == 0 ? 1 : 0;
		BallSportsMatchConfig.setDefaultRuleInt(opt.id, nextVal);
		if (this.client != null && this.client.getNetworkHandler() != null) {
			ModNetworking.sendGlobalMatchRule(opt.id, false, nextVal);
		}
		refreshLabels();
	}

	private void refreshLabels() {
		this.tabControlsBtn.active = this.activeTab != TAB_CONTROLS;
		this.tabTimersBtn.active = this.activeTab != TAB_TIMERS;
		this.tabStaminaBtn.active = this.activeTab != TAB_STAMINA;

		boolean showControls = this.activeTab == TAB_CONTROLS;
		boolean showTimers = this.activeTab == TAB_TIMERS;
		boolean showStamina = this.activeTab == TAB_STAMINA;

		this.serveModeToggleBtn.visible = showControls;
		this.speedLevelCycleBtn.visible = showControls;
		this.badmintonSpeedCycleBtn.visible = showControls;
		this.autoMenuBtn.visible = showControls;

		this.startPrepMinusBtn.visible = showTimers;
		this.startPrepPlusBtn.visible = showTimers;
		this.gameBreakMinusBtn.visible = showTimers;
		this.gameBreakPlusBtn.visible = showTimers;
		this.midGameMinusBtn.visible = showTimers;
		this.midGamePlusBtn.visible = showTimers;

		this.defaultStaminaToggleBtn.visible = showStamina;
		this.defaultStaminaRateMinusBtn.visible = showStamina;
		this.defaultStaminaRatePlusBtn.visible = showStamina;
		this.staminaHudToggleBtn.visible = showStamina;

		this.serveModeToggleBtn.setMessage(onOffBadge(BallSportsClientSettings.isServeMode()));
		int spdLevel = BallSportsClientSettings.getPaddleSpeedLevel();
		Text spdText = spdLevel == 0
				? Text.translatable("gui.ballsports.settings.speed_off").formatted(Formatting.GRAY)
				: Text.translatable("gui.ballsports.settings.speed_lvl", spdLevel).formatted(Formatting.AQUA);
		this.speedLevelCycleBtn.setMessage(spdText);

		int badSpd = BallSportsClientSettings.getBadmintonSpeedLevel();
		Text badText = badSpd == 0
				? Text.translatable("gui.ballsports.settings.speed_off").formatted(Formatting.GRAY)
				: Text.translatable("gui.ballsports.settings.badminton_speed_lvl", badSpd).formatted(Formatting.GREEN);
		this.badmintonSpeedCycleBtn.setMessage(badText);

		MatchRuleSettings defaults = BallSportsMatchConfig.defaultsCopy();
		int prep = defaults.getMatchStartPrepSeconds();
		int gb = defaults.getGameBreakSwitchSeconds();
		int mg = defaults.getMidGameSwitchSeconds();
		this.startPrepMinusBtn.active = prep > MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS;
		this.startPrepPlusBtn.active = prep < MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS;
		this.gameBreakMinusBtn.active = gb > MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS;
		this.gameBreakPlusBtn.active = gb < MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS;
		this.midGameMinusBtn.active = mg > MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS;
		this.midGamePlusBtn.active = mg < MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS;

		this.defaultStaminaToggleBtn.setMessage(onOffBadge(defaults.isStaminaEnabled()));
		int drainPct = defaults.getStaminaDrainPercent();
		this.defaultStaminaRateMinusBtn.active = drainPct > MatchRuleSettings.MIN_STAMINA_DRAIN_PERCENT;
		this.defaultStaminaRatePlusBtn.active = drainPct < MatchRuleSettings.MAX_STAMINA_DRAIN_PERCENT;
		this.staminaHudToggleBtn.setMessage(onOffBadge(BallSportsClientSettings.isShowStaminaHud()));
	}

	private static Text onOffBadge(boolean on) {
		return Text.translatable(on ? "hud.ballsports.short.on" : "hud.ballsports.short.off")
				.formatted(on ? Formatting.GREEN : Formatting.RED);
	}

	@Override
	public void close() {
		if (this.client != null) {
			this.client.setScreen(this.parent);
		}
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		this.renderBackground(context);
		int left = (this.width - PANEL_W) / 2;
		int top = (this.height - PANEL_H) / 2;

		context.fill(left, top, left + PANEL_W, top + PANEL_H, 0xEE161922);
		context.drawBorder(left, top, PANEL_W, PANEL_H, 0xFF4F5A6E);
		context.drawCenteredTextWithShadow(this.textRenderer, this.title, left + PANEL_W / 2, top + 8, 0xFFFFFF);

		// 内层分组卡片
		context.fill(left + 12, top + 46, left + PANEL_W - 12, top + 176, 0xCC11151E);
		context.drawBorder(left + 12, top + 46, PANEL_W - 24, 130, 0xFF394254);

		int rows = this.activeTab == TAB_CONTROLS ? 4 : 3;
		for (int i = 0; i < rows; i++) {
			int ry = top + 56 + i * 28;
			boolean hover = mouseX >= left + 16 && mouseX <= left + PANEL_W - 16
					&& mouseY >= ry - 2 && mouseY <= ry + 22;
			int bg = hover ? 0x552B3548 : ((i & 1) == 0 ? 0x331D2432 : 0x22161C28);
			context.fill(left + 16, ry - 2, left + PANEL_W - 16, ry + 22, bg);
		}

		if (this.activeTab == TAB_TIMERS) {
			for (int i = 0; i < 3; i++) {
				int ry = top + 56 + i * 28;
				context.fill(left + 196, ry, left + 256, ry + 20, 0xEE0D1119);
				context.drawBorder(left + 196, ry, 60, 20, 0xFF3C475B);
			}
		} else if (this.activeTab == TAB_STAMINA) {
			int ry = top + 84;
			context.fill(left + 198, ry, left + 254, ry + 20, 0xEE0D1119);
			context.drawBorder(left + 198, ry, 56, 20, 0xFF3C475B);
		}

		super.render(context, mouseX, mouseY, delta);

		MatchRuleSettings defaults = BallSportsMatchConfig.defaultsCopy();
		if (this.activeTab == TAB_CONTROLS) {
			drawLabel(context, left, top + 56, "gui.ballsports.settings.label.serve_mode");
			drawLabel(context, left, top + 84, "gui.ballsports.settings.label.paddle_speed");
			drawLabel(context, left, top + 112, "gui.ballsports.settings.label.badminton_speed");
			drawLabel(context, left, top + 140, "gui.ballsports.settings.label.auto_menu");
		} else if (this.activeTab == TAB_TIMERS) {
			drawLabel(context, left, top + 56, "gui.ballsports.rules.label.match_start_prep");
			context.drawCenteredTextWithShadow(this.textRenderer,
					MatchRuleRegistry.MATCH_START_PREP_SECONDS.formatValueText(defaults), left + 226, top + 62, 0xFFFFFF);

			drawLabel(context, left, top + 84, "gui.ballsports.rules.label.game_break_switch");
			context.drawCenteredTextWithShadow(this.textRenderer,
					MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS.formatValueText(defaults), left + 226, top + 90, 0xFFFFFF);

			drawLabel(context, left, top + 112, "gui.ballsports.rules.label.mid_game_switch");
			context.drawCenteredTextWithShadow(this.textRenderer,
					MatchRuleRegistry.MID_GAME_SWITCH_SECONDS.formatValueText(defaults), left + 226, top + 118, 0xFFFFFF);

			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable("gui.ballsports.settings.note.timers").formatted(Formatting.GRAY),
					left + PANEL_W / 2, top + 150, 0xFFFFFF);
		} else {
			drawLabel(context, left, top + 56, "gui.ballsports.settings.label.default_stamina");
			drawLabel(context, left, top + 84, "gui.ballsports.rules.label.stamina_drain_percent");
			context.drawCenteredTextWithShadow(this.textRenderer,
					MatchRuleRegistry.STAMINA_DRAIN_PERCENT.formatValueText(defaults), left + 226, top + 90, 0xFFFFFF);
			drawLabel(context, left, top + 112, "gui.ballsports.settings.label.stamina_hud");

			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable("gui.ballsports.settings.note.stamina").formatted(Formatting.GRAY),
					left + PANEL_W / 2, top + 150, 0xFFFFFF);
		}

		drawRowTooltip(context, left, top, mouseX, mouseY);
	}

	private void drawLabel(DrawContext context, int left, int y, String key) {
		context.drawTextWithShadow(this.textRenderer, Text.translatable(key), left + 22, y + 6, 0xFFE6ECF5);
	}

	private void drawRowTooltip(DrawContext context, int left, int top, int mouseX, int mouseY) {
		if (mouseX < left + 16 || mouseX > left + PANEL_W - 16) {
			return;
		}
		String tipKey = null;
		if (this.activeTab == TAB_CONTROLS) {
			if (isInRow(mouseY, top + 56)) tipKey = "gui.ballsports.settings.tip.serve_mode";
			else if (isInRow(mouseY, top + 84)) tipKey = "gui.ballsports.settings.tip.paddle_speed";
			else if (isInRow(mouseY, top + 112)) tipKey = "gui.ballsports.settings.tip.badminton_speed";
			else if (isInRow(mouseY, top + 140)) tipKey = "gui.ballsports.settings.tip.auto_menu";
		} else if (this.activeTab == TAB_TIMERS) {
			if (isInRow(mouseY, top + 56)) tipKey = "gui.ballsports.rules.tip.match_start_prep";
			else if (isInRow(mouseY, top + 84)) tipKey = "gui.ballsports.rules.tip.game_break_switch";
			else if (isInRow(mouseY, top + 112)) tipKey = "gui.ballsports.rules.tip.mid_game_switch";
		} else {
			if (isInRow(mouseY, top + 56)) tipKey = "gui.ballsports.rules.tip.stamina_enabled";
			else if (isInRow(mouseY, top + 84)) tipKey = "gui.ballsports.rules.tip.stamina_drain_percent";
			else if (isInRow(mouseY, top + 112)) tipKey = "gui.ballsports.settings.tip.stamina_hud";
		}
		if (tipKey != null) {
			List<net.minecraft.text.OrderedText> lines = this.textRenderer.wrapLines(Text.translatable(tipKey), 190);
			context.drawOrderedTooltip(this.textRenderer, lines, mouseX, mouseY);
		}
	}

	private static boolean isInRow(int mouseY, int rowY) {
		return mouseY >= rowY - 2 && mouseY <= rowY + 22;
	}
}
