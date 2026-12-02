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

/**
 * 球类运动 Mod 主设置菜单（可通过 Ctrl+] 或 Forge 模组列表「配置」入口打开）。
 */
public class BallSportsSettingsScreen extends Screen {

	private final Screen parent;
	private ButtonWidget serveModeBtn;
	private ButtonWidget speedLevelBtn;
	private ButtonWidget badmintonSpeedBtn;
	private ButtonWidget staminaHudBtn;
	private ButtonWidget gameBreakMinusBtn;
	private ButtonWidget gameBreakLabelBtn;
	private ButtonWidget gameBreakPlusBtn;
	private ButtonWidget midGameMinusBtn;
	private ButtonWidget midGameLabelBtn;
	private ButtonWidget midGamePlusBtn;

	public BallSportsSettingsScreen(Screen parent) {
		super(Text.translatable("gui.ballsports.settings.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int cx = this.width / 2;
		int y = this.height / 2 - 96;

		this.serveModeBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.toggleServeMode();
			refreshLabels();
		}).dimensions(cx - 114, y, 228, 20).build());

		this.speedLevelBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.cyclePaddleSpeedLevel();
			refreshLabels();
		}).dimensions(cx - 114, y + 23, 228, 20).build());

		this.badmintonSpeedBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.cycleBadmintonSpeedLevel();
			refreshLabels();
		}).dimensions(cx - 114, y + 46, 228, 20).build());

		this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.ballsports.settings.auto_menu"), b -> {
			if (this.client != null) {
				this.client.setScreen(new BallSportsAutoSettingsScreen(this));
			}
		}).dimensions(cx - 114, y + 69, 228, 20).build());

		this.staminaHudBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {
			BallSportsClientSettings.toggleShowStaminaHud();
			refreshLabels();
		}).dimensions(cx - 114, y + 92, 228, 20).build());

		this.gameBreakMinusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("-5s"),
						b -> stepGlobalRule(MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS, -1))
				.dimensions(cx - 114, y + 115, 34, 20).build());
		this.gameBreakLabelBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {})
				.dimensions(cx - 78, y + 115, 156, 20).build());
		this.gameBreakPlusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("+5s"),
						b -> stepGlobalRule(MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS, 1))
				.dimensions(cx + 80, y + 115, 34, 20).build());

		this.midGameMinusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("-5s"),
						b -> stepGlobalRule(MatchRuleRegistry.MID_GAME_SWITCH_SECONDS, -1))
				.dimensions(cx - 114, y + 138, 34, 20).build());
		this.midGameLabelBtn = this.addDrawableChild(ButtonWidget.builder(Text.empty(), b -> {})
				.dimensions(cx - 78, y + 138, 156, 20).build());
		this.midGamePlusBtn = this.addDrawableChild(ButtonWidget.builder(Text.literal("+5s"),
						b -> stepGlobalRule(MatchRuleRegistry.MID_GAME_SWITCH_SECONDS, 1))
				.dimensions(cx + 80, y + 138, 34, 20).build());

		this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), b -> close())
				.dimensions(cx - 60, y + 165, 120, 20).build());

		refreshLabels();
	}

	private void stepGlobalRule(MatchRuleOption opt, int direction) {
		BallSportsMatchConfig.stepDefaultRule(opt.id, direction);
		if (this.client != null && this.client.getNetworkHandler() != null) {
			ModNetworking.sendGlobalMatchRule(opt.id, true, direction);
		}
		refreshLabels();
	}

	private void refreshLabels() {
		this.serveModeBtn.setMessage(Text.translatable("gui.ballsports.settings.serve_mode",
				stateText(BallSportsClientSettings.isServeMode())));
		int spdLevel = BallSportsClientSettings.getPaddleSpeedLevel();
		Text spdText = spdLevel == 0
				? Text.translatable("gui.ballsports.settings.speed_off")
				: Text.translatable("gui.ballsports.settings.speed_lvl", spdLevel);
		this.speedLevelBtn.setMessage(Text.translatable("gui.ballsports.settings.paddle_speed", spdText));
		int badSpd = BallSportsClientSettings.getBadmintonSpeedLevel();
		Text badText = badSpd == 0
				? Text.translatable("gui.ballsports.settings.speed_off")
				: Text.translatable("gui.ballsports.settings.badminton_speed_lvl", badSpd);
		this.badmintonSpeedBtn.setMessage(Text.translatable("gui.ballsports.settings.badminton_speed", badText));
		this.staminaHudBtn.setMessage(Text.translatable("gui.ballsports.settings.stamina_hud",
				stateText(BallSportsClientSettings.isShowStaminaHud())));

		MatchRuleSettings defaults = BallSportsMatchConfig.defaultsCopy();
		int gb = defaults.getGameBreakSwitchSeconds();
		int mg = defaults.getMidGameSwitchSeconds();
		this.gameBreakMinusBtn.active = gb > MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS;
		this.gameBreakPlusBtn.active = gb < MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS;
		this.gameBreakLabelBtn.active = false;
		this.gameBreakLabelBtn.setMessage(MatchRuleRegistry.GAME_BREAK_SWITCH_SECONDS.formatRowLabel(defaults));

		this.midGameMinusBtn.active = mg > MatchRuleSettings.MIN_SIDE_SWITCH_SECONDS;
		this.midGamePlusBtn.active = mg < MatchRuleSettings.MAX_SIDE_SWITCH_SECONDS;
		this.midGameLabelBtn.active = false;
		this.midGameLabelBtn.setMessage(MatchRuleRegistry.MID_GAME_SWITCH_SECONDS.formatRowLabel(defaults));
	}

	private static Text stateText(boolean on) {
		return Text.translatable(on ? "hud.ballsports.short.on" : "hud.ballsports.short.off");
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
		int cx = this.width / 2;
		int top = this.height / 2 - 114;
		context.fill(cx - 134, top - 8, cx + 134, top + 206, 0xCC161A22);
		context.drawBorder(cx - 134, top - 8, 268, 214, 0xFF4F5A6E);
		context.drawCenteredTextWithShadow(this.textRenderer, this.title, cx, top, 0xFFFFFF);
		super.render(context, mouseX, mouseY, delta);
	}
}
